"""Discharge of the ARSO river gauges (Slovenia, public, no key, source to be cited), daily means of
the calendar days as in ``fetch_arsoq.py``: the mean of the values stamped on the hour, with
[MIN_HOURS] of them at least. The published validated means are a year late: these are computed here.

Each run reads:

* the page of the last 7 days of each gauge (half hours up to the last midnight, same hourly values
  as the 30-day page of the training); the 30-day page too after a gap of more than a week;
* one file with the latest value of every station (stamped in CET).
"""
from __future__ import annotations

import html
import re
import xml.etree.ElementTree as ElementTree
from collections import defaultdict
from datetime import datetime, timedelta, timezone
from typing import Any
from zoneinfo import ZoneInfo

from ..days import epoch_day
from ..net import Net
from ..river_gauges import REREAD_DAYS, RiverGauges

PROVIDER = "arso"
SOURCE = "arso"
PREFIX = "ARSOQ_"
ZONE = ZoneInfo("Europe/Ljubljana")
CET = timezone(timedelta(hours=1))
LIVE = "https://www.arso.gov.si/xml/vode/hidro_podatki_zadnji.xml"
PAGE = "https://www.arso.gov.si/vode/podatki/amp/H{station}_t_{days}.html"
MIN_HOURS = 18
WEEK = 7
# How far before "24 hours before the latest value" a value still stands for it.
BEFORE_TOLERANCE = timedelta(hours=3)
# Gauges failing in a row before the site is given up for this run.
MAX_FAILURES = 3


def refresh(store: RiverGauges, net: Net, now: float) -> dict[str, Any]:
    stations = store.stations_of(PROVIDER)
    report: dict[str, Any] = {"gauges": len(stations), "calls": 0, "errors": []}
    if not stations:
        return report
    calls_before = net.calls
    today = epoch_day(datetime.fromtimestamp(now, ZONE).date())
    starts = store.start_days(stations, SOURCE)
    try:
        live = _live(net)
    except Exception as error:  # noqa: BLE001 - the daily means do not need it
        report["errors"].append(f"latest: {error!r}"[:200])
        live = {}
    failures = latest = 0
    for code in sorted(stations):
        station = code.removeprefix(PREFIX)
        values: dict[datetime, float] = {}
        try:
            values = _table(net, station, WEEK)
            # ``start_days`` is REREAD_DAYS before the last day known here.
            if starts[code] + REREAD_DAYS < today - WEEK:
                values = {**_table(net, station, 30), **values}
            failures = 0
        except Exception as error:  # noqa: BLE001 - one gauge never stops the others
            report["errors"].append(f"{code}: {error!r}"[:200])
            failures += 1
        for day, q in _daily(values).items():
            if starts[code] <= day < today:
                store.put_provisional_daily(code, day, q, SOURCE)
        if station in live:
            at, q = live[station]
            then = at.replace(tzinfo=None) - timedelta(hours=24)
            before = [stamp for stamp in values if then - BEFORE_TOLERANCE <= stamp <= then]
            store.put_latest(code, int(at.timestamp()), q, values[max(before)] if before else None)
            latest += 1
        if failures >= MAX_FAILURES:
            break
    report["latest"] = latest
    report["withYesterday"] = store.with_value(today - 1, SOURCE)
    report["calls"] = net.calls - calls_before
    report["errors"] = report["errors"][:5]
    return report


def _table(net: Net, station: str, days: int) -> dict[datetime, float]:
    """Stamp -> m³/s of a gauge's page of the last [days] days."""
    page = net.get_text(PAGE.format(station=station, days=days))
    table = re.search(r'<table class="podatki">(.*?)</table>', page, re.S)
    if table is None:
        raise RuntimeError("no table in the page")
    rows = [[html.unescape(cell).strip() for cell in re.findall(r"<t[hd][^>]*>(.*?)</t[hd]>", row, re.S)]
            for row in re.findall(r"<tr[^>]*>(.*?)</tr>", table.group(1), re.S)]
    column = next((i for i, name in enumerate(rows[0]) if name.startswith("Pretok")), None) if rows else None
    if column is None:
        raise RuntimeError("no discharge column")
    values = {}
    for cells in rows[1:]:
        if len(cells) > column and re.fullmatch(r"\d+(\.\d+)?", cells[column]):
            values[datetime.strptime(cells[0], "%d.%m.%Y %H:%M")] = float(cells[column])
    return values


def _daily(values: dict[datetime, float]) -> dict[int, float]:
    hours: dict[int, list[float]] = defaultdict(list)
    for stamp, q in values.items():
        if stamp.minute == 0:
            hours[epoch_day(stamp.date())].append(q)
    return {day: sum(found) / len(found) for day, found in hours.items() if len(found) >= MIN_HOURS}


def _live(net: Net) -> dict[str, tuple[datetime, float]]:
    """Station -> its latest discharge and when."""
    found = {}
    for station in ElementTree.fromstring(net.get_bytes(LIVE)).findall("postaja"):
        text, stamp = (station.findtext("pretok") or "").strip(), (station.findtext("datum_cet") or "").strip()
        if text and stamp:
            found[station.get("sifra")] = (datetime.strptime(stamp, "%Y-%m-%d %H:%M").replace(tzinfo=CET), float(text))
    return found
