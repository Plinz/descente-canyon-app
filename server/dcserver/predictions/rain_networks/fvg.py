"""Rain of the ARPA FVG - OSMER rain gauges (Friuli-Venezia Giulia, CC BY-SA 3.0 IT, no key), UTC days.

One XML a gauge, ``dev.meteo.fvg.it/xml/stazioni/<id>_week.xml``: the daily rain (``rr``) of the last
7 days, the feed the training's fetch script also reads. A day is only taken from a file written
after it. The asset's gauges carry the ``realtime`` id of their file.

Terms: the real-time data are not republished within 24 hours (agreement obtained by e-mail: they
serve the computation, shown for safety with the source).
"""
from __future__ import annotations

import re
import xml.etree.ElementTree as ET
from datetime import date, datetime
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import epoch_day
from . import Day, Read

PREFIX = "FVG_"
ZONE = ZoneInfo("UTC")
URL = "https://dev.meteo.fvg.it/xml/stazioni/{}_week.xml"
MAX_DAY_MM = 700.0
# The site is down: no use waiting for every gauge.
MAX_FAILURES_IN_A_ROW = 3


def read(ctx: Read) -> Iterator[Day]:
    failures = 0
    for code, station in sorted(ctx.stations.items()):
        ident = station.get("realtime")
        if not ident:
            continue
        try:
            days = _days(ctx.net.get_bytes(URL.format(ident)))
        except Exception as error:  # noqa: BLE001 - the other gauges are still read
            ctx.errors.append(f"{ident}: {error!r}"[:200])
            failures += 1
            if failures >= MAX_FAILURES_IN_A_ROW:
                return
            continue
        failures = 0
        for day, mm in days.items():
            if ctx.first_day <= day < ctx.today:
                yield Day(code, day, mm)


def _days(content: bytes) -> dict[int, float]:
    """Epoch day -> mm of the days that ended before the file was written."""
    root = ET.fromstring(content)
    # "08/12/2026 07:30:57 UTC"
    written = datetime.strptime((root.findtext("last_update") or "").strip()[:10], "%d/%m/%Y").date()
    values = {}
    for node in root.iter("day"):
        mm = (node.findtext("rr") or "").strip()
        if not re.fullmatch(r"\d+(\.\d+)?", mm) or float(mm) > MAX_DAY_MM:
            continue
        day = date.fromisoformat(node.get("ymd", ""))
        if day < written:
            values[epoch_day(day)] = float(mm)
    return values
