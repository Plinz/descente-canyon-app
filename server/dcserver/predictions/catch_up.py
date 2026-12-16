"""The morning catch-up of the quarter-hour run (``job.run_reports``).

Many networks publish yesterday's rain or flow after the 06:40 UTC full run, and the next one is at
12:40, after the canyoners have left. So, once an hour between [HOURS], the quarter-hour run asks
again the sources that still lack yesterday for more than a tenth of their gauges; when values have
arrived since the last publication, every canyon is estimated again with them (no Open-Meteo call).

``predictions/inputs.json`` keeps how many recent gauge values the published estimates read;
``predictions/arrivals.jsonl`` one line per run and check with what each source had of yesterday,
to see when they publish.
"""
from __future__ import annotations

import json
from collections import defaultdict
from datetime import date, datetime, timezone
from pathlib import Path
from typing import Any

from ..publish import atomic_write_bytes
from .days import epoch_day

# UTC hours of the checks: from before the full run of 06:40 until the one of 12:40.
HOURS = range(5, 12)
# A little under an hour: the run comes every quarter of an hour, give or take a minute.
EVERY_S = 55 * 60
# A source with this share of its gauges has published yesterday: some never answer.
ENOUGH = 0.9
STATE = "inputs.json"
ARRIVALS = "arrivals.jsonl"
KEPT_LINES = 600

Coverage = dict[str, tuple[int, int]]


def source_of(code: str) -> str:
    """The source of a rain gauge: Météo-France (digits), MeteoSwiss or a network's prefix."""
    if code.isdigit():
        return "meteofrance"
    if code.startswith(("CHS_", "CHP_")):
        return "meteoswiss"
    return "rain:" + code.split("_", 1)[0] + "_"


def measure(codes: list[str], daily_rain: dict[str, dict[int, float]], automatic: dict[str, float],
            flows: dict[str, set[str]], flow_gauges: dict[str, set[str]], today: date) -> tuple[int, Coverage]:
    """(recent gauge values the estimates can read, per source: gauges with yesterday and gauges).
    [flows] and [flow_gauges]: the river gauges with a value of yesterday and all of them, by provider."""
    yesterday = epoch_day(today) - 1
    count = 0
    found: dict[str, list[int]] = defaultdict(lambda: [0, 0])
    for code in codes:
        days = daily_rain.get(code, {})
        has_yesterday = code in automatic or yesterday in days
        count += has_yesterday + (yesterday - 1 in days)
        source = found[source_of(code)]
        source[0] += has_yesterday
        source[1] += 1
    for provider, gauges in flow_gauges.items():
        have = len(flows.get(provider, set()))
        count += have
        found["river:" + provider] = [have, len(gauges)]
    return count, {source: (have, total) for source, (have, total) in found.items()}


def lacking(coverage: Coverage) -> set[str]:
    return {source for source, (have, total) in coverage.items() if have < ENOUGH * total}


def _load(directory: Path) -> dict[str, Any]:
    try:
        state = json.loads((directory / STATE).read_text())
    except (OSError, ValueError):
        return {}
    return state if isinstance(state, dict) else {}


def _save(directory: Path, state: dict[str, Any]) -> None:
    atomic_write_bytes(directory / STATE, json.dumps(state).encode("utf-8"))


def due(directory: Path, now: float) -> bool:
    if datetime.fromtimestamp(now, timezone.utc).hour not in HOURS:
        return False
    return now - (_load(directory).get("checkedAt") or 0) >= EVERY_S


def checked(directory: Path, now: float) -> None:
    _save(directory, {**_load(directory), "checkedAt": now})


def has_new(directory: Path, today: date, count: int) -> bool:
    """Whether there are more values than the published estimates of [today] read."""
    state = _load(directory)
    return state.get("day") != today.isoformat() or count > state.get("count", 0)


def published(directory: Path, today: date, count: int) -> None:
    _save(directory, {**_load(directory), "day": today.isoformat(), "count": count})


def log(directory: Path, now: float, run: str, coverage: Coverage) -> None:
    path = directory / ARRIVALS
    lines = path.read_text().splitlines() if path.exists() else []
    lines.append(json.dumps({"at": datetime.fromtimestamp(now, timezone.utc).isoformat(timespec="minutes"), "run": run,
                             "yesterday": {s: f"{have}/{total}" for s, (have, total) in sorted(coverage.items())}}))
    # The whole file is rewritten anyway (the oldest lines go): written aside and renamed over.
    atomic_write_bytes(path, ("\n".join(lines[-KEPT_LINES:]) + "\n").encode("utf-8"))
