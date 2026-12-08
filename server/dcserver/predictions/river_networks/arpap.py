"""Discharge of the ARPA Piemonte river gauges (open data, no key), m³/s, local days (Rome time).

The real-time feed (``/api_realtime/data_pie``: hourly values of the last 3 days, every station)
gives the water LEVEL only. As ``fetch_pieq.py``: the discharge is read from the gauge's rating curve,
linearly between its points, never beyond them; a day is kept with [MIN_HOURS] hourly values inside
the curve and [MIN_INSIDE] of them all inside it.

A gauge of the asset carries ``realtime`` (its station code in the feed) and ``curve`` (``[level,
discharge]`` points), written by ``export_pieq_curves.py`` only for the curves that give back the
validated discharges; a gauge without them has no recent value. The gauges are ``PIEQ_<point>``.
"""
from __future__ import annotations

from bisect import bisect_right
from datetime import date, datetime
from typing import TYPE_CHECKING, Any
from zoneinfo import ZoneInfo

from ..days import epoch_day

if TYPE_CHECKING:
    from ..net import Net
    from ..river_gauges import RiverGauges

PROVIDER = "arpap"
ZONE = ZoneInfo("Europe/Rome")
API = "https://utility.arpa.piemonte.it/api_realtime/data_pie"
PAGE = 10000
MAX_PAGES = 10
MIN_HOURS = 18
MIN_INSIDE = 0.9
# The latest value is only "now" when it is this recent.
LATEST_HOURS = 24


def refresh(store: RiverGauges, net: Net, now: float) -> dict[str, Any]:
    stations = store.stations_of(PROVIDER)
    read = {s["realtime"]: (code, s["curve"]) for code, s in stations.items() if s.get("realtime") and s.get("curve")}
    errors: list[str] = []
    calls = net.calls
    levels: dict[str, dict[datetime, float]] = {}
    if read:
        try:
            for page in range(1, MAX_PAGES + 1):
                payload = net.get_json(API, {"page": page, "page_size": PAGE})
                for row in payload.get("data") or []:
                    if row.get("station_code") in read and row.get("hydrometric_level") is not None:
                        levels.setdefault(row["station_code"], {})[datetime.fromisoformat(row["date"])] = float(row["hydrometric_level"])
                if page >= (payload.get("total_pages") or 0):
                    break
        except Exception as error:  # noqa: BLE001 - the pages already read are still used
            errors.append(repr(error)[:200])
    today = datetime.fromtimestamp(now, ZONE).date()
    latest = 0
    for station, hours in levels.items():
        code, curve = read[station]
        _put_days(store, code, curve, hours, today)
        latest += _put_latest(store, code, curve, hours, now)
    return {"gauges": len(stations), "withCurve": len(read), "calls": net.calls - calls, "latest": latest,
            "withYesterday": store.with_value(epoch_day(today) - 1, PROVIDER), "errors": errors}


def discharge(curve: list[list[float]], level: float) -> float | None:
    """The discharge of [level] on the curve, None outside it."""
    if not curve[0][0] <= level <= curve[-1][0]:
        return None
    above = bisect_right(curve, level, key=lambda point: point[0])
    if above == len(curve):
        return float(curve[-1][1])
    (low, q_low), (high, q_high) = curve[above - 1], curve[above]
    return q_low + (q_high - q_low) * (level - low) / (high - low)


def _put_days(store: RiverGauges, code: str, curve: list, hours: dict[datetime, float], today: date) -> None:
    by_day: dict[date, list[tuple[int, float]]] = {}
    for moment, level in hours.items():
        by_day.setdefault(moment.date(), []).append((moment.hour, level))
    for day, values in by_day.items():
        inside = [q for _, level in values if (q := discharge(curve, level)) is not None]
        if day >= today or len(inside) < MIN_HOURS or len(inside) < MIN_INSIDE * len(values):
            continue
        # The feed's first day loses its first hours as it ages: the mean kept earlier is better.
        truncated = day == min(by_day) and min(hour for hour, _ in values) > 1
        if truncated and store.daily_m3s(code, epoch_day(day)) is not None:
            continue
        store.put_provisional_daily(code, epoch_day(day), sum(inside) / len(inside), PROVIDER)


def _put_latest(store: RiverGauges, code: str, curve: list, hours: dict[datetime, float], now: float) -> bool:
    moment = max(hours)
    at = int(moment.timestamp())
    q = discharge(curve, hours[moment])
    if q is None or at < now - LATEST_HOURS * 3600:
        return False
    before = next((level for other, level in hours.items() if int(other.timestamp()) == at - 24 * 3600), None)
    store.put_latest(code, at, q, None if before is None else discharge(curve, before))
    return True
