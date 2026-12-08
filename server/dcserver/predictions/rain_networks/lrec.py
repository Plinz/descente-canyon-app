"""Rain of the LREC stations of Madeira (www.lrec.pt, no key, reuse cleared by e-mail, credit
"LREC"), local calendar days (``fetch_lrec.py``).

The only source is the export of the page's "meteorological data": a spreadsheet of one station and
one calendar year at most, so one request a gauge and a run (two while the wanted days span two
years), of a few tens of kB. A station without data answers with a web page.

The rules of the training: a value is stamped with the end of its step (10 minutes); a day is kept
with [MIN_HOURS] hours of values, and dropped when one value exceeds [MAX_STEP_MM]; a gauge that
reads nothing while its neighbours collect rain is silent, its days of that month are left out.

Known limit: the site cuts a past year asked up to 31 December at the current time of day, so that
day is often missing.

The station's number is its code without the prefix.
"""
from __future__ import annotations

import html
import io
import math
import re
import zipfile
from collections import defaultdict
from datetime import date, datetime, timedelta
from statistics import median
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day
from . import Day, Read

PREFIX = "LREC_"
ZONE = ZoneInfo("Atlantic/Madeira")
EXPORT = "https://www.lrec.pt/index.php/mapas/obterDadosExportacao"
MIN_HOURS = 22
MAX_STEP_MM = 100.0
MAX_DAY_MM = 400.0
NEIGHBOURS = 6
SILENT_SHARE = 0.03
SILENT_FROM_MM = 40.0
# Stations failing in a row before the site is given up for this run.
MAX_FAILURES = 3


def read(ctx: Read) -> Iterator[Day]:
    if ctx.first_day >= ctx.today:
        return
    series: dict[str, dict[date, float]] = {}
    failures = 0
    for code in sorted(ctx.stations):
        try:
            values = _station(ctx, code.removeprefix(PREFIX))
            failures = 0
        except Exception as error:  # noqa: BLE001 - one station never stops the others
            ctx.errors.append(f"{code}: {error!r}"[:200])
            failures += 1
            if failures >= MAX_FAILURES:
                break
            continue
        if values:
            series[code] = values
    silent = _silent_months(series, ctx.stations)
    for code, values in series.items():
        for day, mm in values.items():
            if (code, day.year, day.month) not in silent:
                yield Day(code, epoch_day(day), mm)


def _station(ctx: Read, station: str) -> dict[date, float]:
    first, today = day_of(ctx.first_day), day_of(ctx.today)
    values: dict[date, float] = {}
    for year in range(first.year, today.year + 1):
        start, end = max(first, date(year, 1, 1)), min(today, date(year, 12, 31))
        content = ctx.net.get_bytes(EXPORT, form={"estacao_id": station, "sensor": "sp",
                                                  "data_inicial": f"{start:%d-%m-%Y}", "data_final": f"{end:%d-%m-%Y}"})
        if content.startswith(b"PK"):
            values.update((day, mm) for day, mm in _daily(_sheet_rows(content)).items() if first <= day < today)
    return values


def _sheet_rows(content: bytes) -> list[list[str]]:
    """The cells of the first sheet of a spreadsheet, as texts."""
    with zipfile.ZipFile(io.BytesIO(content)) as book:
        strings = []
        if "xl/sharedStrings.xml" in book.namelist():
            for item in re.findall(r"(?s)<si>(.*?)</si>", book.read("xl/sharedStrings.xml").decode()):
                strings.append(html.unescape("".join(re.findall(r"(?s)<t[^>]*>(.*?)</t>", item))))
        sheet = book.read("xl/worksheets/sheet1.xml").decode()
    rows = []
    for row in re.findall(r"(?s)<row[^>]*>(.*?)</row>", sheet):
        cells = []
        for attributes, body in re.findall(r"(?s)<c ([^>]*?)(?:/>|>(.*?)</c>)", row):
            value = re.search(r"<v>(.*?)</v>", body or "")
            if value is None:
                text = re.search(r"(?s)<t[^>]*>(.*?)</t>", body or "")
                cells.append(html.unescape(text.group(1)) if text else "")
            else:
                cells.append(strings[int(value.group(1))] if 't="s"' in attributes else value.group(1))
        rows.append(cells)
    return rows


def _daily(rows: list[list[str]]) -> dict[date, float]:
    """The complete, plausible days of an export (date, time, mm)."""
    sums: dict[date, float] = defaultdict(float)
    hours: dict[date, set[int]] = defaultdict(set)
    spikes: set[date] = set()
    for cells in rows:
        if len(cells) < 3:
            continue
        try:
            end = datetime.fromisoformat(f"{cells[0]} {cells[1]}")
            value = float(cells[2].replace(",", "."))
        except ValueError:
            continue
        # Stamps run a few seconds around the step: 00:00:33 still closes the previous day.
        moment = end - timedelta(minutes=5)
        day = moment.date()
        if not 0.0 <= value <= MAX_STEP_MM:
            spikes.add(day)
            continue
        sums[day] += value
        hours[day].add(moment.hour)
    return {day: total for day, total in sums.items()
            if len(hours[day]) >= MIN_HOURS and day not in spikes and total <= MAX_DAY_MM}


def _silent_months(series: dict[str, dict[date, float]], stations: dict[str, dict]) -> set[tuple[str, int, int]]:
    """(gauge, year, month) where a gauge reads nothing while its neighbours collect rain, on the
    days read here."""
    position = {code: (stations[code]["latitude"], stations[code]["longitude"] * 0.84) for code in series}  # cos(32.75°)
    found = set()
    for code, values in series.items():
        near = sorted((other for other in series if other != code),
                      key=lambda other: math.dist(position[code], position[other]))[:NEIGHBOURS]
        months: dict[tuple[int, int], list[float]] = defaultdict(lambda: [0.0, 0.0])
        for day, value in values.items():
            around = [series[other][day] for other in near if day in series[other]]
            if around:
                months[(day.year, day.month)][0] += value
                months[(day.year, day.month)][1] += median(around)
        found.update((code, year, month) for (year, month), (own, around) in months.items()
                     if around >= SILENT_FROM_MM and own < SILENT_SHARE * around)
    return found
