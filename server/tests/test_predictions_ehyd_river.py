from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import river_gauges as RG
from dcserver.predictions import river_networks as NETWORKS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.river_networks import ehyd as EHYD

CODE = "EHYD_200048"


def _store(tmp_path):
    path = tmp_path / RG.ASSET
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"canyons": {}, "stations": {CODE: {"provider": "ehyd", "seriesEnd": "2023-12-31"}}}))
    return RG.RiverGauges(tmp_path, tmp_path / "river.sqlite3")


class FakeNet:
    def __init__(self, stamp: str, q: float):
        self.stamp, self.q, self.calls = stamp, q, 0

    def get_json(self, url, params):
        assert url == EHYD.API
        self.calls += 1
        discharge = {"hzbnr": 200048, "wert": self.q, "einheit": "m³/s", "zeitpunkt": self.stamp, "parameter": "Q"}
        level = {**discharge, "wert": 250, "einheit": "cm", "parameter": "W"}
        other = {**discharge, "hzbnr": 1}
        return {"features": [{"properties": p} for p in (level, discharge, other)]}


def _run(store, day: int, hour: int, q: float):
    stamp = f"2026-12-{day:02d}T{hour:02d}:00:00+01:00"
    return EHYD.refresh(store, FakeNet(stamp, q), datetime.fromisoformat(stamp).timestamp() + 600)


def test_the_latest_value_and_the_means_of_the_values_seen(tmp_path):
    store = _store(tmp_path)
    for hour, q in ((1, 2.0), (7, 3.0), (13, 4.0)):
        report = _run(store, 6, hour, q)
    assert report["latest"] == 1 and report["calls"] == 1
    # The day is not over; a day with two values has no mean.
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 6))) is None
    _run(store, 7, 1, 5.0)
    _run(store, 7, 13, 6.0)
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 6))) == 3.0
    assert store.latest(CODE).q_m3s == 6.0 and store.latest(CODE).q_24h_before == 4.0
    _run(store, 8, 7, 7.0)
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 7))) is None
    assert store.latest(CODE).q_24h_before is None
    assert NETWORKS.readers()["ehyd"] is EHYD
    store.close()
