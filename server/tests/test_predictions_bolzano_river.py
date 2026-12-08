from __future__ import annotations

import json
from datetime import date, datetime, timedelta

from dcserver.predictions import river_gauges as RG
from dcserver.predictions import river_networks as NETWORKS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.river_networks import bolzano as BZ

CODE = "BZQ_89940PG"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=BZ.ZONE).timestamp()


def _store(tmp_path):
    path = tmp_path / RG.ASSET
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"canyons": {}, "stations": {CODE: {"provider": "bolzano", "seriesEnd": "2026-12-05"}}}))
    return RG.RiverGauges(tmp_path, tmp_path / "river.sqlite3")


class FakeNet:
    def __init__(self, rows):
        self.rows, self.calls, self.params = rows, 0, None

    def get_json(self, url, params):
        assert url == BZ.API
        self.calls += 1
        self.params = params
        return self.rows


def _ten_minutes(start: datetime, count: int, q: float) -> list[dict]:
    return [{"DATE": f"{start + timedelta(minutes=10 * i):%Y-%m-%dT%H:%M:%S}CET", "VALUE": q} for i in range(count)]


def test_daily_means_and_the_latest_value(tmp_path):
    store = _store(tmp_path)
    rows = (_ten_minutes(datetime(2026, 12, 6, 0, 10), 144, 10.0) + _ten_minutes(datetime(2026, 12, 7, 0, 10), 90, 12.0)
            + _ten_minutes(datetime(2026, 12, 8, 0, 10), 52, 15.0) + _ten_minutes(datetime(2026, 12, 7, 8, 50), 1, 11.0))
    net = FakeNet(rows)
    report = BZ.refresh(store, net, NOW)
    assert net.params["station_code"] == "89940PG" and net.params["date_to"] == "20261209"
    assert report["latest"] == 1 and report["calls"] == 1 and not report["errors"]
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 6))) == 10.0
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 7))) is None  # 90 values of 144
    latest = store.latest(CODE)
    assert latest.at == int(datetime(2026, 12, 8, 8, 40, tzinfo=BZ.OFFSETS["CET"]).timestamp())
    assert latest.q_m3s == 15.0 and latest.q_24h_before == 12.0
    assert NETWORKS.readers()["bolzano"] is BZ
    store.close()
