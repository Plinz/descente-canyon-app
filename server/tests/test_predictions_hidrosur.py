from __future__ import annotations

import json
from datetime import date, datetime, timedelta

from dcserver.predictions import rain_store as RS
from dcserver.predictions import river_gauges as RG
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import hidrosur as HS
from dcserver.predictions.river_networks import hidrosur as HQ

NOW = datetime(2026, 12, 8, 9, 0, tzinfo=HS.ZONE).timestamp()


class FakeNet:
    def __init__(self, rows):
        self.rows, self.calls, self.forms = rows, 0, []

    def get_text(self, url, form=None):
        self.calls += 1
        assert url == HS.FORM
        self.forms.append(form)
        return "<table>" + "".join("<tr>" + "".join(f"<td> {c} </td>" for c in row) + "</tr>" for row in self.rows) + "</table>"


def _day(day: date) -> str:
    return f"{day:%d/%m/%y}"


def test_rain_without_the_zeros_of_the_broken_gauges(tmp_path):
    codes = [str(n) for n in range(1, 9)]
    path = tmp_path / "modele_statistique" / "hsur_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {f"HSUR_{c}": {
        "latitude": 36.6, "longitude": -4.5 - int(c) / 100, "seriesEnd": "2026-03-01" if c == "8" else "2026-12-02"}
        for c in codes}}))
    days = [date(2026, 12, 3) + timedelta(days=n) for n in range(5)]
    # 12 mm a day around: gauge 7 reads nothing (broken), gauge 8 had stopped before the asset.
    rows = [[c, "NAME", f"{c}P01", _day(d), "PLUVIÓMETRO", "0,00" if c in ("7", "8") else "12,00"] for c in codes for d in days]
    rows += [["1", "NAME", "001P01", _day(date(2026, 12, 2)), "PLUVIÓMETRO", "99,00"],  # before the period
             ["2", "NAME", "002T01", _day(days[0]), "TEMPERATURA", "17,00"]]
    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {HS.PREFIX: HS})
    net = FakeNet(rows)
    report = rain.refresh(net, NOW)["hsur"]
    assert report["calls"] == 1 and not report["errors"] and report["days"] == 6 * 5
    assert net.forms[0]["datepickerini"] == "03/12/2026 00:00" and net.forms[0]["datepickerfin"] == "08/12/2026 00:00"
    values = rain.daily([f"HSUR_{c}" for c in codes])
    assert sorted(values) == [f"HSUR_{c}" for c in codes[:6]]
    assert values["HSUR_2"] == {epoch_day(d): 12.0 for d in days}
    rain.close()


def test_a_dry_spell_keeps_its_zeros(tmp_path):
    path = tmp_path / "modele_statistique" / "hsur_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {"HSUR_1": {"latitude": 36.6, "longitude": -4.5, "seriesEnd": "2026-12-02"}}}))
    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {HS.PREFIX: HS})
    rain.refresh(FakeNet([["1", "NAME", "001P01", "07/12/26", "PRECIPITACION", "0,00"]]), NOW)
    assert rain.daily(["HSUR_1"]) == {"HSUR_1": {epoch_day(date(2026, 12, 7)): 0.0}}
    rain.close()


def test_river_gauges_from_the_volume_of_the_day(tmp_path):
    path = tmp_path / "modele_statistique" / "river_gauges.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"canyons": {}, "stations": {
        "HSURQ_11": {"provider": "hidrosur", "signal": "011R02", "areaKm2": 612, "seriesEnd": "2026-12-05"}}}))
    row = lambda day, volume, errors="0", sensor="011R02", station="11": [station, "RÍO", sensor, day, volume, errors]
    net = FakeNet([row("27/11/26", "100,00"),  # the day before the period, cut short
                   row("28/11/26", "86.400,00"), row("05/12/26", "172.800,00"), row("06/12/26", "86.400,00", "50"),
                   row("07/12/26", "n/d", "n/d"), row("07/12/26", "86.400,00", sensor="011R09"),
                   row("07/12/26", "86.400,00", station="99"), row("08/12/26", "86.400,00")])
    store = RG.RiverGauges(tmp_path, tmp_path / "river.sqlite3")
    report = HQ.refresh(store, net, NOW)
    assert net.forms[0]["datepickerini"] == "28/11/2026 00:00" and net.forms[0]["tipo"] == "R"
    assert report["values"] == 2 and report["calls"] == 1 and not report["errors"]
    assert store.daily_m3s("HSURQ_11", epoch_day(date(2026, 11, 28))) == 1.0
    assert store.daily_m3s("HSURQ_11", epoch_day(date(2026, 12, 5))) == 2.0
    assert HQ.refresh(store, FakeNet([]), NOW)["errors"] == ["no river in the daily table"]
    store.close()
