from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import fvg as FV

CODE = "FVG_103400"
# 2026-12-08 09:00 UTC.
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=FV.ZONE).timestamp()


def _asset(repo, stations=None):
    path = repo / "modele_statistique" / "fvg_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": stations or {CODE: {
        "realtime": "A463", "latitude": 46.19, "longitude": 12.57, "seriesEnd": "2026-12-02"}}}))


def _week(written: str, days: dict[str, str]) -> bytes:
    nodes = "".join(f'<day id="1" ymd="{day}"><rr um="mm">{mm}</rr></day>' for day, mm in days.items())
    return f"<data><last_update>{written} UTC</last_update><meteo_data>{nodes}</meteo_data></data>".encode()


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_bytes(self, url):
        self.calls += 1
        return self.answer(url)


def _store(tmp_path):
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {FV.PREFIX: FV})


def test_the_daily_rain_of_the_week_file(tmp_path):
    _asset(tmp_path)

    def fake(url):
        assert url == FV.URL.format("A463")
        # The 2nd is in the series already, the 6th has no value.
        return _week("08/12/2026 07:30:57", {"2026-12-07": "12.4", "2026-12-06": "-", "2026-12-03": "0.0",
                                             "2026-12-02": "5.0"})

    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(fake), NOW)["fvg"]
    assert report["calls"] == 1 and report["days"] == 2 and report["withYesterday"] == 1 and not report["errors"]
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 12, 3)): 0.0, epoch_day(date(2026, 12, 7)): 12.4}
    rain.close()


def test_a_day_is_not_taken_from_a_file_written_during_it(tmp_path):
    _asset(tmp_path)
    rain = _store(tmp_path)
    rain.refresh(FakeNet(lambda url: _week("07/12/2026 23:30:00", {"2026-12-07": "1.0", "2026-12-06": "2.0"})), NOW)
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 12, 6)): 2.0}
    rain.close()


def test_a_site_down_is_given_up_after_a_few_gauges(tmp_path):
    _asset(tmp_path, {f"FVG_{i}": {"realtime": f"A{i}", "latitude": 46.0, "longitude": 13.0,
                                   "seriesEnd": "2026-12-02"} for i in range(8)})

    def failing(url):
        raise OSError("down")

    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(failing), NOW)["fvg"]
    assert report["calls"] == FV.MAX_FAILURES_IN_A_ROW == len(report["errors"])
    rain.close()
