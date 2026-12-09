"""Rain of the OpenHi.net stations (Enhydris, the Greek open hydrological network; CC BY-SA 4.0, no
key), through its REST API: a value every ``minutes`` (10 or 15, per gauge), stamped UTC when
asked (``timezone=UTC``), the rain of the period ending at the stamp.

These gauges only serve canyons the model learned without one (``serving_gauges.py``). Each gauge
of the asset carries the ids of its station, rain group and series: code ``OH_<station>``. The
last [OPEN_DAYS] days are asked on the first run, the last [RECHECK_DAYS] afterwards. Only hours
whose values are all there are kept, as [Sample]s of an hour: the store adds them up into provisional
days (22 hours of 24 at least).
"""
from __future__ import annotations

from datetime import datetime, timedelta, timezone
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of
from . import Read, Sample

PREFIX = "OH_"
ZONE = ZoneInfo("Europe/Athens")
API = "https://system.openhi.net/api/stations"
OPEN_DAYS = 8
RECHECK_DAYS = 3


def read(ctx: Read) -> Iterator[Sample]:
    last = max((day for day, codes in ctx.kept.items() if codes), default=None)
    days = RECHECK_DAYS if last is not None and last >= ctx.today - 2 else OPEN_DAYS
    first = max(ctx.first_day, ctx.today - days)
    # Asked from the evening before: the start is read in the station's own time zone.
    start = (day_of(first) - timedelta(days=1)).isoformat() + "T00:00"
    for code, station in sorted(ctx.stations.items()):
        url = f"{API}/{station['station']}/timeseriesgroups/{station['group']}/timeseries/{station['series']}/data/"
        try:
            text = ctx.net.get_text(url, {"start_date": start, "timezone": "UTC"})
        except Exception as error:  # noqa: BLE001 - the other stations are still read
            ctx.errors.append(f"{code}: {error!r}"[:200])
            continue
        yield from _samples(code, text, int(station["minutes"]))


def _samples(code: str, text: str, minutes: int) -> Iterator[Sample]:
    hours: dict[int, list[float]] = {}
    for line in text.splitlines():
        cells = line.split(",")
        if len(cells) < 2 or not cells[1].strip():
            continue
        try:
            at = datetime.strptime(cells[0].strip(), "%Y-%m-%d %H:%M").replace(tzinfo=timezone.utc)
            mm = float(cells[1])
        except ValueError:
            continue
        # A flagged value is not trusted.
        if mm >= 0 and not (cells[2].strip() if len(cells) > 2 else ""):
            # The period ending at the stamp belongs to the hour ending at or after it.
            hours.setdefault(-(-int(at.timestamp()) // 3600) * 3600, []).append(mm)
    for end, found in sorted(hours.items()):
        if len(found) == 60 // minutes:
            yield Sample(code, end, sum(found))
