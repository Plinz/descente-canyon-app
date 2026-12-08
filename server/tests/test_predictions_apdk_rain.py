from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import apdk as APDK

CODE = "APDK_ziros"
URL = "https://data.example/ziros.csv"
NOW = datetime(2026, 12, 7, 9, 0, tzinfo=APDK.ZONE).timestamp()
HEADER = "Date,Time,ΖΗΡΟΣ Temperature,ΖΗΡΟΣ Precipitation,ΖΗΡΟΣ Rain Duration\n"


def _asset(repo):
    path = repo / "modele_statistique" / "apdk_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {CODE: {"file": URL, "label": "Ζήρος", "latitude": 35.1, "longitude": 26.1,
                                                    "seriesEnd": "2026-12-02"}}}), encoding="utf-8")


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_text(self, url, params=None, encoding="utf-8", headers=None):
        self.calls += 1
        return self.answer(url, headers["Range"])


def _rows(day: str, count: int, mm: str = "0.5") -> str:
    return "".join(f"{day},{i // 2:02d}:{i % 2 * 30:02d}:00,9.0,{mm},30.0\n" for i in range(count))


def test_the_complete_days_of_the_end_of_the_file(tmp_path):
    _asset(tmp_path)

    def fake(url, asked):
        assert url == URL
        if asked == f"bytes=0-{APDK.HEAD_BYTES - 1}":
            return HEADER + _rows("01-01-2015", 3)
        assert asked == f"bytes=-{6 * APDK.BYTES_A_DAY}"
        return ("0,9.0,3.0,30.0\n"
                + _rows("03-12-2026", 46)           # where the tail starts: cut, left out
                + _rows("04/12/2026", 48)           # both date formats: 24 mm
                + _rows("05-12-2026", 43)           # too few half hours
                + _rows("06-12-2026", 44) + _rows("06-12-2026", 4, "*")
                + _rows("07-12-2026", 48)           # today
                + "07-12-2026,23:30:00,9.0,9")      # being written

    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {APDK.PREFIX: APDK})
    report = rain.refresh(FakeNet(fake), NOW)["apdk"]
    assert report["calls"] == 2 and report["days"] == 2 and not report["errors"]
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 12, 4)): 24.0, epoch_day(date(2026, 12, 6)): 22.0}
    rain.close()


def test_a_file_being_rewritten_is_reported(tmp_path):
    _asset(tmp_path)
    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {APDK.PREFIX: APDK})
    report = rain.refresh(FakeNet(lambda url, asked: ""), NOW)["apdk"]
    assert report["days"] == 0 and "rain column not found" in report["errors"][0]
    rain.close()
