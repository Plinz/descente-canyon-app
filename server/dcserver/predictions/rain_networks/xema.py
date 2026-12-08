"""Rain of the Meteocat XEMA stations (Catalonia, open data on Socrata, no key), UTC days.

Two queries a run:

* the daily rain (``7bvh-jvq2``, variable 1300, up to two days ago) of every station;
* the half-hourly rain of the last [LIVE_DAYS] days (``nzvn-apee``, variable 35, stamped with the
  start of the period), summed by the portal: a provisional day once [MIN_HALF_HOURS] are there.
"""
from __future__ import annotations

from datetime import date, timezone
from typing import Iterator

from ..days import day_of, epoch_day
from . import Day, Read

PREFIX = "XEMA_"
ZONE = timezone.utc
API = "https://analisi.transparenciacatalunya.cat/resource"
DAILY_API = f"{API}/7bvh-jvq2.json"
HALF_HOURLY_API = f"{API}/nzvn-apee.json"
LIVE_DAYS = 7
MIN_HALF_HOURS = 44  # 22 hours of the day
MAX_DAY_MM = 1000.0
LIMIT = 50000


def read(ctx: Read) -> Iterator[Day]:
    names = ",".join("'" + code.removeprefix(PREFIX).replace("'", "") + "'" for code in sorted(ctx.stations))
    yield from _guarded(ctx, "daily", _daily(ctx, names))
    yield from _guarded(ctx, "half-hourly", _half_hourly(ctx, names))


def _daily(ctx: Read, names: str) -> Iterator[Day]:
    rows = ctx.net.get_json(DAILY_API, {
        "$select": "codi_estacio, data_lectura, valor, estat",
        "$where": f"codi_variable = '1300' AND codi_estacio in({names}) AND data_lectura >= '{day_of(ctx.first_day)}T00:00:00'",
        "$order": "data_lectura", "$limit": LIMIT})
    values: dict[tuple[str, str], float] = {}
    for row in rows:
        # Some days are there twice, one row without a state: the first one with a state stays.
        if row.get("estat") == "No representatiu" or row.get("valor") is None:
            continue
        key = (row["codi_estacio"], row["data_lectura"][:10])
        if key not in values or row.get("estat"):
            values[key] = float(row["valor"])
    for (station, day), mm in values.items():
        if 0.0 <= mm <= MAX_DAY_MM:
            yield Day(PREFIX + station, epoch_day(date.fromisoformat(day)), mm)


def _half_hourly(ctx: Read, names: str) -> Iterator[Day]:
    first = day_of(max(ctx.first_day, ctx.today - LIVE_DAYS))
    rows = ctx.net.get_json(HALF_HOURLY_API, {
        "$select": "codi_estacio, date_trunc_ymd(data_lectura) AS dia, sum(valor_lectura) AS mm, count(*) AS n",
        "$where": f"codi_variable = '35' AND codi_estacio in({names}) AND data_lectura >= '{first}T00:00:00'",
        "$group": "codi_estacio, dia", "$limit": LIMIT})
    for row in rows:
        if row.get("mm") is not None and int(row["n"]) >= MIN_HALF_HOURS:
            day = epoch_day(date.fromisoformat(row["dia"][:10]))
            yield Day(PREFIX + row["codi_estacio"], day, float(row["mm"]), final=False)


def _guarded(ctx: Read, name: str, days: Iterator[Day]) -> Iterator[Day]:
    """[days]; a failure is reported and the other query is still read."""
    try:
        yield from days
    except Exception as error:  # noqa: BLE001
        ctx.errors.append(f"{name}: {error!r}"[:200])
