"""Rain of the Red Hidrosur (Mediterranean basins of Andalusia; credit "Red Hidrosur, Junta de
Andalucía"), local days.

One request a run: the daily table of every rain sensor (``datos/a/la/carta``). The site writes
zeros when a gauge is broken: as in the training (``fetch_hidrosur.py``), a month a gauge reads
nothing while its neighbours collect rain is left out ([silent_months]), and so are the zeros of a
gauge that had already stopped when the asset was written.
"""
from __future__ import annotations

import html
import math
import re
from collections import defaultdict
from datetime import date, datetime
from statistics import median
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day
from . import Day, Read

PREFIX = "HSUR_"
ZONE = ZoneInfo("Europe/Madrid")
FORM = "https://www.redhidrosurmedioambiente.es/saih/datos/a/la/carta"
SENSOR_NAME = re.compile(r"PLUVI|PRECIPITACI[OÓ]N$")
MAX_DAY_MM = 400.0
# A series this much behind the others in the asset had stopped.
STOPPED_DAYS = 30
# The rule of ``fetch_lrec.silent_months``.
NEIGHBOURS = 6
SILENT_SHARE = 0.03
SILENT_FROM_MM = 40.0


def read(ctx: Read) -> Iterator[Day]:
    if ctx.first_day >= ctx.today:
        return
    series: dict[str, dict[int, float]] = defaultdict(dict)
    # Station, name, sensor, day, sensor name, mm.
    for row in daily_rows(ctx.net, "P", ctx.first_day, ctx.today):
        code, mm = PREFIX + row[0], number(row[5])
        if code in ctx.stations and mm is not None and 0.0 <= mm <= MAX_DAY_MM and SENSOR_NAME.match(row[4]):
            day = row_day(row)
            if ctx.first_day <= day < ctx.today:
                series[code][day] = mm
    if not series:
        ctx.errors.append("no rain in the daily table")
    silent = silent_months(series, ctx.stations)
    latest = max(station["seriesEnd"] for station in ctx.stations.values())
    for code, values in series.items():
        behind = (date.fromisoformat(latest) - date.fromisoformat(ctx.stations[code]["seriesEnd"])).days
        if behind > STOPPED_DAYS and not any(values.values()):
            continue
        for day, mm in sorted(values.items()):
            if (code, month_of(day)) not in silent:
                yield Day(code, day, mm)


def daily_rows(net, kind: str, first_day: int, today: int) -> list[list[str]]:
    """The data rows of the daily table of every station of sensor family [kind] (``P`` rain, ``R``
    river), from [first_day] to the day before [today]. The table also holds the day before
    [first_day], cut short: to be left out."""
    form = {"datepickerini": f"{day_of(first_day):%d/%m/%Y} 00:00", "datepickerfin": f"{day_of(today):%d/%m/%Y} 00:00",
            "agrupacion": "1", "provincia": "", "subsistema": "", "tipoestacion": "", "estacion": "", "tipo": kind, "sensor": ""}
    page = net.get_text(FORM, form=form)
    rows = ([re.sub(r"<[^>]+>|\s+", " ", html.unescape(cell)).strip()
             for cell in re.findall(r"(?s)<t[dh][^>]*>(.*?)</t[dh]>", row)]
            for row in re.findall(r"(?s)<tr[^>]*>(.*?)</tr>", page))
    return [row for row in rows if len(row) >= 6 and row[0].isdigit()]


def row_day(row: list[str]) -> int:
    return epoch_day(datetime.strptime(row[3], "%d/%m/%y").date())


def number(text: str) -> float | None:
    """"1.720,80" = 1720.8; None for "n/d"."""
    return float(text.replace(".", "").replace(",", ".")) if re.fullmatch(r"-?[\d.]+(,\d+)?", text) else None


def silent_months(series: dict[str, dict[int, float]], stations: dict[str, dict]) -> set[tuple[str, str]]:
    """(code, "yyyy-mm") of the months a gauge reads nothing while its neighbours collect rain."""
    position = {code: (stations[code]["latitude"], stations[code]["longitude"] * 0.84) for code in series}
    found = set()
    for code, values in series.items():
        near = sorted((other for other in series if other != code),
                      key=lambda other: math.dist(position[code], position[other]))[:NEIGHBOURS]
        months: dict[str, list[float]] = defaultdict(lambda: [0.0, 0.0])
        for day, mm in values.items():
            around = [series[other][day] for other in near if day in series[other]]
            if around:
                months[month_of(day)][0] += mm
                months[month_of(day)][1] += median(around)
        found.update((code, month) for month, (own, around) in months.items()
                     if around >= SILENT_FROM_MM and own < SILENT_SHARE * around)
    return found


def month_of(day: int) -> str:
    return day_of(day).isoformat()[:7]
