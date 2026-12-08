from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import tenerife as TF


def _store(tmp_path, stations, series_end="2027-12-28"):
    path = tmp_path / "modele_statistique" / "tfe_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {c: {"seriesEnd": series_end, "sensors": s} for c, s in stations.items()}}))
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {TF.PREFIX: TF})


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls, self.timeout, self.timeouts = answer, 0, 120, []

    def sleep(self, seconds):
        pass

    def get_json(self, url, params=None):
        self.calls += 1
        self.timeouts.append(self.timeout)
        return self.answer(url, params)


def _answer(*days):
    return {"summarized": {"sensors": [{"dates": [{"observation_date": d, "values": [{"total": mm}]} for d, mm in days]}]}}


def test_a_request_a_station_and_year(tmp_path):
    asked = []

    def fake(url, params):
        asked.append((url, params["idWeatherstationsensor"]))
        if len(asked) == 1:
            raise OSError("hanging")  # tried again
        if url.endswith("/2027"):
            return _answer(("2027-12-28", "9.0"), ("2027-12-30", "4.2"), ("2027-12-31", ""))
        return _answer(("2028-01-01", "0.5"), ("2028-01-02", "7.0"))  # today's value is left out

    rain = _store(tmp_path, {"TFE_1": [285]})
    net = FakeNet(fake)
    report = rain.refresh(net, datetime(2028, 1, 2, 9, 0, tzinfo=TF.ZONE).timestamp())["tfe"]
    assert [u.rsplit("/", 3)[1:] for u, _ in asked] == [["1", "year", "2027"], ["1", "year", "2027"], ["1", "year", "2028"]]
    assert not report["errors"] and set(net.timeouts) == {TF.TIMEOUT_S} and net.timeout == 120
    assert rain.daily(["TFE_1"])["TFE_1"] == {epoch_day(date(2027, 12, 30)): 4.2, epoch_day(date(2028, 1, 1)): 0.5}
    rain.close()


def test_a_service_down_is_left_after_a_few_requests(tmp_path):
    def failing(url, params):
        raise OSError("down")

    rain = _store(tmp_path, {f"TFE_{n}": [n] for n in range(20)}, series_end="2026-12-02")
    report = rain.refresh(FakeNet(failing), datetime(2026, 12, 8, 9, 0, tzinfo=TF.ZONE).timestamp())["tfe"]
    assert report["calls"] == TF.MAX_FAILURES * TF.ATTEMPTS and len(report["errors"]) == TF.MAX_FAILURES
    rain.close()
