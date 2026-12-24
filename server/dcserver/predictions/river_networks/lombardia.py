"""Discharge of the ARPA Lombardia river gauges (open data on dati.lombardia.it, Socrata, no key,
IODL 2.0), m³/s, days in solar time (UTC+1 all year).

``647i-nhxk`` (``stato = VA``, not validated yet), as ``fetch_lomq.py`` reads it: the daily mean is
computed by the API, and a day kept with [MIN_SHARE] of the usual number of values of the gauge
(counted over the [USUAL_DAYS] days read at least). The latest value comes from the 10-minute rows.
The gauges are ``LOMQ_<sensor id>``.
"""
from __future__ import annotations

from collections import Counter
from datetime import date, datetime, timedelta, timezone
from typing import TYPE_CHECKING, Any

from ..days import day_of, epoch_day

if TYPE_CHECKING:
    from ..net import Net
    from ..river_gauges import RiverGauges

PROVIDER = "lombardia"
PREFIX = "LOMQ_"
ZONE = timezone(timedelta(hours=1))
API = "https://www.dati.lombardia.it/resource/647i-nhxk.json"
MIN_SHARE = 0.75
MIN_VALUES = 18
USUAL_DAYS = 30
MAX_DAYS = 45
LATEST_HOURS = 30


def refresh(store: RiverGauges, net: Net, now: float) -> dict[str, Any]:
    stations = store.stations_of(PROVIDER)
    errors: list[str] = []
    code_of = _sensors(stations)
    where = _where(code_of)
    today = epoch_day(datetime.fromtimestamp(now, ZONE).date())
    starts = store.start_days(stations, PROVIDER)
    first = max(today - MAX_DAYS, min(today - USUAL_DAYS, min(starts.values())))
    calls = net.calls
    try:
        rows = net.get_json(API, {
            "$select": "idsensore, date_trunc_ymd(data) AS day, avg(valore) AS q, count(*) AS n",
            "$where": f"{where}'{day_of(first).isoformat()}T00:00:00'",
            "$group": "idsensore, day",
            "$limit": 50000,
        })
        _put_days(store, code_of, starts, today, rows)
    except Exception as error:  # noqa: BLE001 - the latest values are still read
        errors.append(f"daily: {error!r}"[:200])
    latest = 0
    try:
        latest = _read_latest(store, net, code_of, now)
    except Exception as error:  # noqa: BLE001
        errors.append(f"latest: {error!r}"[:200])
    return {"gauges": len(stations), "calls": net.calls - calls, "latest": latest,
            "withYesterday": store.with_value(today - 1, PROVIDER), "errors": errors}


def refresh_latest(store: RiverGauges, net: Net, now: float) -> dict[str, Any]:
    """The latest values and the change over 24 hours only (``live_rivers.py``)."""
    stations = store.stations_of(PROVIDER)
    latest = _read_latest(store, net, _sensors(stations), now)
    return {"gauges": len(stations), "calls": 1, "latest": latest, "errors": []}


def _sensors(stations: dict[str, dict]) -> dict[str, str]:
    return {code.removeprefix(PREFIX): code for code in stations if code.removeprefix(PREFIX).isdigit()}


def _where(code_of: dict[str, str]) -> str:
    listed = ",".join(f"'{sensor}'" for sensor in sorted(code_of))
    return f"idsensore in ({listed}) AND stato = 'VA' AND valore >= 0 AND data >= "


def _read_latest(store: RiverGauges, net: Net, code_of: dict[str, str], now: float) -> int:
    since = datetime.fromtimestamp(now - LATEST_HOURS * 3600, ZONE)
    rows = net.get_json(API, {"$select": "idsensore, data, valore", "$where": f"{_where(code_of)}'{since:%Y-%m-%dT%H:%M:%S}'", "$limit": 50000})
    return _put_latest(store, code_of, rows)


def _put_days(store: RiverGauges, code_of: dict[str, str], starts: dict[str, int], today: int, rows: list[dict]) -> None:
    found: dict[str, list[tuple[int, float, int]]] = {}
    for row in rows:
        day = epoch_day(date.fromisoformat(row["day"][:10]))
        if row["idsensore"] in code_of and day < today:
            found.setdefault(code_of[row["idsensore"]], []).append((day, float(row["q"]), int(row["n"])))
    for code, days in found.items():
        usual = Counter(count for _, _, count in days).most_common(1)[0][0]
        for day, q, count in days:
            if count >= max(MIN_VALUES, MIN_SHARE * usual) and day >= starts[code]:
                store.put_provisional_daily(code, day, q, PROVIDER)


def _put_latest(store: RiverGauges, code_of: dict[str, str], rows: list[dict]) -> int:
    series: dict[str, dict[int, float]] = {}
    for row in rows:
        if row["idsensore"] in code_of:
            moment = datetime.fromisoformat(row["data"]).replace(tzinfo=ZONE)
            series.setdefault(code_of[row["idsensore"]], {})[int(moment.timestamp())] = float(row["valore"])
    for code, values in series.items():
        at = max(values)
        store.put_latest(code, at, values[at], values.get(at - 24 * 3600))
    return len(series)
