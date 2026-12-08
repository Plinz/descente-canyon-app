"""Rain of the GeoSphere Austria rain gauges (open API, no key, CC BY 4.0), days from 06:00 UTC to
06:00 UTC the next morning, dated by their first morning (``fetch_geosphere.py``).

Each run makes one or two requests:

* ``klima-v2-1d`` (``rr``, -1 = no rain), every gauge and every wanted day at once: the values of the
  training;
* only when a gauge has no daily value for yesterday yet (the morning run): ``klima-v2-10min`` of
  these gauges over yesterday's window, summed into a provisional day with [MIN_SLOTS] of its 144
  ten-minute values at least. A value is stamped with the end of its ten minutes.

The gauge's number is its code without the prefix.
"""
from __future__ import annotations

from datetime import date, timedelta
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day, midnight
from . import Day, Read

PREFIX = "GSA_"
ZONE = ZoneInfo("UTC")
DAY_OFFSET_HOURS = 6
API = "https://dataset.api.hub.geosphere.at/v1/station/historical"
DAILY = f"{API}/klima-v2-1d"
LIVE = f"{API}/klima-v2-10min"
MIN_SLOTS = 132
SLOT = timedelta(minutes=10)


def read(ctx: Read) -> Iterator[Day]:
    yesterday = ctx.today - 1
    if ctx.first_day > yesterday:
        return
    code_of = {code.removeprefix(PREFIX): code for code in ctx.stations}
    with_yesterday: set[str] = set()
    try:
        answer = _rain(ctx, DAILY, code_of, day_of(ctx.first_day).isoformat(), day_of(yesterday).isoformat())
    except Exception as error:  # noqa: BLE001 - yesterday can still be read from the 10 minutes
        ctx.errors.append(f"daily: {error!r}"[:200])
        answer = []
    for station, stamp, mm in answer:
        day = epoch_day(date.fromisoformat(stamp[:10]))
        if day == yesterday:
            with_yesterday.add(station)
        yield Day(code_of[station], day, mm)
    missing = {station: code for station, code in code_of.items() if station not in with_yesterday}
    if not missing:
        return
    start = midnight(yesterday) + timedelta(hours=DAY_OFFSET_HOURS)
    end = start + timedelta(days=1)
    slots: dict[str, list[float]] = {}
    for station, stamp, mm in _rain(ctx, LIVE, missing, f"{start + SLOT:%Y-%m-%dT%H:%M}", f"{end:%Y-%m-%dT%H:%M}"):
        slots.setdefault(station, []).append(mm)
    for station, values in slots.items():
        if len(values) >= MIN_SLOTS:
            yield Day(missing[station], yesterday, sum(values), final=False)


def _rain(ctx: Read, url: str, code_of: dict[str, str], start: str, end: str) -> list[tuple[str, str, float]]:
    """(station, time stamp, mm) of every ``rr`` value of the asked gauges."""
    answer = ctx.net.get_json(url, {"parameters": "rr", "station_ids": ",".join(sorted(code_of, key=int)),
                                    "start": start, "end": end})
    found = []
    for feature in answer["features"]:
        station = str(feature["properties"]["station"])
        if station not in code_of:
            continue
        for stamp, value in zip(answer["timestamps"], feature["properties"]["parameters"]["rr"]["data"]):
            if value is not None and (value == -1 or value >= 0):
                found.append((station, stamp, max(float(value), 0.0)))
    return found
