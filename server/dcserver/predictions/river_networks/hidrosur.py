"""River gauges of the Red Hidrosur (credit "Red Hidrosur, Junta de Andalucía"): daily mean, m³/s,
local day, up to yesterday.

One request for all of them: the daily table of the river sensors. Its column "Caudal Medio (m3/s)"
holds in fact the volume of the day in m³ (``fetch_hidrosur.py``); a day with more than [MAX_ERROR]
% of errors is left out.
"""
from __future__ import annotations

from datetime import datetime
from typing import TYPE_CHECKING, Any

from ..days import epoch_day
from ..net import Net
from ..rain_networks.hidrosur import ZONE, daily_rows, number, row_day

if TYPE_CHECKING:
    from ..river_gauges import RiverGauges

PROVIDER = "hidrosur"
CODE_PREFIX = "HSURQ_"
MAX_DAYS = 365  # a longer period answers an empty table
MAX_ERROR = 10.0
MAX_SPECIFIC_Q = 3.0  # m³/s per km², mean of a day: above, a sensor fault


def refresh(store: RiverGauges, net: Net, now: float) -> dict[str, Any]:
    stations = store.stations_of(PROVIDER)
    report: dict[str, Any] = {"gauges": len(stations), "values": 0, "errors": []}
    if not stations:
        return report
    calls = net.calls
    today = epoch_day(datetime.fromtimestamp(now, ZONE).date())
    starts = store.start_days(stations, PROVIDER)
    first = max(today - MAX_DAYS, min(starts.values()))
    rows = daily_rows(net, "R", first, today)
    if not rows:
        report["errors"].append("no river in the daily table")
    by_number = {code.removeprefix(CODE_PREFIX): code for code in stations}
    # Station, name, sensor, day, volume (m³), % of errors.
    for row in rows:
        code = by_number.get(row[0])
        if code is None or row[2] != stations[code]["signal"]:
            continue
        # [starts] also leaves out the day before the period asked, which the table gives cut short.
        day, volume, errors = row_day(row), number(row[4]), number(row[5])
        if volume is None or (errors is not None and errors > MAX_ERROR) or not starts[code] <= day < today:
            continue
        q, area = volume / 86400.0, stations[code].get("areaKm2")
        if q >= 0 and (area is None or q <= MAX_SPECIFIC_Q * area):
            store.put_daily(code, day, q, PROVIDER)
            report["values"] += 1
    report["calls"] = net.calls - calls
    report["withYesterday"] = store.with_value(today - 1, PROVIDER)
    return report
