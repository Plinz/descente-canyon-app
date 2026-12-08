"""Rain of the Meteotrentino rain gauges (Autonomous Province of Trento, CC BY 4.0, no key), days in
solar time.

One call, ``service.asmx/getValoriAggregatiGiornoJson``: the daily total (``PrecTotale``) and the
number of measures (``numDati``) of every station over the last 6 days, up to yesterday. A day with
less than [MIN_COVERAGE] of the measures of the station's fullest day is left out (yesterday can
still be arriving: a later run takes it).
"""
from __future__ import annotations

from collections import defaultdict
from datetime import date, timedelta, timezone
from typing import Iterator

from ..days import epoch_day
from . import Day, Read

PREFIX = "TN_"
ZONE = timezone(timedelta(hours=1))
URL = "https://dati.meteotrentino.it/service.asmx/getValoriAggregatiGiornoJson"
MIN_COVERAGE = 0.75
# Under this, not even half a day of a station measuring every 15 minutes.
MIN_MEASURES = 48
MAX_DAY_MM = 700.0


def read(ctx: Read) -> Iterator[Day]:
    rows: dict[str, list[dict]] = defaultdict(list)
    for row in ctx.net.get_json(URL)["valoriAggregati"]:
        code = PREFIX + str(row.get("idstaz"))
        if code in ctx.stations:
            rows[code].append(row)
    for code, found in rows.items():
        needed = max(MIN_MEASURES, MIN_COVERAGE * max(row.get("numDati") or 0 for row in found))
        for row in found:
            mm = row.get("PrecTotale")
            if mm is None or not 0 <= mm <= MAX_DAY_MM or (row.get("numDati") or 0) < needed:
                continue
            day = epoch_day(date.fromisoformat(row["giorno"][:10]))
            if ctx.first_day <= day < ctx.today:
                yield Day(code, day, float(mm))
