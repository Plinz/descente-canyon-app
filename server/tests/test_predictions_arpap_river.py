from __future__ import annotations

import json
from datetime import date, datetime, timedelta

from dcserver.predictions import river_gauges as RGS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.river_networks import arpap as AR

CODE, NO_CURVE = "PIEQ_PIE-001271-900", "PIEQ_PIE-001066-900"
NOW = datetime(2026, 12, 8, 6, 0, tzinfo=AR.ZONE).timestamp()
CURVE = [[0.0, 0.0], [1.0, 10.0], [2.0, 30.0]]


def _store(tmp_path):
    path = tmp_path / "modele_statistique" / "river_gauges.json"
    path.parent.mkdir(parents=True)
    station = {"provider": "arpap", "label": "X", "river": "Y", "seriesEnd": "2026-12-03"}
    path.write_text(json.dumps({"stations": {CODE: {**station, "realtime": "414", "curve": CURVE},
                                             NO_CURVE: {**station, "realtime": None}}, "canyons": {}}))
    return RGS.RiverGauges(tmp_path, tmp_path / "river.sqlite3")


class FakeNet:
    def __init__(self, rows):
        self.rows, self.calls = rows, 0

    def get_json(self, url, params=None):
        self.calls += 1
        assert url == AR.API
        return {"total_pages": 1, "data": self.rows}


def _rows(day: int, hours, level: float) -> list[dict]:
    return [{"station_code": "414", "date": (datetime(2026, 12, day, tzinfo=AR.ZONE) + timedelta(hours=h)).isoformat(),
             "hydrometric_level": level} for h in hours]


def test_the_curve_is_linear_and_never_extrapolated():
    assert AR.discharge(CURVE, 0.5) == 5.0 and AR.discharge(CURVE, 1.5) == 20.0 and AR.discharge(CURVE, 2.0) == 30.0
    assert AR.discharge(CURVE, 2.01) is None and AR.discharge(CURVE, -0.01) is None


def test_daily_means_from_the_levels_and_the_latest_value(tmp_path):
    # The 5th whole, the 6th with 17 hours, the 7th with too many levels above the curve.
    rows = _rows(5, range(24), 0.5) + _rows(6, range(17), 1.0) + _rows(7, range(20), 1.0) + _rows(7, range(20, 24), 5.0)
    rows += _rows(8, range(6), 1.5)
    store = _store(tmp_path)
    report = AR.refresh(store, FakeNet(rows), NOW)
    assert report["calls"] == 1 and report["gauges"] == 2 and report["withCurve"] == 1 and report["latest"] == 1
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 5))) == 5.0
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 6))) is None
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 7))) is None
    latest = store.latest(CODE)
    assert latest.q_m3s == 20.0 and latest.q_24h_before == 10.0
    store.close()


def test_the_truncated_first_day_does_not_replace_the_whole_one(tmp_path):
    store = _store(tmp_path)
    AR.refresh(store, FakeNet(_rows(5, range(24), 0.5)), NOW)
    AR.refresh(store, FakeNet(_rows(5, range(5, 24), 1.0)), NOW)
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 5))) == 5.0
    store.close()
