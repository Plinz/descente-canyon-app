"""Rain of the stations of the Cabildo de Tenerife (open data, CC BY, no key), local days.

There is no request for all stations: one a station, sensor and year (about 1 s each) of
``readings/summarized``, the days up to the day before. The API now and then leaves a connection
hanging: a short timeout and a second try. The asset's gauges carry their rain ``sensors``.
"""
from __future__ import annotations

from datetime import date
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day
from . import Day, Read

PREFIX = "TFE_"
ZONE = ZoneInfo("Atlantic/Canary")
API = "https://datos.tenerife.es/api/meteo/latest/readings/summarized/station"
MAX_DAY_MM = 400.0
TIMEOUT_S = 30
ATTEMPTS = 2
PAUSE_S = 0.2
# So many requests in a row without an answer: the service is down.
MAX_FAILURES = 4


def read(ctx: Read) -> Iterator[Day]:
    if ctx.first_day >= ctx.today:
        return
    years = range(day_of(ctx.first_day).year, day_of(ctx.today - 1).year + 1)
    timeout = getattr(ctx.net, "timeout", None)
    ctx.net.timeout = TIMEOUT_S
    failures = 0
    try:
        for code, station in sorted(ctx.stations.items()):
            # The sensor installed last wins: read last.
            for sensor in sorted(station.get("sensors") or []):
                for year in years:
                    try:
                        answer = _ask(ctx, f"{API}/{code.removeprefix(PREFIX)}/year/{year}", {"idWeatherstationsensor": sensor})
                        failures = 0
                    except Exception as error:  # noqa: BLE001 - the other stations are still read
                        ctx.errors.append(f"{code}: {error!r}"[:200])
                        failures += 1
                        if failures >= MAX_FAILURES:
                            return
                        continue
                    yield from _days(ctx, code, answer)
                    ctx.net.sleep(PAUSE_S)
    finally:
        ctx.net.timeout = timeout


def _ask(ctx: Read, url: str, params: dict) -> dict:
    for attempt in range(ATTEMPTS):
        try:
            return ctx.net.get_json(url, params)
        except OSError:
            if attempt == ATTEMPTS - 1:
                raise
    raise RuntimeError("unreachable")


def _days(ctx: Read, code: str, answer: dict) -> Iterator[Day]:
    for found in (answer.get("summarized") or {}).get("sensors") or []:
        for row in found.get("dates") or []:
            total = row["values"][0].get("total") if row.get("values") else None
            if total in (None, ""):
                continue
            day = epoch_day(date.fromisoformat(row["observation_date"]))
            if ctx.first_day <= day < ctx.today and 0.0 <= float(total) <= MAX_DAY_MM:
                yield Day(code, day, float(total))
