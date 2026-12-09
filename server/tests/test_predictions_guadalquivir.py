from __future__ import annotations

import io
import json
import urllib.error
import zipfile
from datetime import date, datetime

from dcserver.predictions import rain_store as RS
from dcserver.predictions import river_gauges as RG
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import saihg as SG
from dcserver.predictions.river_networks import guadalquivir as GQ

NOW = datetime(2026, 12, 8, 9, 0, tzinfo=SG.ZONE).timestamp()
HIDDEN = '<input type="hidden" name="__VIEWSTATE" id="__VIEWSTATE" value="{}" />'


def _sheet(rows: list[list[str]]) -> bytes:
    """A spreadsheet of shared strings and numbers, as the report's."""
    shared: list[str] = []
    xml_rows = []
    for number, row in enumerate(rows, start=1):
        cells = []
        for column, text in zip("ABCDEFGHI", row):
            if text.replace(".", "").isdigit():
                cells.append(f'<c r="{column}{number}"><v>{text}</v></c>')
            else:
                cells.append(f'<c r="{column}{number}" t="s"><v>{len(shared)}</v></c>')
                shared.append(text)
        xml_rows.append(f"<row>{''.join(cells)}</row>")
    ns = 'xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"'
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as archive:
        archive.writestr("xl/sharedStrings.xml", f"<sst {ns}>{''.join(f'<si><t>{s}</t></si>' for s in shared)}</sst>")
        archive.writestr("xl/worksheets/sheet1.xml", f"<worksheet {ns}><sheetData>{''.join(xml_rows)}</sheetData></worksheet>")
    return out.getvalue()


class ReportNet:
    def __init__(self, content, failures=0):
        self.content, self.calls, self.failures, self.slept = content, 0, failures, []

    def sleep(self, seconds):
        self.slept.append(seconds)

    def get_text(self, url):
        self.calls += 1
        if self.failures:
            self.failures -= 1
            raise urllib.error.HTTPError(url, 404, "No Encontrado", {}, None)
        return HIDDEN.format("a&amp;b")

    def get_bytes(self, url, form=None):
        self.calls += 1
        assert form["__VIEWSTATE"] == "a&b" and f"{SG.BUTTON}.x" in form
        return self.content


def _rain(tmp_path, codes):
    path = tmp_path / "modele_statistique" / "saihg_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {c: {"seriesEnd": "2026-12-02", "latitude": 37.0, "longitude": -3.0 - i / 100}
                                             for i, c in enumerate(codes)}}))
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {SG.PREFIX: SG})


def test_the_days_of_the_seven_day_report(tmp_path):
    report_sheet = _sheet([["PLUVIÓMETRO", "PLUVIOMETRÍA"], ["", "Día actual", "07/12/26", "06/12/26", "02/12/26", "Total"],
                           ["ZONA JAÉN"], ["E01 El Tranco (JA)", "5", "0.100000001490116", "12.5", "3", "99"],
                           ["Z99 Elsewhere", "0", "1", "1", "1", "3"], ["MEDIA ZONA JAÉN (76 ptos)", "0", "1", "1"]])
    rain, net = _rain(tmp_path, ["SAIHG_E01"]), ReportNet(report_sheet)
    report = rain.refresh(net, NOW)["saihg"]
    assert report["calls"] == 2 and report["days"] == 2 and not report["errors"]
    # Not the day in progress, nor a day the asset already has.
    assert rain.daily(["SAIHG_E01"])["SAIHG_E01"] == {epoch_day(date(2026, 12, 7)): 0.1, epoch_day(date(2026, 12, 6)): 12.5}
    rain.close()


def test_a_page_instead_of_the_spreadsheet_is_reported(tmp_path):
    rain = _rain(tmp_path, ["SAIHG_E01"])
    report = rain.refresh(ReportNet(b"<html></html>"), NOW)["saihg"]
    assert len(report["errors"]) == 1 and report["days"] == 0
    rain.close()


def test_a_404_is_asked_again_once_then_names_its_step(tmp_path):
    rain = _rain(tmp_path, ["SAIHG_E01"])
    sheet = _sheet([["PLUVIÓMETRO"], ["", "Día actual", "07/12/26"], ["E01 El Tranco (JA)", "5", "2"]])
    net = ReportNet(sheet, failures=1)
    report = rain.refresh(net, NOW)["saihg"]
    assert not report["errors"] and report["days"] > 0 and net.slept == [SG.RETRY_WAIT_S]
    rain.close()
    rain = _rain(tmp_path / "again", ["SAIHG_E01"])
    report = rain.refresh(ReportNet(b"", failures=2), NOW)["saihg"]
    assert "HTTP 404 on the page of the reports" in report["errors"][0] and report["days"] == 0
    rain.close()


class FormNet:
    """The history form: a point's signals show once chosen, the list holds the added ones."""

    def __init__(self):
        self.calls, self.added, self.dates = 0, [], None

    def get_text(self, url, form=None):
        self.calls += 1
        assert url == GQ.FORM
        points = '<select name="ctl00$ContentPlaceHolder1$ListaRemotas"><option value="7">A15_Genil</option>' \
                 '<option value="9">A43_Otro</option></select>'
        if form is None:
            return HIDDEN.format("0") + points
        assert form["__VIEWSTATE"] == str(self.calls - 2)  # the state of the last page
        state = HIDDEN.format(str(self.calls - 1))
        point = form[f"{GQ.FIELD}ListaRemotas"]
        if f"{GQ.FIELD}Visualizar" in form:
            self.dates = form[f"{GQ.FIELD}FechaInicial"], form[f"{GQ.FIELD}FechaFinal"]
            head = "<tr><th>Fecha y Hora</th>" + "".join(f"<th>{s}</th>" for s in self.added) + "</tr>"
            rows = "".join(f"<tr><td>{d}</td><td>{q}</td></tr>"
                           for d, q in (("25/11/26", "9,0"), ("07/12/26", "1.010,516"), ("06/12/26", "6,158"), ("08/12/26", "2,4")))
            return f"<table>{head}{rows}</table>"
        if f"{GQ.FIELD}AgregarSeñal" in form:
            self.added.append(form[f"{GQ.FIELD}ListaSen"].split(",")[0])
            return state + points
        assert form["__EVENTTARGET"] == f"{GQ.FIELD}ListaRemotas"
        signals = {"7": "A15_211_X", "9": "A43_999"}[point]
        return state + points + f'<select name="ctl00$ContentPlaceHolder1$ListaSen"><option value="{signals},x">s</option></select>'


def test_river_gauges_through_the_history_form(tmp_path):
    path = tmp_path / "modele_statistique" / "river_gauges.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"canyons": {}, "stations": {
        "SAIHGQ_A15": {"provider": "guadalquivir", "signal": "A15_211_X", "areaKm2": 1000, "seriesEnd": "2026-12-05"},
        "SAIHGQ_A43": {"provider": "guadalquivir", "signal": "A43_211_X", "areaKm2": 50, "seriesEnd": "2026-12-05"}}}))
    store, net = RG.RiverGauges(tmp_path, tmp_path / "river.sqlite3"), FormNet()
    report = GQ.refresh(store, net, NOW)
    # The gauge whose signal is gone is reported; the other one is listed.
    assert net.added == ["A15_211_X"] and len(report["errors"]) == 1 and report["calls"] == 5
    assert net.dates == ("28/11/2026", "08/12/2026")
    assert store.daily_m3s("SAIHGQ_A15", epoch_day(date(2026, 12, 7))) == 1010.516
    assert store.daily_m3s("SAIHGQ_A15", epoch_day(date(2026, 12, 6))) == 6.158
    # Not today's partial mean, nor a day before the ones to read.
    assert report["values"] == 2 and store.daily_m3s("SAIHGQ_A15", epoch_day(date(2026, 12, 8))) is None
    store.close()
