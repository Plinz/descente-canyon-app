from __future__ import annotations

import io
import json
import zipfile
from datetime import date, datetime, timedelta

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import lrec as LREC

NOW = datetime(2026, 12, 7, 9, 0, tzinfo=LREC.ZONE).timestamp()


def _asset(repo, codes, series_end="2026-12-03"):
    path = repo / "modele_statistique" / "lrec_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {code: {"label": code, "latitude": 32.7 + i / 100, "longitude": -17.0,
                                                    "seriesEnd": series_end} for i, code in enumerate(codes)}}))


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_bytes(self, url, form=None):
        self.calls += 1
        assert url == LREC.EXPORT and form["sensor"] == "sp"
        return self.answer(form)


def _steps(day: int, mm: float, hours: int = 24) -> list[tuple[str, str, float]]:
    """10-minute values of a day of December 2026, stamped with their end."""
    start = datetime(2026, 12, day)
    ends = [start + timedelta(minutes=10 * (i + 1)) for i in range(hours * 6)]
    return [(end.date().isoformat(), end.time().isoformat(), mm) for end in ends]


def _sheet(rows) -> bytes:
    def cell(column, value):
        if isinstance(value, str):
            return f'<c r="{column}1" t="inlineStr"><is><t>{value}</t></is></c>'
        return f'<c r="{column}1"><v>{value}</v></c>'

    xml = "".join("<row r='1'>" + "".join(cell(c, v) for c, v in zip("ABC", row)) + "</row>" for row in rows)
    content = io.BytesIO()
    with zipfile.ZipFile(content, "w") as book:
        book.writestr("xl/worksheets/sheet1.xml", f"<worksheet><sheetData>{xml}</sheetData></worksheet>")
    return content.getvalue()


def test_complete_days_of_the_export(tmp_path):
    _asset(tmp_path, ["LREC_1", "LREC_2"])

    def fake(form):
        assert (form["data_inicial"], form["data_final"]) == ("04-12-2026", "07-12-2026")
        if form["estacao_id"] == "2":
            return b"<!DOCTYPE html>"  # a station without data
        spike = _steps(6, 0.1)
        spike[5] = (spike[5][0], spike[5][1], 900.0)
        return _sheet([("Data", "Hora", "Precipitação")] + _steps(4, 0.1) + _steps(5, 0.1, hours=21) + spike + _steps(7, 0.1, hours=9))

    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {LREC.PREFIX: LREC})
    report = rain.refresh(FakeNet(fake), NOW)["lrec"]
    assert report["calls"] == 2 and report["days"] == 1 and not report["errors"]
    assert rain.daily(["LREC_1", "LREC_2"]) == {"LREC_1": {epoch_day(date(2026, 12, 4)): 14.4}}
    rain.close()


def test_a_silent_gauge_is_left_out(tmp_path):
    codes = [f"LREC_{i}" for i in range(1, 5)]
    _asset(tmp_path, codes)

    def fake(form):
        return _sheet(_steps(4, 0.0 if form["estacao_id"] == "3" else 0.4))  # 57.6 mm around the silent one

    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {LREC.PREFIX: LREC})
    rain.refresh(FakeNet(fake), NOW)
    assert sorted(rain.daily(codes)) == ["LREC_1", "LREC_2", "LREC_4"]
    rain.close()


def test_one_request_a_year_and_the_site_is_given_up_when_down(tmp_path):
    codes = [f"LREC_{i}" for i in range(1, 7)]
    _asset(tmp_path, codes, series_end="2026-12-27")
    asked = []

    def fake(form):
        asked.append((form["data_inicial"], form["data_final"]))
        return b"<!DOCTYPE html>"

    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {LREC.PREFIX: LREC})
    new_year = datetime(2027, 1, 2, 9, 0, tzinfo=LREC.ZONE).timestamp()
    assert rain.refresh(FakeNet(fake), new_year)["lrec"]["calls"] == 12
    assert asked[:2] == [("28-12-2026", "31-12-2026"), ("01-01-2027", "02-01-2027")]

    def down(form):
        raise OSError("down")

    report = rain.refresh(FakeNet(down), new_year)["lrec"]
    assert report["calls"] == LREC.MAX_FAILURES and len(report["errors"]) == LREC.MAX_FAILURES
    rain.close()
