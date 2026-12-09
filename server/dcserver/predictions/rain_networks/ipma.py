"""Rain of the Portuguese stations, Azores included (IPMA open data, no key; the source must be
cited, no for-profit use).

These gauges only serve canyons the model learned without one (``serving_gauges.py``). The feed holds
the last 24 hours only, so each run keeps its hours (``precAcumulada``, the rain of the hour ending at
the stamp, UTC, -99 without a value) and the store adds them up into days: the server's own history
starts with it.
"""
from __future__ import annotations

from datetime import datetime, timezone
from typing import Iterator
from zoneinfo import ZoneInfo

from . import Read, Sample

PREFIX = "IPMA_"
ZONE = ZoneInfo("Europe/Lisbon")
API = "https://api.ipma.pt/open-data/observation/meteorology/stations/observations.json"


def read(ctx: Read) -> Iterator[Sample]:
    for stamp, stations in (ctx.net.get_json(API) or {}).items():
        end = int(datetime.fromisoformat(stamp).replace(tzinfo=timezone.utc).timestamp())
        for station, values in (stations or {}).items():
            code, mm = PREFIX + station, (values or {}).get("precAcumulada")
            if code in ctx.stations and mm is not None and mm >= 0:
                yield Sample(code, end, float(mm))
