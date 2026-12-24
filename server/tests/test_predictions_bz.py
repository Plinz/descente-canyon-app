from __future__ import annotations

import gzip
import json
from datetime import date, datetime, timedelta

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import bz as BZ

CODE = "BZ_01110MS"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=BZ.ZONE).timestamp()


def _asset(repo):
    path = repo / "modele_statistique" / "bz_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {CODE: {"latitude": 46.8, "longitude": 10.6, "seriesEnd": "2026-12-02"}}}))


def _slots(start: datetime, count: int, mm: float, zone: str = "CET", step: int = 10) -> list[dict]:
    return [{"DATE": f"{(start + timedelta(minutes=step * i)):%Y-%m-%dT%H:%M:%S}{zone}", "VALUE": mm}
            for i in range(count)]


class FakeNet:
    def __init__(self, rows):
        self.rows, self.calls, self.params = rows, 0, {}

    def get_bytes(self, url, params=None, headers=None):
        assert url == BZ.URL and headers == {"Accept-Encoding": "gzip"}
        self.calls += 1
        self.params.update(params)       # shared with the copies the parallel readers make
        return gzip.compress(json.dumps(self.rows).encode())


def _store(tmp_path):
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {BZ.PREFIX: BZ})


def test_local_days_from_the_measures(tmp_path):
    _asset(tmp_path)
    rows = _slots(datetime(2026, 12, 5, 0, 10), 144, 0.1)     # the 5th, up to 00:00 of the 6th
    rows += _slots(datetime(2026, 12, 6, 0, 10), 100, 1.0)    # not enough of the 6th
    rows += _slots(datetime(2026, 12, 8, 0, 10), 50, 1.0)     # today
    rain = _store(tmp_path)
    net = FakeNet(rows)
    report = rain.refresh(net, NOW)["bz"]
    assert net.params == {"station_code": "01110MS", "sensor_code": "N",
                          "date_from": "20261203", "date_to": "20261209"}
    assert report["calls"] == 1 and report["days"] == 1 and not report["errors"]
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 12, 5)): 14.4}
    rain.close()


def test_the_repeated_autumn_hour_counts_twice():
    rows = _slots(datetime(2026, 10, 25, 0, 10), 144, 0.1, "CET")
    rows += _slots(datetime(2026, 10, 25, 2, 10), 6, 0.5, "CEST")
    assert BZ._added_up(rows) == {epoch_day(date(2026, 10, 25)): 17.4}
