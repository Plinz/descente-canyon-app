"""River gauges of ARPA Lombardia (open data on dati.lombardia.it, Socrata, no key, IODL 2.0).

* ``nf78-nj6b``: the sensors (``tipologia = Portata fiume``, 35 in December 2026), positions;
* discharge (``valore``, m³/s, solar time UTC+1, stamped at the end of the interval) in three
  validated datasets, ``3iu8-z7xf`` (up to 2010, 30-minute values), ``rdbp-83r6`` (2011-2020) and
  ``ujnt-2rtf`` (2021 to 2025), and the real-time one, ``647i-nhxk`` (``stato = VA``; it holds these
  sensors from 2026-05-08 to the current hour: 2026-01-01 to 2026-05-07 is in no open dataset);
* that gap: CSV files sent by e-mail by ARPA's request form (daily means, unvalidated; see
  ``docs/demandes-donnees-2026-12.md``), unzipped under ``<output-dir>/export/``. They only fill the
  days missing from a series; ``--exports-only`` adds them without downloading anything.

Daily means are computed by the API over the good and estimated quality codes ([GOOD_STATES],
file "codici_qualità.csv" of the datasets), kept when the day has [MIN_SHARE] of the usual number
of values of its year.

The registry names no river: the nearest named OpenStreetMap river (else stream) within
[RIVER_RADIUS_M] is taken from ``--waterways``, extracted once from the Geofabrik Italy PBF::

    OSM_CONFIG_FILE=scripts/debit_model/osm_waterways.ini ogr2ogr -f GPKG \\
        build/debit-model/lomq/lombardy-waterways.gpkg build/debit-model/osm-rivers/pbf/italy-latest.osm.pbf lines \\
        -spat 8.3 44.6 11.6 46.7 -where "waterway IN ('river','stream')" -nln waterways -lco SPATIAL_INDEX=NO -gt 200000

Outputs (``--output-dir``): ``sites.json`` (code, position, label, river, areaKm2) and
``series/<code>.json`` (same format as ``fetch_hubeau.py``: dates and litres per second).
The ARPA gives no basin area: ``hand_areas.py`` sets the reviewed ones, ``gauge_areas.py --fill``
computes the others afterwards. Resumable.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_lomq.py
    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/gauge_areas.py \\
        --sites build/debit-model/lomq/sites.json --work-dir build/debit-model/gauge-areas/lombardy \\
        --output build/debit-model/lomq/dem-areas.json --fill --series-dir build/debit-model/lomq/series
"""
from __future__ import annotations

import argparse
import csv
import json
import math
import sqlite3
import time
from collections import Counter
from datetime import date
from pathlib import Path

import numpy as np

import hand_areas
from http_json import get_json
from osm_waterways import _wkb_line

API = "https://www.dati.lombardia.it/resource"
SENSORS = "nf78-nj6b"
# Oldest first: a later dataset overwrites the days an earlier one also has.
HISTORY = ["3iu8-z7xf", "rdbp-83r6", "ujnt-2rtf"]
REALTIME = "647i-nhxk"
# Measured, computed, validated, dry bed, estimated or interpolated; left out: out of range, rough
# or unreliable estimates, "to check", missing, anomalous, no rating curve.
GOOD_STATES = ["1", "2", "3", "5", "6", "7", "26", "70", "76", "77", "78", "82", "149", "150", "179"]
MIN_SHARE = 0.75
RIVER_RADIUS_M = 300.0


def daily(dataset: str, sensor: str, start: str) -> dict[str, float]:
    states = ["VA"] if dataset == REALTIME else GOOD_STATES
    quoted = ",".join(f"'{s}'" for s in states)
    rows = get_json(f"{API}/{dataset}.json", {
        "$select": "date_trunc_ymd(data) AS day, avg(valore) AS q, count(*) AS n",
        "$where": f"idsensore = '{sensor}' AND stato in ({quoted}) AND valore >= 0 AND data >= '{start}T00:00:00'",
        "$group": "day", "$order": "day", "$limit": 50000,
    }, timeout=600, pause_s=30.0)
    usual: dict[str, int] = {}
    for year in {row["day"][:4] for row in rows}:
        usual[year] = Counter(int(r["n"]) for r in rows if r["day"][:4] == year).most_common(1)[0][0]
    today = date.today().isoformat()
    return {row["day"][:10]: float(row["q"]) for row in rows
            if row["day"][:10] < today and int(row["n"]) >= max(18, MIN_SHARE * usual[row["day"][:4]])}


def river_names(gpkg: Path, sites: list[dict]) -> dict[str, str]:
    """Name of the nearest named river (else stream) within [RIVER_RADIUS_M] of each site."""
    best: dict[str, tuple[bool, float, str]] = {}
    connection = sqlite3.connect(gpkg)
    for blob, name, waterway in connection.execute("SELECT geom, name, waterway FROM waterways WHERE name IS NOT NULL"):
        line = None if blob is None else _wkb_line(blob)
        if line is None or len(line) < 2:
            continue
        low, high = line.min(axis=0), line.max(axis=0)
        for site in sites:
            lon, lat = site["longitude"], site["latitude"]
            if not (low[0] - 0.01 < lon < high[0] + 0.01 and low[1] - 0.01 < lat < high[1] + 0.01):
                continue
            scale = np.array([111_320.0 * math.cos(math.radians(lat)), 110_574.0])
            xy = (line - [lon, lat]) * scale
            a, d = xy[:-1], np.diff(xy, axis=0)
            t = np.clip(-(a * d).sum(axis=1) / np.maximum((d * d).sum(axis=1), 1e-9), 0.0, 1.0)
            distance = float(np.hypot(*(a + d * t[:, None]).T).min())
            if distance <= RIVER_RADIUS_M:
                candidate = (waterway != "river", distance, name)
                if site["code"] not in best or candidate < best[site["code"]]:
                    best[site["code"]] = candidate
    return {code: value[2] for code, value in best.items()}


def add_exports(out: Path) -> None:
    """Days of the request form's files (``Id Sensore, Data-Ora, Valore Medio Giornaliero, …``, -999
    when missing) that a series does not have yet."""
    found: dict[str, dict[str, float]] = {}
    for path in sorted((out / "export").rglob("*.csv")):
        with path.open(encoding="utf-8-sig", newline="") as handle:
            for row in list(csv.reader(handle))[1:]:
                value = float(row[2])
                if value >= 0:
                    found.setdefault(row[0], {})[row[1][:10].replace("/", "-")] = value * 1000.0
    for code, days in found.items():
        target = out / "series" / f"{code}.json"
        if not target.exists():
            continue
        series = json.loads(target.read_text())
        values = dict(zip(series["dates"], series["q"]))
        new = {day: round(q, 1) for day, q in days.items() if day not in values}
        if new:
            values.update(new)
            ordered = sorted(values)
            target.write_text(json.dumps({"code_site": code, "dates": ordered, "q": [values[d] for d in ordered]}))
        print(f"export {code}: {len(new)} days added", flush=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/lomq")
    parser.add_argument("--waterways", default="build/debit-model/lomq/lombardy-waterways.gpkg")
    parser.add_argument("--start", default="2000-01-01")
    parser.add_argument("--delay-s", type=float, default=0.5)
    parser.add_argument("--exports-only", action="store_true", help="only add the export/ files to the series")
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "series").mkdir(parents=True, exist_ok=True)
    if args.exports_only:
        add_exports(out)
        return

    sensors = get_json(f"{API}/{SENSORS}.json", {"tipologia": "Portata fiume", "$limit": 5000})
    (out / "stations-raw.json").write_text(json.dumps(sensors, ensure_ascii=False))
    found = [s for s in sensors if s.get("lat") and s.get("lng")]
    print(f"{len(found)} discharge sensors", flush=True)
    sites = []
    for number, s in enumerate(found, start=1):
        code = s["idsensore"]
        target = out / "series" / f"{code}.json"
        if not target.exists():
            values: dict[str, float] = {}
            for dataset in [*HISTORY, REALTIME]:
                values.update(daily(dataset, code, args.start))
                time.sleep(args.delay_s)
            days = sorted(values)
            target.write_text(json.dumps({"code_site": code, "dates": days, "q": [round(values[d] * 1000.0, 1) for d in days]}))
        if json.loads(target.read_text())["dates"]:
            sites.append({"code": code, "latitude": float(s["lat"]), "longitude": float(s["lng"]), "label": s["nomestazione"],
                          "river": None, "station": s["idstazione"], "province": s.get("provincia"), "areaKm2": None})
        print(f"[{number}/{len(found)}] {code}", flush=True)
    add_exports(out)
    rivers = river_names(Path(args.waterways), sites)
    for site in sites:
        site["river"] = rivers.get(site["code"])
        if site["river"]:
            site["label"] = f"{site['river']} - {site['label']}"
    hand_areas.apply(sites, "lomq")
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} river gauges with a discharge series, {len(rivers)} with a river name", flush=True)


if __name__ == "__main__":
    main()
