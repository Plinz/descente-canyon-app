from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import tn as TN

CODE = "TN_T0009"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=TN.ZONE).timestamp()


def _asset(repo):
    path = repo / "modele_statistique" / "tn_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {CODE: {"latitude": 45.97, "longitude": 11.23, "seriesEnd": "2026-12-02"}}}))


def _row(day: int, mm, measures: int = 288, station: str = "T0009") -> dict:
    return {"idstaz": station, "giorno": f"2026-12-{day:02d}", "PrecTotale": mm, "numDati": measures}


class FakeNet:
    def __init__(self, rows):
        self.rows, self.calls = rows, 0

    def get_json(self, url):
        assert url == TN.URL
        self.calls += 1
        return {"valoriAggregati": self.rows}


def test_one_call_gives_the_complete_days_of_the_gauges(tmp_path):
    _asset(tmp_path)
    rows = [_row(2, 9.0), _row(3, 4.2), _row(4, None), _row(5, 0.0, measures=230), _row(6, 0.0, measures=200),
            _row(7, 12.0, measures=91), _row(3, 50.0, station="T9999")]
    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {TN.PREFIX: TN})
    report = rain.refresh(FakeNet(rows), NOW)["tn"]
    assert report["calls"] == 1 and report["days"] == 2 and not report["errors"]
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 12, 3)): 4.2, epoch_day(date(2026, 12, 5)): 0.0}

    # Yesterday's measures arrived late: the next run takes the day.
    rain.refresh(FakeNet([_row(6, 1.0), _row(7, 12.4)]), NOW)
    assert rain.daily([CODE])[CODE][epoch_day(date(2026, 12, 7))] == 12.4
    rain.close()
