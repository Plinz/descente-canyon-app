"""River gauges of the Catalan internal basins (Agència Catalana de l'Aigua, open data, no key).

Socrata dataset ``hprm-xuw7``: the daily mean of each day since the last one kept (``seriesEnd`` the
first time), at most [MAX_DAYS] days back, up to yesterday (no value within the day: the app shows
yesterday's mean). One call for all the gauges; each keeps its own discharge ``variable``.
"""
from __future__ import annotations

from datetime import datetime
from typing import TYPE_CHECKING, Any, Callable
from zoneinfo import ZoneInfo

from .days import day_of, epoch_day

if TYPE_CHECKING:
    from .river_gauges import RiverGauges

PROVIDER = "aca"
SOURCE = "ACA"
API = "https://analisi.transparenciacatalunya.cat/resource/hprm-xuw7.json"
ZONE = ZoneInfo("Europe/Madrid")
MAX_DAYS = 40
PAGE = 50000


def refresh(store: RiverGauges, fetch_json: Callable[[str, dict], Any], now: float) -> dict[str, Any]:
    stations = store.stations_of(PROVIDER)
    report: dict[str, Any] = {"gauges": len(stations), "calls": 0, "errors": []}
    if not stations:
        return report
    today = epoch_day(datetime.fromtimestamp(now, ZONE).date())
    first = max(today - MAX_DAYS, min(store.start_days(stations, SOURCE).values()))
    quoted = ",".join(f"'{code}'" for code in sorted(stations))
    report["calls"] += 1
    try:
        rows = fetch_json(API, {
            "$where": f"codi_estacio in ({quoted}) AND tipus_variable = 'Cabal riu' AND dia >= '{day_of(first).isoformat()}T00:00:00'",
            "$select": "codi_estacio, codi_variable, dia, valor", "$limit": PAGE})
    except Exception as error:  # noqa: BLE001 - the gauges are an input among others
        report["errors"].append(repr(error)[:200])
        return report
    kept = 0
    for row in rows or []:
        code, value = row.get("codi_estacio"), row.get("valor")
        station = stations.get(code)
        if station is None or value in (None, "") or str(row.get("codi_variable")) != str(station.get("variable")):
            continue
        day = epoch_day(datetime.fromisoformat(row["dia"][:10]).date())
        if day < today:
            store.put_daily(code, day, float(value), SOURCE)
            kept += 1
    report["values"] = kept
    report["withYesterday"] = store.with_value(today - 1, SOURCE)
    return report
