from __future__ import annotations

import gzip
import json
from datetime import date, datetime, timedelta, timezone

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import arso as ARSO

CODE = "ARSO_27"
NOW = datetime(2026, 12, 7, 8, 0, tzinfo=timezone.utc).timestamp()


def _asset(repo, codes=(CODE,)):
    path = repo / "modele_statistique" / "arso_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {code: {"station": "BORST_", "label": "Boršt", "latitude": 46.1, "longitude": 14.2,
                                                    "seriesEnd": "2026-12-03"} for code in codes}}))


class FakeNet:
    def __init__(self, text, content):
        self.text, self.content, self.calls = text, content, 0

    def get_text(self, url, params=None):
        self.calls += 1
        return self.text(url, params)

    def get_bytes(self, url, headers=None):
        self.calls += 1
        return self.content(url, headers)


def _half_hours(first_end: datetime, count: int, mm: float) -> str:
    """Archive page: stamps in minutes since 1800, CET, end of the half hour."""
    stamps = [int((first_end + i * timedelta(minutes=30) - datetime(1800, 1, 1)).total_seconds() // 60) for i in range(count)]
    points = ", ".join(f'_{stamp}:{{p0:"{mm}"}}' for stamp in stamps) + ", _999999999:{}"
    return "AcademaPUJS.set( { points:{_27:{" + points + "}}})"


def _recent(start: datetime, count: int, mm: float) -> bytes:
    entries = []
    for i in range(count):
        begin = start + i * timedelta(minutes=10)
        entries.append(f"<metData><validStart>{begin:%d.%m.%Y %H:%M} UTC</validStart>"
                       f"<validEnd>{begin + timedelta(minutes=10):%d.%m.%Y %H:%M} UTC</validEnd><rr_val>{mm}</rr_val></metData>")
    return f"<data>{''.join(entries)}</data>".encode()


def test_the_archive_days_then_yesterday_from_the_ten_minutes(tmp_path):
    _asset(tmp_path)

    def archive(url, params):
        assert url == ARSO.ARCHIVE and params["id"] == "27" and params["d1"] == "2026-12-04" and params["d2"] == "2026-12-07"
        # The 4th: from 07:30 CET on the 4th to 07:00 CET on the 5th; then 40 half hours of the 5th only.
        return _half_hours(datetime(2026, 12, 4, 7, 30), 48 + 40, 0.5)

    def recent(url, headers):
        assert url == ARSO.RECENT.format(station="BORST_") and headers == {"Accept-Encoding": "gzip"}
        # From 06:00 UTC on the 4th: the 4th (the archive keeps it), the 5th, the 6th, then 2 hours of the 7th.
        return gzip.compress(_recent(datetime(2026, 12, 4, 6, 0), 3 * 144 + 12, 0.1))

    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {ARSO.PREFIX: ARSO})
    net = FakeNet(archive, recent)
    report = rain.refresh(net, NOW)["arso"]
    assert report["calls"] == 2 and report["days"] == 1 and report["samples"] == 444 and not report["errors"]
    values = rain.daily([CODE])[CODE]
    assert values == {epoch_day(date(2026, 12, 4)): 24.0, epoch_day(date(2026, 12, 5)): 14.4, epoch_day(date(2026, 12, 6)): 14.4}
    rain.close()


def test_a_source_is_given_up_after_failures_in_a_row(tmp_path):
    _asset(tmp_path, [f"ARSO_{i}" for i in range(6)])

    def down(url, extra):
        raise OSError("down")

    rain = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {ARSO.PREFIX: ARSO})
    report = rain.refresh(FakeNet(down, down), NOW)["arso"]
    assert report["calls"] == 2 * ARSO.MAX_FAILURES and report["errors"] and report["days"] == 0
    rain.close()
