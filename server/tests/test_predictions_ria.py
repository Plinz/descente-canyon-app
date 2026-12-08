from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import ria as RI

NOW = datetime(2026, 12, 8, 9, 0, tzinfo=RI.ZONE).timestamp()


def _store(tmp_path, codes):
    path = tmp_path / "modele_statistique" / "ria_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {c: {"seriesEnd": "2026-12-02"} for c in codes}}))
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {RI.PREFIX: RI})


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_json(self, url, params=None):
        self.calls += 1
        return self.answer(url)


def test_one_request_a_station(tmp_path):
    def fake(url):
        assert url == f"{RI.API}/14/101/2026-12-03/2026-12-07"
        return [{"fecha": "2026-12-03", "precipitacion": 4.2}, {"fecha": "2026-12-04", "precipitacion": None},
                {"fecha": "2026-12-05", "precipitacion": 999.0}]

    rain = _store(tmp_path, ["RIA_14-101"])
    report = rain.refresh(FakeNet(fake), NOW)["ria"]
    assert report["calls"] == 1 and not report["errors"]
    assert rain.daily(["RIA_14-101"]) == {"RIA_14-101": {epoch_day(date(2026, 12, 3)): 4.2}}
    rain.close()


def test_a_service_down_is_left_after_a_few_stations(tmp_path):
    def failing(url):
        raise OSError("down")

    rain = _store(tmp_path, [f"RIA_18-{n}" for n in range(10)])
    report = rain.refresh(FakeNet(failing), NOW)["ria"]
    assert report["calls"] == RI.MAX_FAILURES and len(report["errors"]) == RI.MAX_FAILURES
    rain.close()
