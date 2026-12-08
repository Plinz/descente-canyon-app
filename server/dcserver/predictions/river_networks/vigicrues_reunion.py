"""Live discharge of La Réunion (Vigicrues Réunion, DEAL de La Réunion; Licence Ouverte, source
"© Vigicrues", no key), m³/s every five minutes. Shown in the app only, the model never reads it.

Hub'Eau holds the same stations but receives their real time in batches (it stood still from the 1st
of the month in October and December 2026), so each is also read here, as a **stand-in** shown while
Hub'Eau has no recent value. Not the same series: the water levels are those of Hub'Eau but the two
sites convert them into flows differently (up to twice as much at Saint-Denis, a third at Langevin),
so a stand-in has its own code ``VCR_<site>`` and nothing computed from Hub'Eau's history (flow
zones, usual flows, flows of past reports) goes with it.

The address is the one the site's own graphs call, not a documented service. It stamps the values with
the local time of the island written as if it were UTC, and keeps about thirty days.
"""
from __future__ import annotations

import json
from datetime import datetime, time, timedelta, timezone
from typing import TYPE_CHECKING, Any
from zoneinfo import ZoneInfo

from ..days import epoch_day

if TYPE_CHECKING:
    from ..net import Net
    from ..river_gauges import RiverGauges

PROVIDER = "vigicrues_reunion"
PREFIX = "VCR_"
ZONE = ZoneInfo("Indian/Reunion")
API = "https://www.vigicrues-reunion.re/assets/php/vigicrues/valeurs.php"
# Hub'Eau site code -> station of the site, for those that give a flow.
STATIONS = {
    "40010002": "L03", "40120001": "L23", "40120002": "L09", "40130002": "L20", "40130004": "L35", "40130005": "L32",
    "40300001": "L15", "40300002": "L26", "40300003": "L19", "40300004": "L18", "40300005": "L31", "40300009": "L38",
    "40310001": "L10", "40320001": "L13", "40320002": "L07", "40320004": "L24", "40400001": "L06", "40410001": "L05",
    "40500002": "L27", "40510001": "L11", "40620003": "L12", "40620005": "L34", "40620007": "L28",
}
# Gauge of the asset -> the code shown in its place while it has no recent value.
STAND_INS = {site: PREFIX + site for site in STATIONS}
# Days read: all the site keeps the first time, then enough for the curve of the app.
FIRST_DAYS = 31
DAYS = 15
# A day's mean needs three quarters of its five-minute values.
MIN_DAY_VALUES = 216
# How far from 24 h before the latest value the one compared with may be.
DAY_BEFORE_TOLERANCE_S = 3600


def refresh(store: RiverGauges, net: Net, now: float) -> dict[str, Any]:
    stations = {STATIONS[code.removeprefix(PREFIX)]: code for code in store.stations_of(PROVIDER)}
    calls = net.calls
    today = datetime.fromtimestamp(now, ZONE).date()
    known = store.db.execute("SELECT 1 FROM daily WHERE source = ? LIMIT 1", (PROVIDER,)).fetchone()
    first = today - timedelta(days=DAYS if known else FIRST_DAYS)
    payload = net.get_json(API, form={
        "mesure": "debit", "liste": json.dumps(sorted(stations)),
        "date_anterieure": int(datetime.combine(first, time.min, timezone.utc).timestamp() * 1000),
    })
    latest = 0
    for station, rows in (payload.items() if isinstance(payload, dict) else ()):
        code = stations.get(station)
        values = _values(rows, now) if code is not None else []
        if not values:
            continue
        at, q, _ = values[-1]
        store.put_latest(code, at, q, _day_before(values, at))
        _put_days(store, code, values, epoch_day(today))
        latest += 1
    return {"gauges": len(stations), "calls": net.calls - calls, "latest": latest,
            "withYesterday": store.with_value(epoch_day(today) - 1, PROVIDER), "errors": []}


def _values(rows: Any, now: float) -> list[tuple[int, float, int]]:
    """``(epoch second, m³/s, local day)`` of ``[[milliseconds, m³/s], …]``, oldest first."""
    found = []
    for row in rows if isinstance(rows, list) else ():
        if not isinstance(row, list) or len(row) < 2 or not all(isinstance(v, (int, float)) for v in row[:2]) or row[1] < 0:
            continue
        local = datetime.fromtimestamp(row[0] / 1000, timezone.utc)
        at = int(local.replace(tzinfo=ZONE).timestamp())
        if at <= now + 900:
            found.append((at, float(row[1]), epoch_day(local.date())))
    return sorted(found)


def _day_before(values: list[tuple[int, float, int]], at: int) -> float | None:
    near = [(abs(moment - (at - 86400)), q) for moment, q, _ in values if abs(moment - (at - 86400)) <= DAY_BEFORE_TOLERANCE_S]
    return min(near)[1] if near else None


def _put_days(store: RiverGauges, code: str, values: list[tuple[int, float, int]], today: int) -> None:
    days: dict[int, list[float]] = {}
    for _, q, day in values:
        days.setdefault(day, []).append(q)
    for day, found in days.items():
        if day < today and len(found) >= MIN_DAY_VALUES:
            store.put_provisional_daily(code, day, sum(found) / len(found), PROVIDER)
