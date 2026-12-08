"""Rain of the rain gauges of South Tyrol (Province of Bolzano, CC0, no key), local days (Rome time).

One call a gauge, ``meteo/v1/timeseries`` (sensor ``N``): every measure (5 or 10 minutes) of the days
wanted, asked compressed (about 15 times smaller). The days are added up as the training's fetch
script does: the slot stamped 00:00 closes the day before, the hour that autumn repeats is two hours
of rain, and a day is kept with [MIN_COVERAGE] of its slots.
"""
from __future__ import annotations

import gzip
import json
from collections import Counter, defaultdict
from datetime import datetime, timedelta
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day
from . import Day, Read

PREFIX = "BZ_"
ZONE = ZoneInfo("Europe/Rome")
URL = "https://geoservices.buergernetz.bz.it/services/meteo/v1/timeseries"
MIN_COVERAGE = 0.9
MAX_DAY_MM = 700.0
# The site is down: no use waiting for every gauge.
MAX_FAILURES_IN_A_ROW = 3


def read(ctx: Read) -> Iterator[Day]:
    if ctx.first_day >= ctx.today:
        return
    # date_to goes past today: the slot closing yesterday is stamped today 00:00.
    window = {"date_from": f"{day_of(ctx.first_day):%Y%m%d}", "date_to": f"{day_of(ctx.today + 1):%Y%m%d}"}
    failures = 0
    for code in sorted(ctx.stations):
        station = code[len(PREFIX):]
        try:
            content = ctx.net.get_bytes(URL, {"station_code": station, "sensor_code": "N", **window},
                                        headers={"Accept-Encoding": "gzip"})
            if content[:2] == b"\x1f\x8b":
                content = gzip.decompress(content)
            days = _added_up(json.loads(content))
        except Exception as error:  # noqa: BLE001 - the other gauges are still read
            ctx.errors.append(f"{station}: {error!r}"[:200])
            failures += 1
            if failures >= MAX_FAILURES_IN_A_ROW:
                return
            continue
        failures = 0
        for day, mm in days.items():
            if ctx.first_day <= day < ctx.today:
                yield Day(code, day, mm)


def _added_up(rows: list[dict]) -> dict[int, float]:
    """Epoch day -> mm of the days that have enough of their slots."""
    # day -> {(minute of the day closing the slot (1..1440), CET or CEST): mm}
    slots: dict[int, dict[tuple[int, str], float]] = defaultdict(dict)
    for row in rows:
        if row["VALUE"] is None or row["VALUE"] < 0:
            continue
        # "2026-12-08T08:50:00CET"
        end = datetime.fromisoformat(row["DATE"][:19])
        day = epoch_day((end - timedelta(seconds=1)).date())
        slots[day][(end.hour * 60 + end.minute or 1440, row["DATE"][19:])] = float(row["VALUE"])
    values = {}
    for day, measures in slots.items():
        minutes = sorted({minute for minute, _ in measures})
        steps = Counter(b - a for a, b in zip(minutes, minutes[1:]))
        total = round(sum(measures.values()), 1)
        if steps and len(minutes) >= MIN_COVERAGE * 1440 / steps.most_common(1)[0][0] and total <= MAX_DAY_MM:
            values[day] = total
    return values
