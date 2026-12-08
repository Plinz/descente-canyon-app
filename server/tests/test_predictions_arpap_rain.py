from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import gauges as G
from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import arpap as AR

CODE = "ARPAP_PIE-001003-900"
# 2026-12-07 09:00 in Rome.
NOW = datetime(2026, 12, 7, 9, 0, tzinfo=AR.ZONE).timestamp()


def _asset(repo):
    path = repo / "modele_statistique" / "arpap_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {CODE: {
        "stationCode": "250", "label": "ALA DI STURA", "latitude": 45.31, "longitude": 7.31,
        "seriesEnd": "2026-12-02", "recentStart": epoch_day(date(2026, 12, 1)), "recent": [1.0, 2.0]}}}))


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_json(self, url, params=None):
        self.calls += 1
        return self.answer(url, params)


def _store(tmp_path):
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {AR.PREFIX: AR})


def _hour(day: int, hour: int, mm: float, station: str = "250") -> dict:
    moment = datetime(2026, 12, day, hour, tzinfo=AR.ZONE) if hour < 24 else datetime(2026, 12, day + 1, 0, tzinfo=AR.ZONE)
    return {"station_code": station, "date": moment.isoformat(), "cum_rain_1h": mm}


def test_local_days_from_the_hours_then_the_validated_rain(tmp_path):
    _asset(tmp_path)
    calls = []

    def fake(url, params):
        calls.append((url, params))
        if url == AR.REALTIME_API:
            rows = [_hour(5, h, 0.5) for h in range(1, 25)]          # all of the 5th: 12 mm
            rows += [_hour(6, h, 1.0) for h in range(1, 12)]         # 11 hours of the 6th: left out
            rows += [_hour(5, h, 9.0, station="999") for h in range(1, 25)]  # not a gauge of the asset
            return {"page": params["page"], "total_pages": 1, "data": rows}
        assert url == AR.DAILY_API and params["data_min"] == "2026-12-03"
        return {"next": None, "results": [
            {"data": "2026-12-03", "ptot": 4.2, "fk_id_punto_misura_meteo": "https://x/punti_misura_meteo/PIE-001003-900/"},
            {"data": "2026-12-03", "ptot": 7.0, "fk_id_punto_misura_meteo": "https://x/punti_misura_meteo/PIE-001003-999/"}]}

    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(fake), NOW)["arpap"]
    # The validated value of a gauge that is not of the asset is left out.
    assert report["calls"] == 2 and report["days"] == 1 and report["samples"] == 35 and not report["errors"]
    values = rain.daily([CODE, "ARPAP_OTHER"])[CODE]
    assert values[epoch_day(date(2026, 12, 1))] == 1.0 and values[epoch_day(date(2026, 12, 3))] == 4.2
    assert values[epoch_day(date(2026, 12, 5))] == 12.0 and epoch_day(date(2026, 12, 6)) not in values

    # The validated value replaces the real-time sum; a later real-time read never writes over it.
    def validated(url, params):
        if url == AR.REALTIME_API:
            return {"page": 1, "total_pages": 1, "data": [_hour(5, h, 1.0) for h in range(1, 25)]}
        return {"next": None, "results": [{"data": "2026-12-05", "ptot": 11.6, "fk_id_punto_misura_meteo": "https://x/PIE-001003-900/"}]}

    rain.refresh(FakeNet(validated), NOW)
    rain.refresh(FakeNet(validated), NOW)
    assert rain.daily([CODE])[CODE][epoch_day(date(2026, 12, 5))] == 11.6
    rain.close()


def test_a_failing_feed_is_reported_and_the_rain_tables_read_the_gauges(tmp_path):
    _asset(tmp_path)

    def failing(url, params):
        raise OSError("down")

    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(failing), NOW)["arpap"]
    assert len(report["errors"]) == 2 and report["days"] == 0
    tables = G.GaugeTables(tmp_path / "gauges", lambda *a, **k: None)
    daily, automatic = tables.rain_for([CODE], date(2026, 12, 3), rain.daily)
    assert daily[CODE][epoch_day(date(2026, 12, 2))] == 2.0 and automatic == {CODE: 2.0}
    rain.close()
