from __future__ import annotations

import json
from datetime import date, datetime, timedelta, timezone

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import gsa as GSA

# 2026-12-07 08:00 UTC: the day of the 6th ended two hours ago.
NOW = datetime(2026, 12, 7, 8, 0, tzinfo=timezone.utc).timestamp()


def _asset(repo):
    path = repo / "modele_statistique" / "gsa_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {code: {"label": code, "latitude": 47.5, "longitude": 15.2, "seriesEnd": "2026-12-03"}
                                             for code in ("GSA_1", "GSA_22")}}))


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_json(self, url, params=None):
        self.calls += 1
        return self.answer(url, params)


def _answer(stamps, values):
    return {"timestamps": stamps, "features": [
        {"properties": {"station": station, "parameters": {"rr": {"data": data}}}} for station, data in values.items()]}


def _day(day: int) -> str:
    return f"2026-12-{day:02d}T00:00+00:00"


def test_daily_values_then_the_ten_minutes_of_a_late_gauge(tmp_path):
    _asset(tmp_path)
    calls = []

    def fake(url, params):
        calls.append((url, params))
        if url == GSA.DAILY:
            return _answer([_day(4), _day(5), _day(6)], {"1": [-1, 12.5, 3.0], "22": [0.4, None, None]})
        start = datetime(2026, 12, 6, 6, 10)
        stamps = [(start + i * timedelta(minutes=10)).isoformat() + "+00:00" for i in range(144)]
        return _answer(stamps, {"22": [0.1] * 140 + [None] * 4})

    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {GSA.PREFIX: GSA})
    report = rain.refresh(FakeNet(fake), NOW)["gsa"]
    assert report["calls"] == 2 and report["withYesterday"] == 2 and not report["errors"]
    assert calls[0] == (GSA.DAILY, {"parameters": "rr", "station_ids": "1,22", "start": "2026-12-04", "end": "2026-12-06"})
    # Only the gauge without yesterday, over its 06-06 window.
    assert calls[1] == (GSA.LIVE, {"parameters": "rr", "station_ids": "22", "start": "2026-12-06T06:10", "end": "2026-12-07T06:00"})
    values = rain.daily(["GSA_1", "GSA_22"])
    assert [values["GSA_1"][epoch_day(date(2026, 12, d))] for d in (4, 5, 6)] == [0.0, 12.5, 3.0]
    assert values["GSA_22"] == {epoch_day(date(2026, 12, 4)): 0.4, epoch_day(date(2026, 12, 6)): 14.0}
    rain.close()


def test_one_call_when_yesterday_is_there_and_no_sum_of_an_incomplete_day(tmp_path):
    _asset(tmp_path)
    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {GSA.PREFIX: GSA})
    net = FakeNet(lambda url, params: _answer([_day(6)], {"1": [1.0], "22": [2.0]}))
    assert rain.refresh(net, NOW)["gsa"]["calls"] == 1

    def incomplete(url, params):
        if url == GSA.DAILY:
            raise OSError("down")
        stamps = [(datetime(2026, 12, 7, 6, 10) + i * timedelta(minutes=10)).isoformat() + "+00:00" for i in range(100)]
        return _answer(stamps, {"1": [1.0] * 100, "22": [1.0] * 100})

    report = rain.refresh(FakeNet(incomplete), NOW + 86400)["gsa"]
    assert report["days"] == 0 and len(report["errors"]) == 1
    rain.close()
