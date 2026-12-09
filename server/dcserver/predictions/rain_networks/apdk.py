"""Rain of the meteorological stations of the Water Directorate of Crete (data.apdkritis.gov.gr,
CC BY 4.0, no key), calendar days of the stamps in Greek time (``fetch_apd_crete.py``).

Each station is one CSV of half hours since 2015 (about 12 MB), rewritten during the day. Each run
makes two range requests a station: its first line, which says where the rain column is (it differs
between stations), and its last lines, back to the first wanted day. A day is kept with [MIN_SLOTS]
of its 48 half hours at least.

The asset's gauges carry the URL of their ``file``.
"""
from __future__ import annotations

import csv
from collections import defaultdict
from datetime import date, datetime
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import epoch_day
from . import Day, Read

PREFIX = "APDK_"
ZONE = ZoneInfo("Europe/Athens")
MIN_SLOTS = 44
MAX_SLOT_MM = 100.0
HEAD_BYTES = 2000
# A line is about 80 bytes.
BYTES_A_DAY = 48 * 100
# Stations failing in a row before the portal is given up for this run.
MAX_FAILURES = 3
# The portal answers an empty file for a while when it rewrites one (seen on a daily run of the
# Sources page): its first line is asked again, then the station waits for the next run.
HEAD_TRIES = 3
HEAD_WAIT_S = 5.0


def read(ctx: Read) -> Iterator[Day]:
    # Two days more: the day the tail starts in is dropped, its first half hours are cut off.
    tail = (ctx.today - ctx.first_day + 2) * BYTES_A_DAY
    failures = 0
    for code, station in sorted(ctx.stations.items()):
        url = station.get("file")
        if not url:
            continue
        try:
            head = _head(ctx, url)
            if not head:
                # Not an error: the days are read at the next run (the runs repeat during the day), and a
                # station left without rain for good turns late on the Sources page.
                continue
            column = _rain_column(head)
            days = _days(ctx.net.get_text(url, headers={"Range": f"bytes=-{tail}"}), column)
            failures = 0
        except Exception as error:  # noqa: BLE001 - one station never stops the others
            ctx.errors.append(f"{code}: {error!r}"[:200])
            failures += 1
            if failures >= MAX_FAILURES:
                return
            continue
        for day, mm in days.items():
            if ctx.first_day <= day < ctx.today:
                yield Day(code, day, mm)


def _head(ctx: Read, url: str) -> str:
    """The first bytes of the file; empty when the portal still rewrites it after [HEAD_TRIES] tries."""
    for attempt in range(HEAD_TRIES):
        head = ctx.net.get_text(url, encoding="utf-8-sig", headers={"Range": f"bytes=0-{HEAD_BYTES - 1}"})
        if head.strip():
            return head
        if attempt < HEAD_TRIES - 1:
            ctx.net.sleep(HEAD_WAIT_S)
    return ""


def _rain_column(head: str) -> int:
    header = next(csv.reader(head.splitlines()[:1]), [])
    columns = [i for i, name in enumerate(header) if ("Precip" in name or "Rain" in name) and "Duration" not in name]
    if len(columns) != 1:
        raise RuntimeError(f"rain column not found in {header}")
    return columns[0]


def _days(text: str, column: int) -> dict[int, float]:
    """Epoch day -> mm of the complete days of the end of a file."""
    lines = text.splitlines()[1:]  # the first line is cut (or is the header)
    if lines and not text.endswith(("\n", "\r")):
        lines.pop()  # caught while being written
    slots: dict[date, dict[str, float]] = defaultdict(dict)
    first: date | None = None
    for row in csv.reader(lines):
        day = _day(row[0]) if row else None
        if day is None:
            continue
        first = day if first is None else min(first, day)
        if len(row) <= column:
            continue
        try:
            mm = float(row[column])
        except ValueError:  # "*": no value
            continue
        if 0.0 <= mm <= MAX_SLOT_MM:
            slots[day][row[1]] = mm
    return {epoch_day(day): sum(found.values()) for day, found in slots.items() if day != first and len(found) >= MIN_SLOTS}


def _day(text: str) -> date | None:
    for pattern in ("%d-%m-%Y", "%d/%m/%Y"):
        try:
            return datetime.strptime(text, pattern).date()
        except ValueError:
            pass
    return None
