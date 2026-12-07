"""Rain gauges of the Water Directorate of the Decentralized Administration of Crete (open data on
data.apdkritis.gov.gr, CC BY 4.0, no key; credit "Διεύθυνση Υδάτων Αποκεντρωμένης Διοίκησης
Κρήτης"): the 11 automatic meteorological stations, most of them since 2015.

* positions: the ArcGIS layer of ``geoportal.apdkritis.gov.gr`` (meteorological and hydrological
  stations, the ``data`` field is the dataset page of the station);
* values: one CSV per station and time step, linked from the dataset page and rewritten during the
  day. The half-hourly one is read here (~12 MB, up to the last hours; it accepts HTTP ranges, so
  the server can read its tail only).

The daily CSV of the portal is not used: its row dated D holds the rain of D-1 (sums of the
half-hours, checked on 2026-12-07) and arrives a day later.

A day is the calendar day of the stamps (Greek time), kept when [MIN_SLOTS] of its 48 half-hours
at least are there. The values are raw (the portal says so).

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<code>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_apd_crete.py
"""
from __future__ import annotations

import argparse
import csv
import io
import json
import re
import time
import urllib.parse
import urllib.request
from collections import defaultdict
from datetime import date, datetime
from pathlib import Path

from http_json import USER_AGENT, get_json

PORTAL = "https://data.apdkritis.gov.gr"
LAYER = ("https://geoportal.apdkritis.gov.gr/webgis/rest/services/ydata/"
         + urllib.parse.quote("Μετεωρολογικοί_Υδρολογικοί_Σταθμοί") + "/FeatureServer/0/query")
METEOROLOGICAL = "ΜΕΤΕΩΡΟΛΟΓΙΚΟΣ"
MIN_SLOTS = 44
# Anogeia really has days above 400 mm: only drop what no gauge can have measured.
MAX_SLOT_MM = 100.0
MAX_DAY_MM = 1000.0


def get_text(url: str, retries: int = 5, pause_s: float = 10.0) -> str:
    for attempt in range(retries):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=600) as response:
                return response.read().decode("utf-8-sig", errors="replace")
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {url[:140]}", flush=True)
        time.sleep(pause_s * (attempt + 1))
    raise RuntimeError(url[:300])


def half_hourly_file(dataset_url: str) -> str:
    """The CSV of half-hours linked from the dataset page of a station."""
    page = get_text(dataset_url)
    links = set(re.findall(r'href="(/sites/default/files/[^"]*hourly[^"]*\.csv)"', page))
    if len(links) != 1:
        raise RuntimeError(f"{len(links)} half-hourly files on {dataset_url}")
    return PORTAL + links.pop()


def parse_day(text: str) -> date | None:
    for pattern in ("%d-%m-%Y", "%d/%m/%Y"):
        try:
            return datetime.strptime(text, pattern).date()
        except ValueError:
            pass
    return None


def daily(url: str) -> dict[str, float]:
    rows = csv.reader(io.StringIO(get_text(url)))
    header = next(rows)
    columns = [i for i, name in enumerate(header)
               if ("Precip" in name or "Rain" in name) and "Duration" not in name]
    if len(columns) != 1:
        raise RuntimeError(f"rain column not found in {header} ({url})")
    column = columns[0]
    slots: dict[date, dict[str, float]] = defaultdict(dict)
    for row in rows:
        if len(row) <= column:
            continue
        day = parse_day(row[0])
        try:
            mm = float(row[column])
        except ValueError:  # "*": no value
            continue
        if day is not None and 0.0 <= mm <= MAX_SLOT_MM:
            slots[day][row[1]] = mm
    today = date.today()
    values = {day.isoformat(): round(sum(found.values()), 1)
              for day, found in slots.items() if day < today and len(found) >= MIN_SLOTS}
    return {day: mm for day, mm in values.items() if mm <= MAX_DAY_MM}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/apdkritis")
    parser.add_argument("--delay-s", type=float, default=2.0)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    layer = get_json(LAYER, {"where": "1=1", "outFields": "*", "outSR": 4326, "f": "json"}, timeout=120)
    sites = []
    for feature in layer["features"]:
        values, point = feature["attributes"], feature["geometry"]
        if values["type"] != METEOROLOGICAL or not values["data"].startswith(PORTAL):
            continue
        slug = values["data"].rstrip("/").rsplit("/", 1)[-1]
        sites.append({"code": slug.replace("meteorologika-dedomena-meteorologikoy-stathmoy-", ""),
                      "latitude": round(point["y"], 6), "longitude": round(point["x"], 6),
                      "altitude": None, "label": values["name"], "dataset": values["data"]})
    sites.sort(key=lambda site: site["code"])
    print(f"{len(sites)} meteorological stations", flush=True)
    for number, site in enumerate(sites, start=1):
        site["file"] = half_hourly_file(site["dataset"])
        target = out / "rain" / f"{site['code']}.json"
        if not target.exists():
            values = daily(site["file"])
            days = sorted(values)
            target.write_text(json.dumps({"code": site["code"], "dates": days, "mm": [values[d] for d in days]}))
            print(f"[{number}/{len(sites)}] {site['code']}: {len(days)} days "
                  f"({days[0] if days else '-'} to {days[-1] if days else '-'})", flush=True)
        time.sleep(args.delay_s)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
