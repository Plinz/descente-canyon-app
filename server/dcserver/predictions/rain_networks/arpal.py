"""Rain of the ARPAL rain gauges (Liguria), UTC days.

OMIRL, the real-time observatory (public, no key; reuse agreed by e-mail), gives per gauge the daily rain of the last 30 days
(``charts/<code>/Pluvio30``, XML): the value stamped J+1 00:00 UTC is the day J, the same day as the
ARPAL archive the training reads (``fetch_arpal_liguria.py``). There is no request for all the gauges
at once. The gauge's code is its OMIRL one.
"""
from __future__ import annotations

import urllib.parse
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from typing import Iterator

from ..days import epoch_day
from . import Day, Read

PREFIX = "ARPAL_"
ZONE = timezone.utc
CHART = "https://omirl.regione.liguria.it/Omirl/rest/charts/{}/Pluvio30"
# The daily series of the chart (the other one is the running total).
DAILY_SERIES = "Pioggia 1g"
MARGIN_DAYS = 3
# The site is taken as down after this many gauges failing in a row.
MAX_FAILURES = 5


def read(ctx: Read) -> Iterator[Day]:
    failures = 0
    for code in sorted(ctx.stations):
        try:
            values = _daily(ctx.net.get_bytes(CHART.format(urllib.parse.quote(code.removeprefix(PREFIX), safe=""))))
        except Exception as error:  # noqa: BLE001 - one gauge never stops the others
            ctx.errors.append(f"{code}: {error!r}"[:200])
            failures += 1
            if failures >= MAX_FAILURES:
                ctx.errors.insert(0, f"stopped after {failures} failures in a row")
                return
            continue
        failures = 0
        for day, mm in values:
            if day >= ctx.first_day - MARGIN_DAYS:
                yield Day(code, day, mm)


def _daily(chart: bytes) -> list[tuple[int, float]]:
    """(epoch day, mm) of the chart's daily series; the days without a value are left out."""
    for series in ET.fromstring(chart).findall("dataSeries"):
        if series.findtext("name") != DAILY_SERIES:
            continue
        out = []
        for point in series.findall("data"):
            stamp, value = (item.text for item in point.findall("item"))
            if value is not None:
                moment = datetime.fromtimestamp(int(stamp) / 1000, timezone.utc)
                out.append((epoch_day(moment.date()) - 1, round(float(value), 1)))
        return out
    raise ValueError(f"no series {DAILY_SERIES!r}")
