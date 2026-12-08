"""Rain of the RIA stations of IFAPA (Andalusia, CC BY 4.0, no key), local days.

One request a station and run: ``datosdiarios/forceEt0/<province>/<station>/<from>/<to>``, the
published days up to the day before (new ones around 09:30). A period without any published day
answers 404, so a few days before the ones wanted are always asked. The gauge codes are
``RIA_<province>-<station>``.
"""
from __future__ import annotations

from datetime import date
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day
from . import Day, Read

PREFIX = "RIA_"
ZONE = ZoneInfo("Europe/Madrid")
API = "https://www.juntadeandalucia.es/agriculturaypesca/ifapa/riaws/datosdiarios/forceEt0"
MAX_DAY_MM = 400.0
# So many stations in a row without an answer: the service is down.
MAX_FAILURES = 3
ASKED_DAYS = 4


def read(ctx: Read) -> Iterator[Day]:
    failures = 0
    first, last = day_of(min(ctx.first_day, ctx.today - ASKED_DAYS)), day_of(ctx.today - 1)
    for code in sorted(ctx.stations):
        province, station = code.removeprefix(PREFIX).split("-", 1)
        try:
            rows = ctx.net.get_json(f"{API}/{province}/{station}/{first}/{last}")
            failures = 0
        except Exception as error:  # noqa: BLE001 - the other stations are still read
            ctx.errors.append(f"{code}: {error!r}"[:200])
            failures += 1
            if failures >= MAX_FAILURES:
                return
            continue
        for row in rows:
            mm = row.get("precipitacion")
            if mm is not None and 0.0 <= mm <= MAX_DAY_MM:
                yield Day(code, epoch_day(date.fromisoformat(row["fecha"])), float(mm))
