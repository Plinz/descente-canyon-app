"""Daily rain of the German precipitation stations (Deutscher Wetterdienst, CC BY 4.0, no key).

These gauges only serve canyons the model learned without one (``serving_gauges.py``). One zip per
station holds its last 500 days; ``RS`` of day ``MESS_DATUM`` is the rain of the 24 hours starting
that morning (05:50 UTC), as Météo-France dates its days. A station that already has yesterday is not
downloaded again.
"""
from __future__ import annotations

import io
import zipfile
from datetime import date
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import epoch_day
from . import Day, Read

PREFIX = "DWD_"
ZONE = ZoneInfo("Europe/Berlin")
BASE = "https://opendata.dwd.de/climate_environment/CDC/observations_germany/climate/daily/more_precip/recent/"


def read(ctx: Read) -> Iterator[Day]:
    have = ctx.kept.get(ctx.today - 1, set())
    for code in sorted(ctx.stations):
        if code in have:
            continue
        try:
            content = ctx.net.get_bytes(f"{BASE}tageswerte_RR_{code[len(PREFIX):]}_akt.zip")
            yield from _days(ctx, code, content)
        except Exception as error:  # noqa: BLE001 - the other stations are still read
            ctx.errors.append(f"{code}: {error!r}"[:200])


def _days(ctx: Read, code: str, content: bytes) -> Iterator[Day]:
    with zipfile.ZipFile(io.BytesIO(content)) as archive:
        name = next(n for n in archive.namelist() if n.startswith("produkt"))
        lines = archive.read(name).decode("latin-1").splitlines()
    header = [column.strip() for column in lines[0].split(";")]
    stamp, rain = header.index("MESS_DATUM"), header.index("RS")
    for line in lines[1:]:
        cells = [cell.strip() for cell in line.split(";")]
        if len(cells) <= max(stamp, rain):
            continue
        day = epoch_day(date(int(cells[stamp][:4]), int(cells[stamp][4:6]), int(cells[stamp][6:8])))
        mm = float(cells[rain])
        if ctx.first_day <= day < ctx.today and mm >= 0:
            yield Day(code, day, mm)
