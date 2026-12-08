"""Rain of the ARSO automatic stations (Slovenia, public, no key, source to be cited), days from
06:00 UTC to 06:00 UTC the next morning, dated by their first morning (``fetch_arso.py``).

Each run makes two requests a gauge (neither source takes several stations):

* the archive of the training (half hours stamped with their end in CET, parameter 26), about a day
  behind: every wanted day at once, a day with [MIN_HALF_HOURS] of its 48 half hours at least;
* the real-time file of the last 48 hours (10-minute values), for yesterday: the store adds them up.
  About 2 MB, 40 kB compressed.

The asset's gauges carry their real-time ``station``; the archive number is the code without the
prefix.
"""
from __future__ import annotations

import gzip
import re
import xml.etree.ElementTree as ElementTree
from datetime import datetime, timedelta, timezone
from typing import Iterator

from ..days import day_of, epoch_day
from . import Day, Read, Sample

PREFIX = "ARSO_"
ZONE = timezone.utc
DAY_OFFSET_HOURS = 6
SAMPLES_PER_DAY = 144
ARCHIVE = "https://meteo.arso.gov.si/webmet/archive/data.xml"
RECENT = "https://meteo.arso.gov.si/uploads/probase/www/observ/surface/text/sl/recent/observationAms_{station}history.xml"
RAIN_PARAMETER = 26
# The archive counts minutes from this instant.
ARCHIVE_EPOCH = datetime(1800, 1, 1)
# From a CET stamp to the day: one hour back to UTC, six more to the 06 UTC start of the day.
DAY_SHIFT = timedelta(hours=7)
MIN_HALF_HOURS = 44
SLOT = timedelta(minutes=10)
# Stations failing in a row before a source is given up for this run.
MAX_FAILURES = 3


def read(ctx: Read) -> Iterator[Day | Sample]:
    # The archive first: its days are final, the real-time sums never write over them.
    if ctx.first_day <= ctx.today - 2:
        yield from _each(ctx, "archive", _archive)
    yield from _each(ctx, "real time", _recent)


def _each(ctx: Read, source: str, one) -> Iterator[Day | Sample]:
    failures = 0
    for code, station in sorted(ctx.stations.items()):
        try:
            found = list(one(ctx, code, station))
            failures = 0
        except Exception as error:  # noqa: BLE001 - one station never stops the others
            ctx.errors.append(f"{source} {code}: {error!r}"[:200])
            failures += 1
            if failures >= MAX_FAILURES:
                return
            continue
        yield from found


def _archive(ctx: Read, code: str, station: dict) -> Iterator[Day]:
    page = ctx.net.get_text(ARCHIVE, {"lang": "en", "vars": RAIN_PARAMETER, "group": "halfhourlyData0",
                                      "type": "halfhourly", "id": code.removeprefix(PREFIX),
                                      "d1": day_of(ctx.first_day).isoformat(), "d2": day_of(ctx.today).isoformat()})
    if "AcademaPUJS.set" not in page:
        raise RuntimeError(f"unexpected answer: {page[:80]}")
    days: dict[int, list[float]] = {}
    for stamp, mm in re.findall(r'_(\d+):\{p0:"([\d.]+)"\}', page):
        # The stamp ends the half hour: the one ending at 07:00 CET still belongs to the day before.
        start = ARCHIVE_EPOCH + timedelta(minutes=int(stamp)) - DAY_SHIFT - timedelta(minutes=1)
        days.setdefault(epoch_day(start.date()), []).append(float(mm))
    for day, values in sorted(days.items()):
        if ctx.first_day <= day < ctx.today and len(values) >= MIN_HALF_HOURS:
            yield Day(code, day, sum(values))


def _recent(ctx: Read, code: str, station: dict) -> Iterator[Sample]:
    if not station.get("station"):
        return
    content = ctx.net.get_bytes(RECENT.format(station=station["station"]), headers={"Accept-Encoding": "gzip"})
    if content.startswith(b"\x1f\x8b"):
        content = gzip.decompress(content)
    for entry in ElementTree.fromstring(content).findall("metData"):
        value = (entry.findtext("rr_val") or "").strip()
        start, end = _moment(entry.findtext("validStart")), _moment(entry.findtext("validEnd"))
        if value and start is not None and end is not None and end - start == SLOT:
            yield Sample(code, int(end.timestamp()), float(value))


def _moment(text: str | None) -> datetime | None:
    """"08.12.2026 7:50 UTC"."""
    try:
        return datetime.strptime((text or "").strip(), "%d.%m.%Y %H:%M UTC").replace(tzinfo=timezone.utc)
    except ValueError:
        return None
