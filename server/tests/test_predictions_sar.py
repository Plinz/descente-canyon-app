from __future__ import annotations

import json
from datetime import date, datetime, timezone

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import sar as SR

CODE = "SAR_NU077B567"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=SR.ZONE).timestamp()


def _asset(repo):
    path = repo / "modele_statistique" / "sar_rain.json"
    path.parent.mkdir(parents=True)
    # The history of the training stops years before.
    path.write_text(json.dumps({"stations": {CODE: {"latitude": 40.2, "longitude": 9.4, "seriesEnd": "2023-12-31"}}}))


def _feature(station: str, days: dict[int, float | None]) -> dict:
    attributes = {"Cod_Staz": station}
    for i, (day, mm) in enumerate(days.items(), start=1):
        attributes[f"day{i}"] = int(datetime(2026, 12, day, tzinfo=timezone.utc).timestamp() * 1000)
        attributes[f"pcg{i}"] = mm
    return {"attributes": attributes}


class FakeNet:
    def __init__(self, pages):
        self.pages, self.calls, self.offsets = pages, 0, []

    def get_json(self, url, params=None):
        assert url == SR.URL
        self.offsets.append(params["resultOffset"])
        self.calls += 1
        return self.pages[self.calls - 1]


def test_the_last_seven_days_of_the_gauges(tmp_path):
    _asset(tmp_path)
    net = FakeNet([
        {"features": [_feature("CA000X", {7: 3.0})], "exceededTransferLimit": True},
        {"features": [_feature("NU077B567", {7: 12.34, 6: None, 5: 0.0})]},
    ])
    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {SR.PREFIX: SR})
    report = rain.refresh(net, NOW)["sar"]
    assert net.offsets == [0, 1] and report["days"] == 2 and not report["errors"]
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 12, 5)): 0.0, epoch_day(date(2026, 12, 7)): 12.3}

    report = rain.refresh(FakeNet([{"error": {"code": 400}}]), NOW)["sar"]
    assert report["errors"] and report["days"] == 0
    rain.close()
