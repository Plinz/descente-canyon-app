"""The rivers almost live: the latest flow of the gauges, read once an hour and published apart.

The estimates carry the flow measured at the full run, two to three hours old on average when it is
read. Between the full runs, the quarter-hour run (``job.run_reports``) asks the providers that
give their latest values in a few requests, and publishes a small file (the manifest's ``rivers``)
the app lays over the estimates it already has:

    {"schema": 1, "generatedAt": "...", "gauges": {"<code>": [epoch second, m³/s, m³/s 24 h before or null]}}
"""
from __future__ import annotations

import json
from collections.abc import Callable
from pathlib import Path
from typing import Any

from ..publish import atomic_write_bytes
from ..util import iso_utc
from . import bafu as BAFU
from . import hubeau as HUBEAU
from . import parallel as P
from . import saih as SAIH
from .net import Net
from .river_gauges import RiverGauges
from .river_networks import ehyd as EHYD
from .river_networks import lombardia as LOMBARDIA

SCHEMA = 1
# A little under an hour: the run comes every quarter of an hour, give or take a minute.
EVERY_S = 55 * 60
STATE = "rivers.json"
# An older value is not "measured now" (as in RiverGauges.published).
MAX_AGE_S = 24 * 3600


def due(directory: Path, now: float) -> bool:
    try:
        return now - float(json.loads((directory / STATE).read_text())["readAt"]) >= EVERY_S
    except (OSError, ValueError, KeyError, TypeError):
        return True


def read(directory: Path, now: float) -> None:
    """Notes that the latest values were asked at [now]."""
    atomic_write_bytes(directory / STATE, json.dumps({"readAt": now}).encode("utf-8"))


def refresh(gauges: RiverGauges, fetch_json: Callable[[str, dict], Any], now: float, *, saih: SAIH.SaihClient,
            bafu: BAFU.BafuClient, net: Net | None) -> dict[str, Any]:
    """Asks the latest values only; the daily means stay to the full runs."""
    tasks = {
        HUBEAU.PROVIDER: lambda: HUBEAU.refresh_latest(gauges, fetch_json, now),
        SAIH.PROVIDER: lambda: SAIH.refresh_latest(gauges, saih, now),
        BAFU.PROVIDER: lambda: BAFU.refresh_latest(gauges, bafu, now),
    }
    if net is not None:
        # One request gives every Austrian gauge, latest values only: its whole refresh.
        tasks[EHYD.PROVIDER] = lambda: P.with_own_net(net, lambda mine: EHYD.refresh(gauges, mine, now))
        tasks[LOMBARDIA.PROVIDER] = lambda: P.with_own_net(net, lambda mine: LOMBARDIA.refresh_latest(gauges, mine, now))
    report = P.run_all({provider: task for provider, task in tasks.items() if gauges.stations_of(provider)})
    gauges.db.commit()
    return report


def payload(gauges: RiverGauges, now: float) -> dict[str, Any]:
    """The published file: every gauge measured less than a day ago."""
    found = {}
    for code, at, q, before in gauges.db.execute("SELECT code, at, q, q_before FROM latest WHERE at >= ? ORDER BY code", (int(now) - MAX_AGE_S,)):
        if code in gauges.stations:
            found[code] = [int(at), round(q, 3), None if before is None else round(before, 3)]
    return {"schema": SCHEMA, "generatedAt": iso_utc(now), "gauges": found}
