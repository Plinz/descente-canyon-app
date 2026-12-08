"""The rain gauge networks the server reads, one module each (found by itself: a new network is a
new file here and its test, nothing else to edit).

A module gives:

* ``PREFIX``: of the network's gauge codes (``meteoswiss._NETWORKS`` in the training), e.g.
  ``"ARPAP_"``; its asset is ``modele_statistique/<prefix in lower case>rain.json``
  (``scripts/debit_model/export_rain_networks.py``): per gauge the fields of the training's
  ``rain_sites.json`` (name, position, whatever the reader needs to ask for it), ``seriesEnd`` and
  the last days;
* ``ZONE``: the time zone of its days; ``DAY_OFFSET_HOURS`` (0 when not given): day d runs from d
  at that hour to d + 1 at that hour;
* ``SAMPLES_PER_DAY`` (24 when not given), only used for [Sample]s;
* ``read(ctx: Read)``: yields [Day]s and [Sample]s. An exception stops the network for this run and
  is reported; what was yielded before it is kept.

The days must be the ones of the training's fetch script (``scripts/debit_model/fetch_*.py``): same
definition of the day, same variable, same unit (mm). The store (``rain_store.py``) keeps them, adds
the samples up, and applies the rule on extreme days (``rain_limits.py``).
"""
from __future__ import annotations

import importlib
import pkgutil
from dataclasses import dataclass, field
from types import ModuleType
from typing import NamedTuple

from ..net import Net


class Day(NamedTuple):
    """The rain of one day (epoch day). A provisional value never replaces a final one."""

    code: str
    day: int
    mm: float
    final: bool = True


class Sample(NamedTuple):
    """The rain of one period (an hour, 10 minutes) ending at ``end`` (epoch seconds): for feeds that
    keep only the last hours. The store adds them up into provisional days once at least 22 of every
    24 periods of a day are there."""

    code: str
    end: int
    mm: float


@dataclass
class Read:
    net: Net
    # The gauges of the asset: code -> its entry.
    stations: dict[str, dict]
    # The epoch days wanted: [first_day, today), ``today`` in the network's zone.
    first_day: int
    today: int
    errors: list[str] = field(default_factory=list)
    # Epoch day -> the gauges already kept for it: a reader whose answers are heavy asks only the rest.
    kept: dict[int, set[str]] = field(default_factory=dict)


def readers() -> dict[str, ModuleType]:
    """Prefix -> module, for every module of this package."""
    found = {}
    for info in pkgutil.iter_modules(__path__):
        module = importlib.import_module(f"{__name__}.{info.name}")
        found[module.PREFIX] = module
    return found
