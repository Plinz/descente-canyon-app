"""Rain of the ARPA Veneto rain gauges (``api.arpa.veneto.it/REST/v1``, CC BY 3.0, no key), days in
solar time (UTC+1 all year).

Per gauge (the asset's ``station`` is its ``codseqst``):

* ``meteo_60gg_tabella``: the daily totals (``PREC``) of the last 60 days, the ones of the training;
  yesterday only joins it in the afternoon;
* until then, ``meteo_meteogrammi_tabella``: the 5-minute rain of the last 2 days and today, added up
  here (provisional): the slot stamped 00:00 closes the day before.

Both answers are asked compressed (about 15 times smaller).
"""
from __future__ import annotations

import gzip
import json
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta, timezone
from typing import Iterator

from ..days import epoch_day
from . import Day, Read

PREFIX = "ARPAV_"
ZONE = timezone(timedelta(hours=1))
API = "https://api.arpa.veneto.it/REST/v1"
DAILY_URL = f"{API}/meteo_60gg_tabella"
SLOTS_URL = f"{API}/meteo_meteogrammi_tabella"
MIN_COVERAGE = 0.9
MAX_DAY_MM = 700.0
# The site is down: no use waiting for every gauge.
MAX_FAILURES_IN_A_ROW = 3


def read(ctx: Read) -> Iterator[Day]:
    if ctx.first_day >= ctx.today:
        return
    failures = 0
    for code, station in sorted(ctx.stations.items()):
        ident = station.get("station")
        if not ident:
            continue
        try:
            daily = {epoch_day(date.fromisoformat(stamp[:10])): round(mm, 1)
                     for stamp, mm in _rain(ctx, DAILY_URL, ident)}
            for day, mm in daily.items():
                if ctx.first_day <= day < ctx.today:
                    yield Day(code, day, mm)
            if ctx.today - 1 not in daily:
                for day, mm in _added_up(_rain(ctx, SLOTS_URL, ident)).items():
                    if ctx.first_day <= day < ctx.today and day not in daily:
                        yield Day(code, day, mm, final=False)
        except Exception as error:  # noqa: BLE001 - the other gauges are still read
            ctx.errors.append(f"{ident}: {error!r}"[:200])
            failures += 1
            if failures >= MAX_FAILURES_IN_A_ROW:
                return
            continue
        failures = 0


def _rain(ctx: Read, url: str, station: int) -> list[tuple[str, float]]:
    """(stamp, mm) of the rain rows of a gauge's table."""
    content = ctx.net.get_bytes(url, {"codseqst": station}, headers={"Accept-Encoding": "gzip"})
    if content[:2] == b"\x1f\x8b":
        content = gzip.decompress(content)
    rows = []
    for row in json.loads(content)["data"]:
        if row.get("tipo") != "PREC":
            continue
        try:
            mm = float(row["valore"])
        except (TypeError, ValueError):
            continue
        if 0.0 <= mm <= MAX_DAY_MM:
            rows.append((row["dataora"], mm))
    return rows


def _added_up(rows: list[tuple[str, float]]) -> dict[int, float]:
    """Epoch day -> mm of the days that have enough of their slots."""
    # day -> {minute of the day closing the slot (1..1440): mm}
    slots: dict[int, dict[int, float]] = defaultdict(dict)
    for stamp, mm in rows:
        end = datetime.fromisoformat(stamp)
        slots[epoch_day((end - timedelta(seconds=1)).date())][end.hour * 60 + end.minute or 1440] = mm
    values = {}
    for day, measures in slots.items():
        minutes = sorted(measures)
        steps = Counter(b - a for a, b in zip(minutes, minutes[1:]))
        total = round(sum(measures.values()), 1)
        if steps and len(minutes) >= MIN_COVERAGE * 1440 / steps.most_common(1)[0][0] and total <= MAX_DAY_MM:
            values[day] = total
    return values
