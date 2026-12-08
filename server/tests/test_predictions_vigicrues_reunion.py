from __future__ import annotations

import json
import sys
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

from dcserver.predictions import river_gauges as RG
from dcserver.predictions import river_networks as NETWORKS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.river_networks import vigicrues_reunion as VCR

sys.path.append(str(Path(__file__).resolve().parents[2] / "scripts" / "debit_model"))

import display_gauges as D  # noqa: E402

SITE, STAND_IN = "40120001", "VCR_40120001"
ZONES = [{"low": "CORRECT", "high": "CORRECT", "from": 3.0, "to": 5.0}]
# 8 December, 20 h 45 on the island (UTC+4).
NOW = datetime(2026, 12, 8, 16, 45, tzinfo=timezone.utc).timestamp()
TODAY = date(2026, 12, 8)


def _store(tmp_path):
    path = tmp_path / RG.ASSET
    path.parent.mkdir(parents=True)
    link = {"code": SITE, "kind": "downstream", "areaKm2": 20.0, "gaugeAreaKm2": 80.0, "pathKm": 16.0, "distKm": 12.0,
            "zones": ZONES, "ranges": {"CORRECT": [3.5, 4.0, 4.5, 9]}}
    station = {"label": "Marsouins", "river": "Rivière des Marsouins", "seriesEnd": "2026-11-30", "usual": [1, 2, 3, 4],
               "recentStart": epoch_day(date(2026, 11, 28)), "recent": [0.0, 0.0, 0.0]}
    path.write_text(json.dumps({"canyons": {}, "stations": {SITE: station}, "display": {"2935": [link]}}))
    return RG.RiverGauges(tmp_path, tmp_path / "river.sqlite3")


def _stamp(local: datetime) -> int:
    """As the site writes it: the island's time as if it were UTC."""
    return int(local.replace(tzinfo=timezone.utc).timestamp() * 1000)


class FakeNet:
    def __init__(self):
        self.calls, self.forms = 0, []

    def get_json(self, url, form):
        assert url == VCR.API and form["mesure"] == "debit" and json.loads(form["liste"]) == ["L23"]
        self.calls += 1
        self.forms.append(form)
        start = datetime(2026, 12, 6, 0, 0)
        # 2 m³/s on the 6th, 3 on the 7th, 4 since: every five minutes up to 20 h 40 today.
        rows = [[_stamp(moment), float(2 + min((moment.date() - start.date()).days, 2))]
                for moment in (start + timedelta(minutes=5 * i) for i in range(3 * 288))
                if moment <= datetime(2026, 12, 8, 20, 40)]
        return {"L23": rows + [[_stamp(datetime(2026, 12, 8, 20, 40)), -1], [None, 3.0]]}


def test_the_stand_in_is_shown_without_what_comes_from_hubeau_history(tmp_path):
    store = _store(tmp_path)
    assert store.published(2935, TODAY, NOW) is None  # Hub'Eau has nothing recent
    net = FakeNet()
    report = VCR.refresh(store, net, NOW)
    assert report["latest"] == 1 and report["calls"] == 1
    assert store.latest(STAND_IN).at == int(NOW) - 300 and store.latest(STAND_IN).q_24h_before == 3.0
    assert store.daily_m3s(STAND_IN, epoch_day(date(2026, 12, 7))) == 3.0
    assert store.daily_m3s(STAND_IN, epoch_day(TODAY)) is None
    assert store.daily_m3s(SITE, epoch_day(date(2026, 12, 7))) is None  # the model's series is left alone

    shown = store.published(2935, TODAY, NOW, [(epoch_day(date(2026, 12, 6)), 2), (epoch_day(date(2002, 5, 1)), 2)])

    assert shown["source"] == "vigicrues_reunion" and shown["code"] == STAND_IN and shown["q"] == 4.0
    assert shown["zones"] == [] and shown["ranges"] == {} and shown["usual"] == []
    # Its own flows only, on the reports it has measured.
    assert shown["reports"] == [[epoch_day(date(2026, 12, 6)), "CORRECT", 2.0]]
    assert [q for q in shown["history"] if q is not None] == [2.0, 3.0]
    # The first read takes all the site keeps, the next ones what the curve needs.
    VCR.refresh(store, net, NOW)
    assert int(net.forms[1]["date_anterieure"]) - int(net.forms[0]["date_anterieure"]) == (VCR.FIRST_DAYS - VCR.DAYS) * 86400 * 1000
    assert NETWORKS.readers()[VCR.PROVIDER] is VCR
    store.close()


def test_hubeau_with_a_recent_value_comes_before_its_stand_in(tmp_path):
    store = _store(tmp_path)
    VCR.refresh(store, FakeNet(), NOW)
    store.put_latest(SITE, int(NOW) - 3600, 3.5, None)

    shown = store.published(2935, TODAY, NOW)

    assert shown["source"] == "hubeau" and shown["zones"] == ZONES
    store.close()


def test_the_stand_in_of_a_preferred_neighbour_comes_after_the_own_river(tmp_path):
    store = _store(tmp_path)
    own = store.display["2935"][0]
    store.preferred["2935"] = {**own, "kind": "neighbour"}

    order = [(link["kind"], link["code"]) for link in store.shown(2935)]

    assert order == [("neighbour", SITE), ("downstream", SITE), ("downstream", STAND_IN), ("neighbour", STAND_IN)]
    store.close()


def test_the_export_keeps_the_sites_the_server_reads_live():
    assert D.LIVE_ELSEWHERE == set(VCR.STATIONS)
