from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import live_rivers as LR
from dcserver.predictions import river_gauges as RGS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.river_networks import lombardia as LO

CODE = "LOMQ_10797"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=LO.ZONE).timestamp()


def _store(tmp_path):
    path = tmp_path / "modele_statistique" / "river_gauges.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {CODE: {"provider": "lombardia", "label": "Adda", "river": "Adda", "seriesEnd": "2026-12-04"}},
                                "canyons": {}}))
    return RGS.RiverGauges(tmp_path, tmp_path / "river.sqlite3")


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_json(self, url, params=None):
        self.calls += 1
        return self.answer(url, params)


def test_daily_means_of_complete_days_and_the_latest_value(tmp_path):
    def fake(url, params):
        assert url == LO.API and "idsensore in ('10797')" in params["$where"]
        if "$group" in params:
            # 30 days back at least, for the usual number of values of a day.
            assert "data >= '2026-11-08T00:00:00'" in params["$where"]
            return [{"idsensore": "10797", "day": f"2026-{day}T00:00:00.000", "q": q, "n": n} for day, q, n in
                    (("11-20", "9", "144"), ("12-05", "30.5", "144"), ("12-06", "31", "100"), ("12-07", "32", "120"), ("12-08", "33", "144"))]
        return [{"idsensore": "10797", "data": "2026-12-07T08:00:00.000", "valore": "40"},
                {"idsensore": "10797", "data": "2026-12-08T08:00:00.000", "valore": "28.5"}]

    store = _store(tmp_path)
    report = LO.refresh(store, FakeNet(fake), NOW)
    assert report["calls"] == 2 and report["latest"] == 1 and report["withYesterday"] == 1 and not report["errors"]
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 5))) == 30.5
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 7))) == 32.0
    # Too few values, today, and a day before the ones read again.
    for day in (date(2026, 12, 6), date(2026, 12, 8), date(2026, 11, 20)):
        assert store.daily_m3s(CODE, epoch_day(day)) is None
    latest = store.latest(CODE)
    assert (latest.at, latest.q_m3s, latest.q_24h_before) == (int(datetime(2026, 12, 8, 8, tzinfo=LO.ZONE).timestamp()), 28.5, 40.0)
    store.close()


def test_failures_are_reported(tmp_path):
    def down(url, params):
        raise OSError("down")

    store = _store(tmp_path)
    assert len(LO.refresh(store, FakeNet(down), NOW)["errors"]) == 2
    store.close()


def test_the_latest_values_alone_take_one_request(tmp_path):
    store = _store(tmp_path)
    net = FakeNet(lambda url, params: [{"idsensore": "10797", "data": "2026-12-08T08:00:00.000", "valore": "28.5"}])
    report = LO.refresh_latest(store, net, NOW)
    assert net.calls == 1 and report["latest"] == 1
    assert LR.payload(store, NOW)["gauges"][CODE][1:] == [28.5, None]
    store.close()
