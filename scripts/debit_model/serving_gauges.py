"""Rain gauges that only serve estimates: for the canyons the model learned without any gauge, in
countries whose networks give no history to train on (or too little to matter).

The model reads gauge values the same way everywhere, and a gauge counts only with its days there
(``meteofrance.features_for``), so a new one never passes missing days off as dry ones. Checked in
December 2026 by hiding a covered region's gauges from the training (see
``docs/debit-prediction-model.md``).

Writes, in ``modele_statistique/``:

* ``serving_rain_gauges.json``: canyon -> its nearest gauges, read by the server for a canyon
  without gauges in the lookups (``dcserver/predictions/model.py``); the model's own files do not
  change, and a canyon the next training gives gauges to drops out of this list;
* ``mh_rain.json``, ``ipma_rain.json``, ``dwd_rain.json``: those gauges, for their readers of
  ``dcserver/predictions/rain_networks``.

Run again after the canyons or the model's lookups change (the targets are those of
``build_dataset.py``)::

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/serving_gauges.py
"""
from __future__ import annotations

import argparse
import json
import math
import re
import urllib.parse
import urllib.request
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

import build_dataset as B
import neighbors as N
import runtime_inputs as RI

RADIUS_KM = 25.0
# The features read the 8 nearest with values: a few more stand in for the silent ones.
KEPT_GAUGES = 10
METEOHUB = "https://meteohub.agenziaitaliameteo.it/api/observations"
METEOHUB_NETWORKS = ("dpcn-calabria", "dpcn-campania", "dpcn-lazio", "dpcn-marche", "dpcn-molise", "dpcn-sicilia",
                     "dpcn-umbria", "sir-toscana")
IPMA = "https://api.ipma.pt/open-data/observation/meteorology/stations/"
DWD = "https://opendata.dwd.de/climate_environment/CDC/observations_germany/climate/daily/more_precip/recent/"
# How many days before the export the server starts to read: what each source can still give.
HISTORY_DAYS = {"MH_": 9, "IPMA_": 2, "DWD_": 45}
COUNTRY = {"MH_": "Italie", "IPMA_": "Portugal", "DWD_": "Allemagne"}


def _get(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": "descente-canyon-debit-model"})
    with urllib.request.urlopen(request, timeout=300) as response:
        return response.read()


def meteohub_stations(today: date) -> dict[str, dict]:
    day = today - timedelta(days=1)
    found = {}
    for network in METEOHUB_NETWORKS:
        query = {"q": f"reftime: >={day} 12:00,<={day} 12:59;product:B13011;license:CCBY_COMPLIANT", "networks": network}
        answer = json.loads(_get(f"{METEOHUB}?{urllib.parse.urlencode(query)}"))
        for entry in answer["data"]:
            position = entry["stat"]
            name = next((d["val"] for d in position.get("details") or [] if d["var"] == "B01019"), network)
            code = f"MH_{network}_{round(position['lat'] * 1e5)}_{round(position['lon'] * 1e5)}"
            found[code] = {"label": name, "network": network, "latitude": position["lat"], "longitude": position["lon"]}
        print(f"MeteoHub {network}: {len(answer['data'])} gauges", flush=True)
    return found


def ipma_stations(today: date) -> dict[str, dict]:
    measuring = {station for hour in json.loads(_get(IPMA + "observations.json")).values()
                 for station, values in hour.items()
                 if values and values.get("precAcumulada") is not None and values["precAcumulada"] >= 0}
    found = {}
    for feature in json.loads(_get(IPMA + "stations.json")):
        station = str(feature["properties"]["idEstacao"])
        if station in measuring:
            longitude, latitude = feature["geometry"]["coordinates"]
            found[f"IPMA_{station}"] = {"label": feature["properties"]["localEstacao"], "latitude": latitude, "longitude": longitude}
    print(f"IPMA: {len(found)} gauges", flush=True)
    return found


def dwd_stations(today: date) -> dict[str, dict]:
    recent = (today - timedelta(days=7)).strftime("%Y%m%d")
    found = {}
    # Some stations of the description have no file.
    with_file = set(re.findall(r"tageswerte_RR_(\d+)_akt\.zip", _get(DWD).decode("latin-1")))
    for line in _get(DWD + "RR_Tageswerte_Beschreibung_Stationen.txt").decode("latin-1").splitlines()[2:]:
        cells = line.split()
        if len(cells) > 6 and cells[2] >= recent and cells[0] in with_file:
            found[f"DWD_{cells[0]}"] = {"label": line[61:101].strip(), "latitude": float(cells[4]), "longitude": float(cells[5])}
    print(f"DWD: {len(found)} gauges", flush=True)
    return found


SOURCES = {"MH_": meteohub_stations, "IPMA_": ipma_stations, "DWD_": dwd_stations}


def distance_km(a: tuple[float, float], b: tuple[float, float]) -> float:
    lat = math.radians((a[0] + b[0]) / 2.0)
    return 111.2 * math.hypot(a[0] - b[0], (a[1] - b[1]) * math.cos(lat))


def choose(canyons: dict[int, tuple[float, float]], stations: dict[str, dict]) -> dict[int, list[list]]:
    """Canyon -> its [KEPT_GAUGES] nearest gauges within [RADIUS_KM], ``[code, km]``."""
    chosen = {}
    for canyon_id, point in sorted(canyons.items()):
        near = sorted((distance_km(point, (s["latitude"], s["longitude"])), code) for code, s in stations.items()
                      if abs(s["latitude"] - point[0]) < 0.5)
        kept = [[code, round(km, 2)] for km, code in near if km <= RADIUS_KM][:KEPT_GAUGES]
        if kept:
            chosen[canyon_id] = kept
    return chosen


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--canyons", default=B.DEFAULT_CANYONS)
    parser.add_argument("--geo-points", default="offline-data/full/room-import/geo_points.json")
    parser.add_argument("--targets", default=B.DEFAULT_TARGETS)
    parser.add_argument("--assets", default="modele_statistique", help="where the lookups are read and the files written")
    args = parser.parse_args()

    assets = Path(args.assets)
    lookups = json.loads((assets / "runtime_feature_lookups.json").read_text(encoding="utf-8"))
    countries = {int(row["id"]): row.get("pays") or "" for row in json.loads(Path(args.canyons).read_text(encoding="utf-8"))}
    points = N.canyon_points(Path(args.geo_points), Path(args.targets))
    bare = {c: p for c, p in points.items() if c in countries and not RI.rain_inputs(lookups, c)}
    today = datetime.now(timezone.utc).date()

    canyons: dict[int, list[list]] = {}
    for prefix, source in SOURCES.items():
        stations = source(today)
        chosen = choose({c: p for c, p in bare.items() if COUNTRY[prefix] in countries[c]}, stations)
        canyons.update(chosen)
        used = sorted({code for gauges in chosen.values() for code, _ in gauges})
        end = (today - timedelta(days=HISTORY_DAYS[prefix])).isoformat()
        asset = {"stations": {code: {**stations[code], "latitude": round(stations[code]["latitude"], 5),
                                     "longitude": round(stations[code]["longitude"], 5), "seriesEnd": end} for code in used}}
        (assets / f"{prefix.lower()}rain.json").write_text(json.dumps(asset, ensure_ascii=False, separators=(",", ":")))
        print(f"{prefix.rstrip('_')}: {len(chosen)} canyons, {len(used)} gauges", flush=True)
    (assets / "serving_rain_gauges.json").write_text(
        json.dumps({"canyons": {str(c): g for c, g in sorted(canyons.items())}}, separators=(",", ":")))
    print(f"{len(canyons)} canyons served", flush=True)


if __name__ == "__main__":
    main()
