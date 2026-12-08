from __future__ import annotations

import gzip
import json
from datetime import date, datetime, timedelta

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import arpav as AV

CODE = "ARPAV_3"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=AV.ZONE).timestamp()


def _asset(repo):
    path = repo / "modele_statistique" / "arpav_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {CODE: {
        "station": 300000158, "latitude": 46.5, "longitude": 11.87, "seriesEnd": "2026-12-02"}}}))


def _table(rows: list[tuple[str, str, str]]) -> bytes:
    data = [{"dataora": stamp, "valore": value, "tipo": kind} for stamp, value, kind in rows]
    return gzip.compress(json.dumps({"success": True, "data": data}).encode())


def _slots(day: int, mm: float, count: int = 288) -> list[tuple[str, str, str]]:
    """The 5-minute rows of December [day]: stamped 00:05 to 00:00 of the next day."""
    start = datetime(2026, 12, day)
    return [((start + timedelta(minutes=5 * i)).isoformat(), str(mm), "PREC") for i in range(1, count + 1)]


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls, self.urls = answer, 0, []

    def get_bytes(self, url, params=None, headers=None):
        assert params == {"codseqst": 300000158} and headers == {"Accept-Encoding": "gzip"}
        self.calls += 1
        self.urls.append(url)
        return self.answer(url)


def _store(tmp_path):
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {AV.PREFIX: AV})


def test_the_daily_table_and_yesterday_from_the_slots_until_it_has_it(tmp_path):
    _asset(tmp_path)

    def morning(url):
        if url == AV.DAILY_URL:
            return _table([("2026-12-02T00:00:00", "9.0", "PREC"), ("2026-12-06T00:00:00", "4.2", "PREC"),
                           ("2026-12-06T00:00:00", "7.0", "TARIA2M")])
        # The 6th is already in the table, today is not over.
        return _table(_slots(6, 0.1) + _slots(7, 0.05) + _slots(8, 1.0, count=100))

    rain = _store(tmp_path)
    net = FakeNet(morning)
    report = rain.refresh(net, NOW)["arpav"]
    assert net.urls == [AV.DAILY_URL, AV.SLOTS_URL] and report["days"] == 2 and not report["errors"]
    values = rain.daily([CODE])[CODE]
    assert values == {epoch_day(date(2026, 12, 6)): 4.2, epoch_day(date(2026, 12, 7)): 14.4}

    # In the afternoon the table has yesterday: one call, and its value replaces the sum.
    net = FakeNet(lambda url: _table([("2026-12-07T00:00:00", "14.6", "PREC")]))
    rain.refresh(net, NOW)
    assert net.urls == [AV.DAILY_URL] and rain.daily([CODE])[CODE][epoch_day(date(2026, 12, 7))] == 14.6
    rain.close()


def test_a_day_with_missing_slots_is_left_out(tmp_path):
    _asset(tmp_path)
    rain = _store(tmp_path)
    rain.refresh(FakeNet(lambda url: _table([]) if url == AV.DAILY_URL else _table(_slots(7, 1.0, count=200))), NOW)
    assert CODE not in rain.daily([CODE])
    rain.close()
