"""Discharge of the river gauges of South Tyrol (open data of the Autonomous Province of Bolzano,
CC0, no key), m³/s every 5 or 10 minutes, local time. Shown in the app only, the model never read
them.

As ``fetch_bzq.py`` reads it: one call per gauge, the daily mean computed here and kept with
[MIN_SHARE] of the usual number of values of the gauge. The gauges are ``BZQ_<station>``.
"""
from __future__ import annotations

from collections import Counter, defaultdict
from datetime import datetime, timedelta, timezone
from typing import TYPE_CHECKING, Any
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day

if TYPE_CHECKING:
    from ..net import Net
    from ..river_gauges import RiverGauges

PROVIDER = "bolzano"
PREFIX = "BZQ_"
ZONE = ZoneInfo("Europe/Rome")
API = "https://geoservices.buergernetz.bz.it/services/meteo/v1/timeseries"
# The stamps say which of the two local times they are in.
OFFSETS = {"CET": timezone(timedelta(hours=1)), "CEST": timezone(timedelta(hours=2))}
MIN_SHARE = 0.75
MIN_VALUES = 18
# Also what counts the usual number of values of a day.
MIN_DAYS = 8
MAX_DAYS = 45


def refresh(store: RiverGauges, net: Net, now: float) -> dict[str, Any]:
    stations = store.stations_of(PROVIDER)
    today = epoch_day(datetime.fromtimestamp(now, ZONE).date())
    starts = store.start_days(stations, PROVIDER)
    errors: list[str] = []
    calls, latest = net.calls, 0
    for code in sorted(stations):
        first = max(today - MAX_DAYS, min(today - MIN_DAYS, starts[code]))
        try:
            rows = net.get_json(API, {
                "station_code": code.removeprefix(PREFIX), "sensor_code": "Q",
                "date_from": f"{day_of(first):%Y%m%d}", "date_to": f"{day_of(today + 1):%Y%m%d}",
            })
            values = _values(rows)
        except Exception as error:  # noqa: BLE001 - one gauge never stops the others
            errors.append(f"{code}: {error!r}"[:200])
            continue
        _put_days(store, code, values, first, today)
        if values:
            at = max(values)
            store.put_latest(code, at, values[at], values.get(at - 24 * 3600))
            latest += 1
    return {"gauges": len(stations), "calls": net.calls - calls, "latest": latest,
            "withYesterday": store.with_value(today - 1, PROVIDER), "errors": errors[:5]}


def _values(rows: list[dict]) -> dict[int, float]:
    """Epoch second -> m³/s."""
    values = {}
    for row in rows:
        stamp, zone = row["DATE"][:19], OFFSETS.get(row["DATE"][19:])
        if zone is not None and row["VALUE"] is not None and row["VALUE"] >= 0:
            values[int(datetime.fromisoformat(stamp).replace(tzinfo=zone).timestamp())] = float(row["VALUE"])
    return values


def _put_days(store: RiverGauges, code: str, values: dict[int, float], first: int, today: int) -> None:
    days: dict[int, list[float]] = defaultdict(list)
    for at, q in values.items():
        # The value stamped 00:00 closes the day before.
        days[epoch_day(datetime.fromtimestamp(at - 1, ZONE).date())].append(q)
    if not days:
        return
    usual = Counter(len(found) for found in days.values()).most_common(1)[0][0]
    for day, found in days.items():
        if first <= day < today and len(found) >= max(MIN_VALUES, MIN_SHARE * usual):
            store.put_provisional_daily(code, day, sum(found) / len(found), PROVIDER)
