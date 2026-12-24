"""Rain gauge files: a copy is read again until it holds the day the features read."""
from __future__ import annotations

import gzip
import io
import json
import os
import urllib.error
from datetime import date, datetime, timedelta, timezone

from dcserver.predictions import gauges as G

TODAY = date(2026, 12, 1)
DAILY_HEADER = "NUM_POSTE;NOM_USUEL;LAT;LON;ALTI;AAAAMMJJ;RR;QRR"
HOURLY_HEADER = "NUM_POSTE;NOM_USUEL;LAT;LON;ALTI;AAAAMMJJHH;RR1;QRR1"


def at(day: date, hour: int, minute: int = 0) -> float:
    return datetime(day.year, day.month, day.day, hour, minute, tzinfo=timezone.utc).timestamp()


def daily_file(last_day: date, rain: float = 2.0) -> bytes:
    lines = [DAILY_HEADER]
    for offset in range(5, -1, -1):
        day = last_day - timedelta(days=offset)
        lines.append(f"06037002;CAUSSOLS;43;6;1000;{day:%Y%m%d};{rain};1")
    return gzip.compress("\n".join(lines).encode())


def hourly_file(today: date | None) -> bytes:
    """The hourly file published on [today] (hours of yesterday 07 UTC to today 03 UTC), or one
    with no hour of that window."""
    lines = [HOURLY_HEADER]
    if today is not None:
        yesterday = today - timedelta(days=1)
        lines += [f"06037002;CAUSSOLS;43;6;1000;{yesterday:%Y%m%d}{h:02d};1.0;1" for h in range(7, 24)]
        lines += [f"06037002;CAUSSOLS;43;6;1000;{today:%Y%m%d}{h:02d};0.0;1" for h in range(0, 4)]
    return gzip.compress("\n".join(lines).encode())


class Response(io.BytesIO):
    def __init__(self, data: bytes, modified: str) -> None:
        super().__init__(data)
        self.headers = {"Last-Modified": modified}


class Server:
    """Météo-France and MeteoSwiss as seen by open_url: one file per URL, its Last-Modified, the
    conditional requests answered by NOT_MODIFIED."""

    def __init__(self) -> None:
        self.files: dict[str, tuple[bytes, str]] = {}
        self.calls: list[tuple[str, str | None]] = []

    def put(self, kind: str, data: bytes, modified: str) -> None:
        self.files[self.url(kind)] = (data, modified)

    @staticmethod
    def url(kind: str) -> str:
        if kind == "swiss":
            return G.METEO_SWISS.format(network="ogd-smn", abbr="sio")
        template = G.METEO_FRANCE_DAILY if kind == "daily" else G.METEO_FRANCE_HOURLY
        return template.format(dept="06", first=TODAY.year - 1, last=TODAY.year)

    def open_url(self, url: str, if_modified_since: str | None = None):
        self.calls.append((url, if_modified_since))
        if url not in self.files:
            return None
        data, modified = self.files[url]
        if if_modified_since == modified:
            return G.NOT_MODIFIED
        return Response(data, modified)

    def requests(self, kind: str) -> list[str | None]:
        return [since for url, since in self.calls if url == self.url(kind)]


def tables(tmp_path, server: Server, now: float) -> G.GaugeTables:
    return G.GaugeTables(tmp_path, server.open_url, clock=lambda: now)


def test_a_daily_copy_without_the_day_the_features_read_is_read_again_until_it_has_it(tmp_path):
    server = Server()
    # 06:57 UTC: the file of the day before (it stops at J-3), the new one comes at 10:34.
    server.put("daily", daily_file(TODAY - timedelta(days=3)), "Mon, 30 Nov 2026 10:34:00 GMT")
    morning = tables(tmp_path, server, at(TODAY, 6, 57))
    assert G.epoch_day(TODAY - timedelta(days=2)) not in morning.daily("06", TODAY)["06037002"]
    assert morning.incomplete == ["FR_06"] and morning.downloads == 1

    # Within the hour: the copy is used as it is, nothing asked.
    soon = tables(tmp_path, server, at(TODAY, 7, 30))
    soon.daily("06", TODAY)
    assert server.requests("daily") == [None]

    # An hour later the file has not changed: a conditional request, a 304, the copy kept.
    later = tables(tmp_path, server, at(TODAY, 8, 0))
    later.daily("06", TODAY)
    assert server.requests("daily")[-1] == "Mon, 30 Nov 2026 10:34:00 GMT"
    assert later.not_modified == 1 and later.downloads == 0 and later.incomplete == ["FR_06"]

    # Once published, the new file is read and kept for the rest of the day.
    server.put("daily", daily_file(TODAY - timedelta(days=1), rain=7.0), "Tue, 01 Dec 2026 10:34:19 GMT")
    noon = tables(tmp_path, server, at(TODAY, 12, 40))
    rain = noon.daily("06", TODAY)["06037002"]
    assert rain[G.epoch_day(TODAY - timedelta(days=2))] == 7.0
    assert noon.incomplete == [] and noon.downloads == 1
    calls = len(server.calls)
    tables(tmp_path, server, at(TODAY, 18, 40)).daily("06", TODAY)
    assert len(server.calls) == calls


def test_a_complete_daily_copy_is_asked_again_until_todays_publication(tmp_path):
    server = Server()
    # At night the file of the day before already holds J-2 for most gauges.
    server.put("daily", daily_file(TODAY - timedelta(days=2)), "Mon, 30 Nov 2026 06:57:00 GMT")
    night = tables(tmp_path, server, at(TODAY, 0, 20))
    night.daily("06", TODAY)
    assert night.incomplete == [] and night.downloads == 1

    # Today's publication fills in what was missing.
    server.put("daily", daily_file(TODAY - timedelta(days=1), rain=7.0), "Tue, 01 Dec 2026 06:57:00 GMT")
    noon = tables(tmp_path, server, at(TODAY, 12, 40))
    assert noon.daily("06", TODAY)["06037002"][G.epoch_day(TODAY - timedelta(days=1))] == 7.0
    calls = len(server.calls)
    tables(tmp_path, server, at(TODAY, 18, 40)).daily("06", TODAY)
    assert len(server.calls) == calls


def test_a_new_day_starts_from_the_last_copy_when_the_file_has_not_changed(tmp_path):
    server = Server()
    yesterday = TODAY - timedelta(days=1)
    # The file of the day before stops at its J-2: complete then, one day short today.
    server.put("daily", daily_file(yesterday - timedelta(days=2)), "Mon, 30 Nov 2026 10:34:00 GMT")
    server.put("hourly", hourly_file(yesterday), "Mon, 30 Nov 2026 06:44:28 GMT")
    first = tables(tmp_path, server, at(yesterday, 12, 40))
    first.daily("06", yesterday)
    assert first.hourly("06", yesterday) and first.incomplete == []

    night = tables(tmp_path, server, at(TODAY, 0, 20))
    # Neither file changed: two 304, the daily series kept, yesterday's hourly sums dropped.
    assert "06037002" in night.daily("06", TODAY)
    assert night.hourly("06", TODAY) == {}
    assert night.not_modified == 2 and night.downloads == 0
    assert server.requests("daily")[-1] == "Mon, 30 Nov 2026 10:34:00 GMT"
    assert server.requests("hourly")[-1] == "Mon, 30 Nov 2026 06:44:28 GMT"
    assert sorted(night.incomplete) == ["FRH_06", "FR_06"]
    # One copy per file: the older day's is gone.
    assert sorted(p.name for p in tmp_path.iterdir()) == ["FRH_06_2026-12-01.json", "FR_06_2026-12-01.json"]

    server.put("hourly", hourly_file(TODAY), "Tue, 01 Dec 2026 06:44:10 GMT")
    morning = tables(tmp_path, server, at(TODAY, 6, 40))
    assert morning.hourly("06", TODAY)["06037002"] > 17.0


def test_an_hourly_file_without_yesterdays_hours_is_read_again(tmp_path):
    server = Server()
    server.put("hourly", hourly_file(None), "Mon, 30 Nov 2026 06:44:28 GMT")
    early = tables(tmp_path, server, at(TODAY, 6, 57))
    assert early.hourly("06", TODAY) == {} and early.incomplete == ["FRH_06"]
    server.put("hourly", hourly_file(TODAY), "Tue, 01 Dec 2026 07:10:00 GMT")
    later = tables(tmp_path, server, at(TODAY, 8, 0))
    assert later.hourly("06", TODAY)["06037002"] > 17.0
    assert later.incomplete == []


def test_a_swiss_station_is_read_again_until_it_has_yesterday(tmp_path):
    def csv(last: date) -> bytes:
        rows = ["station_abbr;reference_timestamp;rre150d0"]
        rows += [f"SIO;{last - timedelta(days=k):%d.%m.%Y} 00:00;{k}.5" for k in range(3, -1, -1)]
        return "\n".join(rows).encode("iso-8859-1")

    server = Server()
    server.put("swiss", csv(TODAY - timedelta(days=2)), "Tue, 01 Dec 2026 05:00:00 GMT")
    early = tables(tmp_path, server, at(TODAY, 6, 40))
    _, automatic = early.rain_for(["CHS_SIO"], TODAY)
    assert automatic == {} and early.incomplete == ["CHS_SIO"]
    server.put("swiss", csv(TODAY - timedelta(days=1)), "Tue, 01 Dec 2026 11:27:02 GMT")
    later = tables(tmp_path, server, at(TODAY, 12, 40))
    _, automatic = later.rain_for(["CHS_SIO"], TODAY)
    assert automatic == {"CHS_SIO": 0.5} and later.incomplete == []


def test_a_copy_kept_by_the_previous_version_is_read(tmp_path):
    # Written at 06:57 by the version that trusted 06:15 UTC: the table alone.
    old = tmp_path / "FR_06_2026-12-01.json"
    old.write_text(json.dumps({"06037002": {str(G.epoch_day(TODAY - timedelta(days=3))): 1.0}}))
    stamp = at(TODAY, 6, 57)
    os.utime(old, (stamp, stamp))
    server = Server()
    server.put("daily", daily_file(TODAY - timedelta(days=1)), "Tue, 01 Dec 2026 10:34:19 GMT")
    # Within the hour of that copy: used as it is.
    assert tables(tmp_path, server, at(TODAY, 7, 30)).daily("06", TODAY) == {"06037002": {G.epoch_day(TODAY - timedelta(days=3)): 1.0}}
    assert server.calls == []
    # Then read again (no Last-Modified kept: a plain download).
    noon = tables(tmp_path, server, at(TODAY, 12, 40))
    assert G.epoch_day(TODAY - timedelta(days=2)) in noon.daily("06", TODAY)["06037002"]
    assert server.requests("daily") == [None]


def test_a_failed_download_is_retried_an_hour_later(tmp_path):
    def broken(url, if_modified_since=None):
        raise OSError("timed out")

    first = G.GaugeTables(tmp_path, broken, clock=lambda: at(TODAY, 6, 40))
    assert first.daily("06", TODAY) == {} and first.errors and first.incomplete == ["FR_06"]
    server = Server()
    server.put("daily", daily_file(TODAY - timedelta(days=1)), "Tue, 01 Dec 2026 10:34:19 GMT")
    tables(tmp_path, server, at(TODAY, 7, 0)).daily("06", TODAY)
    assert server.calls == []
    assert tables(tmp_path, server, at(TODAY, 7, 41)).daily("06", TODAY)


def test_http_stream_answers_not_modified_to_a_304(monkeypatch):
    seen = {}

    def urlopen(request, timeout):
        seen.update(request.headers)
        raise urllib.error.HTTPError(request.full_url, 304, "Not Modified", {}, None)

    monkeypatch.setattr(G.urllib.request, "urlopen", urlopen)
    assert G.http_stream("https://example.invalid/f.csv.gz", "ua", if_modified_since="Tue, 01 Dec 2026 10:34:19 GMT") is G.NOT_MODIFIED
    assert seen["If-modified-since"] == "Tue, 01 Dec 2026 10:34:19 GMT"


def test_http_stream_answers_none_to_a_404(monkeypatch):
    def urlopen(request, timeout):
        raise urllib.error.HTTPError(request.full_url, 404, "Not Found", {}, None)

    monkeypatch.setattr(G.urllib.request, "urlopen", urlopen)
    assert G.http_stream("https://example.invalid/f.csv.gz", "ua") is None


def test_a_swiss_file_started_again_on_1_january_keeps_the_last_weeks_of_the_year_before(tmp_path):
    def csv(first: date, last: date) -> bytes:
        days = [first + timedelta(days=k) for k in range((last - first).days + 1)]
        return "\n".join(["station_abbr;reference_timestamp;rre150d0"] + [f"SIO;{d:%d.%m.%Y} 00:00;1.0" for d in days]).encode("iso-8859-1")

    server = Server()
    before, today = date(2026, 12, 31), date(2027, 1, 3)
    server.put("swiss", csv(date(2026, 1, 1), date(2026, 12, 30)), "Thu, 31 Dec 2026 11:27:02 GMT")
    tables(tmp_path, server, at(before, 12, 40)).swiss("CHS_SIO", before)
    server.put("swiss", csv(date(2027, 1, 1), date(2027, 1, 2)), "Sun, 03 Jan 2027 11:27:02 GMT")
    rain = tables(tmp_path, server, at(today, 12, 40)).swiss("CHS_SIO", today)
    # The new file, and what the copy kept of the 30 days the features read (31 December is in no file).
    missing = G.epoch_day(date(2026, 12, 31))
    assert set(rain) == set(range(G.epoch_day(today) - G.KEEP_DAYS, G.epoch_day(today))) - {missing}


def test_the_french_files_keep_their_old_name_until_they_are_renamed_in_january(tmp_path):
    server = Server()
    today = date(2027, 1, 2)
    server.put("daily", daily_file(today - timedelta(days=2)), "Sat, 02 Jan 2027 10:34:19 GMT")  # ..._2025-2026
    early = tables(tmp_path, server, at(today, 12, 40))
    assert "06037002" in early.daily("06", today) and early.incomplete == []
    renamed = G.METEO_FRANCE_DAILY.format(dept="06", first=2026, last=2027)
    server.files[renamed] = (daily_file(today, rain=9.0), "Sun, 03 Jan 2027 10:34:19 GMT")
    later = tables(tmp_path, server, at(today + timedelta(days=1), 12, 40))
    assert later.daily("06", today + timedelta(days=1))["06037002"][G.epoch_day(today)] == 9.0
