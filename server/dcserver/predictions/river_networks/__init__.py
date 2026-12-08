"""River gauge networks read by their own module, found by itself (a new network is a new file here
and its test). Hub'Eau, SAIH Ebro, BAFU and ACA, older, are called by ``river_gauges.py``.

A module gives:

* ``PROVIDER``: the ``provider`` of its gauges in ``modele_statistique/river_gauges.json``
  (``scripts/debit_model/export_river_gauges.py``: per gauge the fields of the training's
  ``sites.json`` and, when there is one, of ``server.json``);
* ``refresh(store: RiverGauges, net: Net, now: float) -> dict``: reads the days from
  ``store.start_days(store.stations_of(PROVIDER), PROVIDER)`` and writes them in m³/s with
  ``store.put_daily`` (published daily means) or ``store.put_provisional_daily`` (means computed
  here), and the latest value with ``store.put_latest`` when the network is near real time. Returns
  its part of the run's report.

The days and the values must be those of the training's fetch script (daily mean, m³/s, same day).
"""
from __future__ import annotations

import importlib
import pkgutil
from types import ModuleType


def readers() -> dict[str, ModuleType]:
    """Provider -> module, for every module of this package."""
    found = {}
    for info in pkgutil.iter_modules(__path__):
        module = importlib.import_module(f"{__name__}.{info.name}")
        found[module.PROVIDER] = module
    return found
