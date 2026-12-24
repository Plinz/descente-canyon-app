"""Rain gauges near the canyons: Python twin of the app's RainGaugeSource.

* Météo-France daily climatology, one gzipped CSV per department (RR, 06-06 UTC), read for the last
  35 days;
* Météo-France hourly file, one per department (about 200 MB of text): yesterday's rain at the
  automatic gauges, sum of RR1 for the hours ending 07 UTC yesterday to 06 UTC today, the hours
  still missing in the morning file estimated as 0.125 x sqrt(sum) each (gauges with fewer than 18
  hours left out);
* MeteoSwiss SwissMetNet (CHS_<abbr>) and precipitation (CHP_<abbr>) stations, daily file;
* SAIH Ebro rain gauges (SAIH_<station>), read by ``saih_rain.py``, and every other network, read
  by its module of ``rain_networks`` (``<PREFIX>_<gauge>`` codes; Météo-France's are digits).

The server reads each file for every canyon, where every phone used to download the 7 to 33 MB
hourly file of its department. A copy is kept until it holds the day the features read (the
daily file's J-2, the hourly file's yesterday, MeteoSwiss's yesterday), then for the rest of the
day: the publication times move (an hour later in UTC in winter, hours late on some days), so no
clock time says when a file is new. An incomplete copy is checked again every hour at most, with
If-Modified-Since: an unchanged file costs a 304.
"""
from __future__ import annotations

import gzip
import io
import json
import math
import re
import time
import urllib.error
import urllib.request
from collections.abc import Callable, Iterable
from datetime import date, datetime, timedelta, timezone
from email.utils import parsedate_to_datetime
from pathlib import Path
from typing import Any

from ..publish import atomic_write_bytes
from .days import epoch_day
from .net import Net

METEO_FRANCE_DAILY = "https://meteofrance.s3.sbg.io.cloud.ovh.net/data/synchro_ftp/BASE/QUOT/Q_{dept}_latest-{first}-{last}_RR-T-Vent.csv.gz"
METEO_FRANCE_HOURLY = "https://meteofrance.s3.sbg.io.cloud.ovh.net/data/synchro_ftp/BASE/HOR/H_{dept}_latest-{first}-{last}.csv.gz"
METEO_SWISS = "https://data.geo.admin.ch/ch.meteoschweiz.{network}/{abbr}/{network}_{abbr}_d_recent.csv"
KEEP_DAYS = 35
MIN_HOURS = 18
DAY_HOURS = 24
MISSING_HOUR_RAIN_FACTOR = 0.125
# The last day of the daily file the features read (meteofrance.features_for: J-2).
DAILY_LAST_DAY_LAG = 2
RECHECK_S = 3600


class _NotModified:
    def __repr__(self) -> str:
        return "NOT_MODIFIED"


# What [http_stream] returns for a 304: the file has not changed since If-Modified-Since.
NOT_MODIFIED: Any = _NotModified()


def department_of(code: str) -> str:
    return code[:3] if code.startswith(("97", "98")) else code[:2]


def is_swiss(code: str) -> bool:
    return code.startswith(("CHS_", "CHP_"))


def is_saih(code: str) -> bool:
    return code.startswith("SAIH_")


def is_meteo_france(code: str) -> bool:
    return code.isdigit()


def published_since(modified: str | None, day: date) -> bool:
    """Whether the HTTP date [modified] is of [day] (UTC) or later."""
    try:
        return parsedate_to_datetime(modified).astimezone(timezone.utc).date() >= day
    except (TypeError, ValueError):
        return False


def http_stream(url: str, user_agent: str, timeout: int = 300, if_modified_since: str | None = None):
    """The response, None for a 404, NOT_MODIFIED for a 304."""
    headers = {}
    if if_modified_since:
        headers["If-Modified-Since"] = if_modified_since
    try:
        return Net(user_agent, {}, timeout=timeout).open(url, headers=headers)
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        if error.code == 304:
            return NOT_MODIFIED
        raise


def last_modified(response) -> str | None:
    headers = getattr(response, "headers", None)
    return headers.get("Last-Modified") if headers is not None else None


def parse_meteo_france_daily(lines: Iterable[str], first_day: date) -> dict[str, dict[int, float]]:
    iterator = iter(lines)
    header = next(iterator, "").rstrip("\n").split(";")
    try:
        station_index, date_index, rain_index = header.index("NUM_POSTE"), header.index("AAAAMMJJ"), header.index("RR")
    except ValueError:
        return {}
    first_key = first_day.strftime("%Y%m%d")
    output: dict[str, dict[int, float]] = {}
    for line in iterator:
        columns = line.rstrip("\n").split(";")
        if len(columns) <= rain_index or columns[date_index] < first_key:
            continue
        try:
            rain = float(columns[rain_index])
            day = datetime.strptime(columns[date_index], "%Y%m%d").date()
        except ValueError:
            continue
        output.setdefault(columns[station_index], {})[epoch_day(day)] = rain
    return output


def parse_meteo_france_hourly(lines: Iterable[str], today: date) -> dict[str, float]:
    iterator = iter(lines)
    header = next(iterator, "").rstrip("\n").split(";")
    try:
        station_index, hour_index, rain_index = header.index("NUM_POSTE"), header.index("AAAAMMJJHH"), header.index("RR1")
    except ValueError:
        return {}
    yesterday = today - timedelta(days=1)
    first_hour = yesterday.strftime("%Y%m%d") + "07"
    last_hour = today.strftime("%Y%m%d") + "06"
    # Two years of hours, about 200 MB of text: only the lines of the two days are split.
    day_marks = (";" + yesterday.strftime("%Y%m%d"), ";" + today.strftime("%Y%m%d"))
    sums: dict[str, float] = {}
    hours: dict[str, int] = {}
    for line in iterator:
        if day_marks[0] not in line and day_marks[1] not in line:
            continue
        columns = line.rstrip("\n").split(";")
        if len(columns) <= max(rain_index, hour_index):
            continue
        hour = columns[hour_index]
        if len(hour) != len(first_hour) or not first_hour <= hour <= last_hour:
            continue
        try:
            rain = float(columns[rain_index])
        except ValueError:
            continue
        station = columns[station_index]
        sums[station] = sums.get(station, 0.0) + rain
        hours[station] = hours.get(station, 0) + 1
    return {
        station: total + MISSING_HOUR_RAIN_FACTOR * max(DAY_HOURS - hours[station], 0) * math.sqrt(total)
        for station, total in sums.items()
        if hours[station] >= MIN_HOURS
    }


def parse_meteo_swiss(text: str) -> dict[int, float]:
    lines = [line for line in text.splitlines() if line.strip()]
    if not lines:
        return {}
    header = lines[0].split(";")
    try:
        date_index, rain_index = header.index("reference_timestamp"), header.index("rre150d0")
    except ValueError:
        return {}
    output = {}
    for line in lines[1:]:
        columns = line.split(";")
        if len(columns) <= max(date_index, rain_index):
            continue
        try:
            rain = float(columns[rain_index].strip())
            day = datetime.strptime(columns[date_index][:10], "%d.%m.%Y").date()
        except ValueError:
            continue
        output[epoch_day(day)] = rain
    return output


# A download: (table, url, Last-Modified), NOT_MODIFIED, or None when there is no file.
Fetched = tuple[dict, str, str | None] | Any | None


class GaugeTables:
    """The tables of the day, kept on disk as {table, url, lastModified, checkedAt}: read again
    until they hold the day the features read (see the module docstring)."""

    def __init__(self, directory: Path, open_url: Callable[..., Any], clock: Callable[[], float] = time.time) -> None:
        self.directory = directory
        # open_url(url, if_modified_since=None): the response, None (404) or NOT_MODIFIED (304).
        self.open_url = open_url
        self.clock = clock
        directory.mkdir(parents=True, exist_ok=True)
        self.downloads = 0
        self.not_modified = 0
        self.errors: list[str] = []
        # Tables still without the day the features read after this run.
        self.incomplete: list[str] = []
        self._memory: dict[tuple[str, date], dict] = {}

    def _files(self, key: str) -> list[Path]:
        pattern = re.compile(re.escape(key) + r"_\d{4}-\d{2}-\d{2}\.json")
        return sorted(p for p in self.directory.glob(f"{key}_*.json") if pattern.fullmatch(p.name))

    def _load(self, path: Path) -> dict | None:
        try:
            data = json.loads(path.read_text())
        except (OSError, ValueError):
            return None
        if isinstance(data, dict) and "table" in data and "checkedAt" in data:
            return data
        # A copy kept before 2026-12-01: the table alone, checked when it was written.
        return {"table": data, "url": None, "lastModified": None, "checkedAt": path.stat().st_mtime}

    def _cached(
        self,
        key: str,
        today: date,
        fetch: Callable[[str | None, str | None], Fetched],
        complete: Callable[[dict], bool],
        carry: Callable[[dict], dict] = lambda table: table,
        settled: Callable[[str | None], bool] = lambda modified: True,
        merge: Callable[[dict, dict], dict] = lambda kept, read: read,
    ) -> dict:
        """The table of [key] for [today]. [fetch](url, lastModified) downloads it (conditionally
        when the url is the one kept); [complete] says whether it holds the day the features read;
        [carry] is what an older day's table is worth today when its file has not changed;
        [settled] says from its Last-Modified whether the file is today's publication: until it is,
        a complete copy is still asked again, as that publication also fills in late gauges;
        [merge] gives the table to keep from the kept one and the one just read."""
        if (key, today) in self._memory:
            return self._memory[(key, today)]
        path = self.directory / f"{key}_{today.isoformat()}.json"
        entry = self._load(path) if path.exists() else None
        if entry is None:
            # A new day: start from the last copy, the file may not have changed since.
            older = next((e for e in map(self._load, reversed([p for p in self._files(key) if p != path])) if e), None)
            entry = {
                "table": carry(older["table"]) if older else {},
                "url": older["url"] if older else None,
                "lastModified": older["lastModified"] if older else None,
                "checkedAt": None,
            }
        now = self.clock()
        checked = entry["checkedAt"]
        if checked is None or (
            now - checked >= RECHECK_S and not (complete(entry["table"]) and settled(entry["lastModified"]))
        ):
            try:
                fetched = fetch(entry["url"], entry["lastModified"])
            except Exception as error:  # noqa: BLE001 - a missing file leaves its stations out
                self.errors.append(f"{key}: {error!r}"[:200])
                fetched = None
            if fetched is NOT_MODIFIED:
                self.not_modified += 1
            elif fetched is not None:
                table, entry["url"], entry["lastModified"] = fetched
                entry["table"] = merge(entry["table"], table)
            entry["checkedAt"] = now
            self._save(key, path, entry)
        if not complete(entry["table"]):
            self.incomplete.append(key)
        self._memory[(key, today)] = entry["table"]
        return entry["table"]

    def _save(self, key: str, path: Path, entry: dict) -> None:
        atomic_write_bytes(path, json.dumps(entry).encode("utf-8"))
        for old in self._files(key):
            if old != path:
                old.unlink()

    def _download(self, urls: list[str], known_url: str | None, since: str | None):
        """(url, response) of the first file found, NOT_MODIFIED, or None."""
        for url in urls:
            response = self.open_url(url, if_modified_since=since if url == known_url else None)
            if response is NOT_MODIFIED:
                return NOT_MODIFIED
            if response is not None:
                self.downloads += 1
                return url, response
        return None

    def _gz_table(
        self, url_template: str, dept: str, today: date, parse: Callable[[Iterable[str]], dict]
    ) -> Callable[[str | None, str | None], Fetched]:
        # The files are renamed in January, some days after the new year: until then, the old name.
        spans = ((today.year - 1, today.year), (today.year, today.year + 1), (today.year - 2, today.year - 1))
        urls = [url_template.format(dept=dept, first=first, last=last) for first, last in spans]

        def fetch(known_url: str | None, since: str | None) -> Fetched:
            found = self._download(urls, known_url, since)
            if found is None or found is NOT_MODIFIED:
                return found
            url, response = found
            with response, io.TextIOWrapper(gzip.GzipFile(fileobj=response), encoding="utf-8", errors="replace") as lines:
                return parse(lines), url, last_modified(response)

        return fetch

    def daily(self, dept: str, today: date) -> dict[str, dict[int, float]]:
        def parse(lines: Iterable[str]) -> dict:
            table = parse_meteo_france_daily(lines, today - timedelta(days=KEEP_DAYS))
            return {code: {str(d): v for d, v in days.items()} for code, days in table.items()}

        last_day = epoch_day(today) - DAILY_LAST_DAY_LAG

        def complete(table: dict) -> bool:
            return any(int(day) >= last_day for days in table.values() for day in days)

        key = ("FRint_" + dept, today)
        if key not in self._memory:
            table = self._cached(
                f"FR_{dept}", today, self._gz_table(METEO_FRANCE_DAILY, dept, today, parse), complete,
                settled=lambda modified: published_since(modified, today),
            )
            self._memory[key] = {code: {int(d): v for d, v in days.items()} for code, days in table.items()}
        return self._memory[key]

    def hourly(self, dept: str, today: date) -> dict[str, float]:
        # Yesterday's sums: an older day's table says nothing about today, even from the same file.
        return self._cached(
            f"FRH_{dept}", today, self._gz_table(METEO_FRANCE_HOURLY, dept, today, lambda lines: parse_meteo_france_hourly(lines, today)),
            complete=bool, carry=lambda table: {},
        )

    def swiss(self, code: str, today: date) -> dict[int, float]:
        network = "ogd-smn" if code.startswith("CHS_") else "ogd-smn-precip"
        url = METEO_SWISS.format(network=network, abbr=code.split("_", 1)[1].lower())

        def fetch(known_url: str | None, since: str | None) -> Fetched:
            found = self._download([url], known_url, since)
            if found is None or found is NOT_MODIFIED:
                return found
            _, response = found
            with response:
                table = {str(d): v for d, v in parse_meteo_swiss(response.read().decode("iso-8859-1")).items()}
            return table, url, last_modified(response)

        yesterday = str(epoch_day(today) - 1)
        first_kept = epoch_day(today) - KEEP_DAYS

        def merge(kept: dict, read: dict) -> dict:
            # The file starts again every 1 January: the last weeks of the year before come from the copy.
            return {day: mm for day, mm in {**kept, **read}.items() if int(day) >= first_kept}

        table = self._cached(code, today, fetch, lambda table: yesterday in table, merge=merge)
        return {int(d): v for d, v in table.items()}

    def rain_for(
        self, codes: list[str], today: date, local_day: Callable[[list[str]], dict[str, dict[int, float]]] | None = None,
    ) -> tuple[dict[str, dict[int, float]], dict[str, float]]:
        """(daily rain by station and day, yesterday's rain at the automatic gauges) of [codes];
        [local_day] gives the ones of the other networks (``SaihRain.daily``, ``RainStore.daily``),
        left out without it."""
        yesterday = epoch_day(today) - 1
        daily: dict[str, dict[int, float]] = {}
        automatic: dict[str, float] = {}
        french = [c for c in codes if is_meteo_france(c)]
        for dept in sorted({department_of(c) for c in french}):
            table = self.daily(dept, today)
            hourly = self.hourly(dept, today)
            for code in french:
                if department_of(code) != dept:
                    continue
                if code in table:
                    daily[code] = table[code]
                if code in hourly:
                    automatic[code] = hourly[code]
        for code in (c for c in codes if is_swiss(c)):
            values = self.swiss(code, today)
            if values:
                daily[code] = values
                if yesterday in values:
                    automatic[code] = values[yesterday]
        others = [c for c in codes if not is_swiss(c) and not is_meteo_france(c)]
        if local_day is not None and others:
            for code, values in local_day(others).items():
                daily[code] = values
                if yesterday in values:
                    automatic[code] = values[yesterday]
        return daily, automatic
