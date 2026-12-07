"""Basin areas reviewed by hand (``hand_station_areas.csv``, December 2026), for the gauges that
neither the provider nor ``gauge_areas.py`` could give one. Computed with ``gauge_areas_burned.py``
and checked against the neighbouring gauges and the tributaries above each one.

A row with ``areaKm2`` sets it (``areaSource: "dem-hand"``). A row without keeps the gauge out
(``areaSource: "none"``); ``topoKm2`` (relief only) and ``balanceKm2`` (mean flow divided by the
median runoff of the gauges within 30 km) are indications for karst springs, not used as areas.
"""
from __future__ import annotations

import csv
from pathlib import Path

TABLE = Path(__file__).with_name("hand_station_areas.csv")


def apply(sites: list[dict], network: str) -> list[dict]:
    with TABLE.open(newline="") as table:
        rows = {row["code"]: row for row in csv.DictReader(table) if row["network"] == network}
    for site in sites:
        row = rows.get(str(site["code"]))
        if row:
            area = float(row["areaKm2"]) if row["areaKm2"] else None
            site.update(areaKm2=area, areaSource="dem-hand" if area else "none")
    return sites
