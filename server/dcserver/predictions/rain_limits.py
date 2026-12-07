"""The days of extreme rain of a gauge, same rule as the training (``meteoswiss._saih_quality``).

A day above [SUSPECT_DAY_MM] is mostly a sensor fault, but storms do reach it: kept when one of the
[CONFIRM_NEIGHBORS] closest gauges of the network measured [CONFIRM_MM] that day, the day before or
after. The networks store every day up to [MAX_DAY_MM] and apply this when reading, so that a
neighbour read later still confirms a day.
"""
from __future__ import annotations

import math
from typing import Callable

SUSPECT_DAY_MM = 400.0
CONFIRM_MM = 120.0
CONFIRM_NEIGHBORS = 5
MAX_DAY_MM = 1000.0


def closest(stations: dict[str, dict], code: str) -> list[str]:
    here = stations[code]
    scale = math.cos(math.radians(here["latitude"]))

    def distance(other: str) -> float:
        there = stations[other]
        return math.hypot(there["latitude"] - here["latitude"], (there["longitude"] - here["longitude"]) * scale)

    return sorted((c for c in stations if c != code), key=distance)[:CONFIRM_NEIGHBORS]


def confirmed(stations: dict[str, dict], code: str, values: dict[int, float],
              read: Callable[[str], dict[int, float]]) -> dict[int, float]:
    """[values] ({day: mm}) of the gauge [code] without the extreme days that no neighbour confirms;
    [read] gives a neighbour's days."""
    suspects = [day for day, mm in values.items() if mm > SUSPECT_DAY_MM]
    if not suspects:
        return values
    around = [read(neighbour) for neighbour in closest(stations, code)]
    rejected = {day for day in suspects
                if not any(other.get(d, 0.0) >= CONFIRM_MM for other in around for d in (day - 1, day, day + 1))}
    return {day: mm for day, mm in values.items() if day not in rejected}
