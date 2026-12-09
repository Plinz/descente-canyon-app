"""The rain gauges that only serve estimates: their readers (MeteoHub, IPMA, DWD) and which canyons
read them."""
from __future__ import annotations

import io
import json
import zipfile
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import dwd as DWD
from dcserver.predictions.rain_networks import ipma as IPMA
from dcserver.predictions.rain_networks import meteohub as MH

REPO = Path(__file__).resolve().parents[2]
NOW = datetime(2026, 12, 8, 12, 0, tzinfo=timezone.utc).timestamp()
YESTERDAY = epoch_day(date(2026, 12, 7))


def _store(tmp_path, reader, stations):
    path = tmp_path / "modele_statistique" / f"{reader.PREFIX.lower()}rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": stations}))
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {reader.PREFIX: reader})


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls, self.asked = answer, 0, []

    def get_json(self, url, params=None):
        self.calls += 1
        self.asked.append(params)
        return self.answer(url, params)

    def get_bytes(self, url, params=None):
        self.calls += 1
        self.asked.append(url)
        return self.answer(url, params)


def _station(network="dpcn-umbria", latitude=43.0, longitude=12.5):
    return {"label": "A", "network": network, "latitude": latitude, "longitude": longitude, "seriesEnd": "2026-11-29"}


def _values(first: datetime, step: timedelta, count: int, mm: float, rel: int = 1) -> list[dict]:
    return [{"ref": (first + step * k).strftime("%Y-%m-%dT%H:%M:%S"), "val": mm, "rel": rel} for k in range(count)]


def test_meteohub_sums_a_local_day_and_asks_only_the_days_it_lacks(tmp_path):
    code = MH.code_of("dpcn-umbria", 43.0, 12.5)
    store = _store(tmp_path, MH, {code: _station()})
    # The local day of Rome starts at 23:00 UTC in winter; each value ends its quarter of an hour.
    first = datetime(2026, 12, 6, 23, 15)

    def answer(url, params):
        if not params["q"].startswith("reftime: >=2026-12-06 23:00,<=2026-12-07 23:00;product:B13011"):
            return {"data": []}
        quarters = _values(first, timedelta(minutes=15), 96, 0.1)
        # The value ending at the day's first midnight is the day before's.
        quarters += _values(datetime(2026, 12, 6, 23, 0), timedelta(), 1, 50.0)
        # The same rain by the hour, less complete, is not added to the quarters.
        hours = _values(datetime(2026, 12, 7, 0, 0), timedelta(hours=1), 10, 1.0)
        return {"data": [{"stat": {"lat": 43.0, "lon": 12.5}, "prod": [
            {"var": "B13011", "trange": "1,0,900", "val": quarters}, {"var": "B13011", "trange": "1,0,3600", "val": hours}]}]}

    net = FakeNet(answer)
    store.refresh(net, NOW)
    assert store.daily([code])[code] == {YESTERDAY: 9.6}
    assert net.calls == MH.OPEN_DAYS
    store.refresh(net, NOW)
    assert net.calls == 2 * MH.OPEN_DAYS - 1
    store.close()


def test_meteohub_leaves_an_incomplete_day_and_an_unreliable_value(tmp_path):
    code = MH.code_of("dpcn-umbria", 43.0, 12.5)
    store = _store(tmp_path, MH, {code: _station()})

    def answer(url, params):
        quarters = _values(datetime(2026, 12, 6, 23, 15), timedelta(minutes=15), 80, 0.1)
        quarters += _values(datetime(2026, 12, 7, 19, 15), timedelta(minutes=15), 16, 0.1, rel=0)
        return {"data": [{"stat": {"lat": 43.0, "lon": 12.5}, "prod": [{"var": "B13011", "trange": "1,0,900", "val": quarters}]}]}

    store.refresh(FakeNet(answer), NOW)
    assert store.daily([code]) == {}
    store.close()


def test_ipma_adds_up_the_hours_of_the_runs(tmp_path):
    store = _store(tmp_path, IPMA, {"IPMA_1": {"label": "A", "latitude": 38.5, "longitude": -28.0, "seriesEnd": "2026-12-06"}})

    def hours(first, last):
        return {f"2026-12-07T{h:02d}:00": {"1": {"precAcumulada": 0.5}, "2": {"precAcumulada": 9.0}} for h in range(first, last)}

    def answer(url, params):
        return {**hours(1, 24), "2026-12-08T00:00": {"1": {"precAcumulada": -99.0}}}

    store.refresh(FakeNet(answer), NOW)
    assert store.daily(["IPMA_1"])["IPMA_1"] == {YESTERDAY: 11.5}
    store.close()


def _zip(rows: list[str]) -> bytes:
    content = io.BytesIO()
    with zipfile.ZipFile(content, "w") as archive:
        archive.writestr("produkt_nieder_tag_x.txt", "STATIONS_ID;MESS_DATUM;QN_6;  RS; RSF;eor\n" + "\n".join(rows) + "\n")
    return content.getvalue()


def test_dwd_reads_the_days_and_skips_a_station_that_has_yesterday(tmp_path):
    stations = {code: {"label": code, "latitude": 47.5, "longitude": 11.0, "seriesEnd": "2026-12-01"} for code in ("DWD_00001", "DWD_00002")}
    store = _store(tmp_path, DWD, stations)

    def answer(url, params):
        if "00001" in url:
            return _zip(["1;20261201;9;   3.0;1;eor", "1;20261206;9;-999;1;eor", "1;20261207;9;  12.5;1;eor"])
        return _zip(["2;20261206;9;   1.0;1;eor"])

    net = FakeNet(answer)
    store.refresh(net, NOW)
    assert store.daily(["DWD_00001"])["DWD_00001"] == {YESTERDAY: 12.5}
    store.refresh(net, NOW)
    assert [url for url in net.asked[2:]] == [f"{DWD.BASE}tageswerte_RR_00002_akt.zip"]
    store.close()


def test_the_serving_list_only_holds_canyons_without_gauges_of_the_model():
    assets = REPO / "modele_statistique"
    serving = json.loads((assets / "serving_rain_gauges.json").read_text())["canyons"]
    lookups = json.loads((assets / "runtime_feature_lookups.json").read_text())["canyons"]
    known = {code for prefix in ("mh", "ipma", "dwd") for code in json.loads((assets / f"{prefix}_rain.json").read_text())["stations"]}
    assert serving
    for canyon, gauges in serving.items():
        assert not any(key.startswith("mf") for key in lookups.get(canyon, {})), canyon
        assert gauges and all(code in known and km <= 25 for code, km in gauges), canyon
