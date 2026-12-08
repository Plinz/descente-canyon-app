from __future__ import annotations

import json
from datetime import date, datetime, timedelta, timezone

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import vda as V

HEATED, UNHEATED = "VDA_1000", "VDA_1030"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=timezone.utc).timestamp()


def _store(tmp_path):
    path = tmp_path / "modele_statistique" / "vda_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {code: {"label": code, "latitude": 45.7, "longitude": 7.1, "seriesEnd": "2026-12-06"}
                                             for code in (HEATED, UNHEATED)}}))
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {V.PREFIX: V})


class FakeNet:
    calls = 0


def _hours(month: int, day: int, count: int, mm: float | None) -> list:
    start = datetime(2026, month, day, tzinfo=timezone.utc)
    return [[int((start + timedelta(hours=h)).timestamp() * 1000), mm] for h in range(count)]


def test_hourly_rain_of_almost_whole_days_without_the_unheated_winter(tmp_path, monkeypatch):
    asked = []

    class FakeSession:
        def __init__(self, net):
            pass

        def post(self, path, form):
            asked.append((path, form))
            values = _hours(11, 30, 24, 0.5) + _hours(12, 6, 22, 0.1) + _hours(12, 7, 21, 1.0) + _hours(12, 7, 24, None)[21:]
            return {"res": "OK", "data": [{"parameter_id": 1, "station_param_values": _hours(12, 7, 24, 5.0)},
                                          {"parameter_id": V.RAIN_PARAMETER, "station_param_values": values}]}

    monkeypatch.setattr(V, "Session", FakeSession)
    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(), NOW)["vda"]
    assert not report["errors"] and len(asked) == 2
    assert asked[0][1] == {"id": "1000", "aggr": "hh", "from": "2026-12-04 00:00:00", "to": "2026-12-07 23:59:59"}
    values = rain.daily([HEATED, UNHEATED])
    # 22 hours make a day, 21 do not; November 30 is before the days wanted.
    assert values == {HEATED: {epoch_day(date(2026, 12, 6)): 2.2}}
    rain.close()
