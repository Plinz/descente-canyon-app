"""Rain of the ARPA Lombardia rain gauges (open data on dati.lombardia.it, Socrata, no key), days in
solar time (UTC+1 all year).

The 10-minute values of ``647i-nhxk`` are summed by the API as ``fetch_arpa_lombardia.py`` does it:
``valore`` of ``stato = VA`` by calendar day of the stamp, a day kept with [MIN_SLOTS] of its 144
slots at least. One request per [CHUNK_DAYS] days for all the gauges (about 10 s each; the whole
window in one would be too slow for the timeout). The gauge's code is its sensor id.
"""
from __future__ import annotations

from datetime import date, timedelta, timezone
from typing import Iterator

from ..days import day_of, epoch_day
from . import Day, Read

PREFIX = "ARPALOM_"
ZONE = timezone(timedelta(hours=1))
API = "https://www.dati.lombardia.it/resource/647i-nhxk.json"
MIN_SLOTS = 132
CHUNK_DAYS = 10
# The series of the gauges do not all end the same day and ``ctx.first_day`` follows the latest.
MARGIN_DAYS = 3


def read(ctx: Read) -> Iterator[Day]:
    sensors = sorted(code.removeprefix(PREFIX) for code in ctx.stations)
    listed = ",".join(f"'{sensor}'" for sensor in sensors if sensor.isdigit())
    first = ctx.first_day - MARGIN_DAYS
    # The latest days first: they are the ones the estimates need most.
    for end in range(ctx.today, first, -CHUNK_DAYS):
        start = max(first, end - CHUNK_DAYS)
        try:
            rows = ctx.net.get_json(API, {
                "$select": "idsensore, date_trunc_ymd(data) AS day, sum(valore) AS mm, count(*) AS n",
                "$where": f"idsensore in ({listed}) AND stato = 'VA' AND valore >= 0"
                          f" AND data >= '{day_of(start).isoformat()}T00:00:00' AND data < '{day_of(end).isoformat()}T00:00:00'",
                "$group": "idsensore, day",
                "$limit": 50000,
            })
        except Exception as error:  # noqa: BLE001 - the other days are still read
            ctx.errors.append(f"{day_of(start)}: {error!r}"[:200])
            continue
        for row in rows:
            if int(row["n"]) >= MIN_SLOTS:
                yield Day(PREFIX + row["idsensore"], epoch_day(date.fromisoformat(row["day"][:10])), round(float(row["mm"]), 1))
