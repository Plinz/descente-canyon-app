from __future__ import annotations

import io
import json
import tarfile
import urllib.error
from datetime import date, datetime

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import aemet as AE

CODE = "AEMET_0002I"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=AE.ZONE).timestamp()
LINK = "/es/geojson/download/udat/udat_descarga_1.tar.gz"


def _store(tmp_path):
    path = tmp_path / "modele_statistique" / "aemet_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {CODE: {"seriesEnd": "2026-11-20"}}}))
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {AE.PREFIX: AE})


def _archive(files: dict[str, tuple[str, dict[str, float]]]) -> bytes:
    """name -> (variable, {station: value}) as the geojson files of AEMET's archive."""
    out = io.BytesIO()
    with tarfile.open(fileobj=out, mode="w:gz") as archive:
        for name, (variable, values) in files.items():
            content = json.dumps({"features": [{"properties": {"IDEMA": s, variable: v}} for s, v in values.items()]}).encode()
            member = tarfile.TarInfo(name)
            member.size = len(content)
            archive.addfile(member, io.BytesIO(content))
    return out.getvalue()


def _six(day: str, hour: str, mm: float):
    return f"x/diarios/pre6/udat_HH_PB_LOCL_pre6_{day}T{hour}0000+0100_1.geojson", ("pre6", {"0002I": mm, "9999X": mm})


def _hour(day: str, hour: str, mm: float):
    return f"x/horarios/prec/udat_HH_PB_LOCL_prec_{day}T{hour}0000+0100_1.geojson", ("PREC", {"0002I": mm})


# The 6th is complete with the 6-hour sum of the next midnight; the 7th with the hours 01 to 06.
ARCHIVE = _archive(dict(
    [_six("20261206", "06", 1.0), _six("20261206", "12", 2.0), _six("20261206", "18", 3.0), _six("20261207", "00", 4.0),
     _six("20261207", "06", 0.5), _six("20261207", "12", 0.5), _six("20261207", "18", 0.5)]
    + [_hour("20261208", f"{h:02d}", 0.1) for h in range(1, 7)]))


class FakeNet:
    def __init__(self, key=None, estado=200, http404_from=None, http_error=None):
        self.secret, self.estado, self.calls, self.asked = key, estado, 0, []
        self.http404_from, self.http_error = http404_from, http_error

    def key(self, name):
        assert name == "AEMET_API_KEY"
        return self.secret

    def get_text(self, url, params=None, encoding="utf-8"):
        self.calls += 1
        return f'<a href="{LINK}">descarga</a>'

    def get_bytes(self, url, params=None, headers=None):
        self.calls += 1
        if url == AE.SITE + LINK:
            return ARCHIVE
        if url.startswith(AE.API):
            assert headers == {"api_key": self.secret}
            start = url.split("/fechaini/")[1][:10]
            self.asked.append(start)
            if self.http_error or (self.http404_from and start >= self.http404_from):
                raise urllib.error.HTTPError(url, self.http_error or 404, "Not Found", {}, None)
            return json.dumps({"estado": self.estado, "datos": "https://opendata.aemet.es/opendata/sh/x", "descripcion": "é"}).encode("iso-8859-15")
        assert headers is None  # the key is not sent to the file of the data
        return json.dumps([{"indicativo": "0002I", "fecha": "2026-11-21", "prec": "12,4", "provincia": "TARRAGONA"},
                           {"indicativo": "0002I", "fecha": "2026-11-22", "prec": "Ip"},
                           {"indicativo": "0002I", "fecha": "2026-11-23", "prec": "Acum"},
                           {"indicativo": "0002I", "fecha": "2026-12-06", "prec": "9,9", "nombre": "VANDELLÒS"}]).encode("iso-8859-15")


def test_without_a_key_only_the_days_rebuilt_from_the_archive(tmp_path):
    net, rain = FakeNet(), _store(tmp_path)
    report = rain.refresh(net, NOW)["aemet"]
    assert report["calls"] == 2 and not report["errors"]
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 12, 6)): 10.0, epoch_day(date(2026, 12, 7)): 2.1}
    rain.close()


def test_the_climate_values_replace_the_rebuilt_days(tmp_path):
    net, rain = FakeNet(key="secret"), _store(tmp_path)
    report = rain.refresh(net, NOW)["aemet"]
    # 17 days from the 21st of November to the 7th of December: two periods.
    assert net.asked == ["2026-11-21", "2026-12-06"] and report["calls"] == 6 and not report["errors"]
    rain.refresh(net, NOW)
    values = rain.daily([CODE])[CODE]
    assert values[epoch_day(date(2026, 11, 21))] == 12.4 and values[epoch_day(date(2026, 11, 22))] == 0.0
    assert epoch_day(date(2026, 11, 23)) not in values and values[epoch_day(date(2026, 12, 6))] == 9.9
    rain.close()


def test_a_refused_key_stops_the_periods_and_a_period_without_data_is_not_an_error(tmp_path):
    rain = _store(tmp_path)
    refused = FakeNet(key="secret", estado=401)
    report = rain.refresh(refused, NOW)["aemet"]
    assert len(refused.asked) == 1 and len(report["errors"]) == 1 and "secret" not in report["errors"][0]
    empty = FakeNet(key="secret", estado=404)
    assert not rain.refresh(empty, NOW)["aemet"]["errors"] and len(empty.asked) == 2
    rain.close()


def test_a_real_http_404_for_a_period_without_data_is_not_an_error_and_the_next_period_is_read(tmp_path):
    # AEMET answers HTTP 404 ("No hay datos que satisfagan esos criterios"), not a 200 with estado 404.
    rain = _store(tmp_path)
    net = FakeNet(key="secret", http404_from="2026-12-06")
    report = rain.refresh(net, NOW)["aemet"]
    assert net.asked == ["2026-11-21", "2026-12-06"] and not report["errors"]
    assert rain.daily([CODE])[CODE][epoch_day(date(2026, 11, 21))] == 12.4
    other = FakeNet(key="secret", http_error=500)
    assert len(rain.refresh(other, NOW)["aemet"]["errors"]) == 1 and len(other.asked) == 1
    rain.close()
