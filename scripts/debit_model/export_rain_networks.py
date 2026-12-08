"""Writes the assets of the rain gauge networks the server reads itself, for the gauges the model
reads (those in the canyons' rain gauge lists of the runtime lookups):

* ``modele_statistique/saih_rain.json``: SAIH Ebro (``SAIH_<station>``), read by
  ``dcserver/predictions/saih_rain.py``;
* ``modele_statistique/<prefix>rain.json`` (``arpap_rain.json``, ``xema_rain.json``...): every
  network of ``meteoswiss.EXTRA_RAIN``, read by its module of ``dcserver/predictions/rain_networks``.

Per gauge: every field of the network's ``rain_sites.json`` (name, position, what the reader asks
for it), the last day of its series here (``seriesEnd``: the server reads the following days itself)
and its last ``RECENT_DAYS`` days of rain after the quality filter (``recent`` from epoch day
``recentStart``, mm, null when missing).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/export_rain_networks.py \\
        --rain-cache build/debit-model/meteofrance-cache/rain_stations_v14e.pkl
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import pandas as pd

import features as F
import meteoswiss as W

RECENT_DAYS = 60


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--rain-cache", required=True)
    parser.add_argument("--saih-dir", default="build/debit-model/saih")
    parser.add_argument("--output-dir", default="modele_statistique")
    args = parser.parse_args()

    cache = pd.read_pickle(args.rain_cache)
    networks = {W.SAIH_PREFIX: Path(args.saih_dir), **{prefix: Path(folder) for prefix, folder in W.EXTRA_RAIN.items()}}
    for prefix, sites_dir in networks.items():
        export(cache, prefix, sites_dir, Path(args.output_dir) / f"{prefix.lower()}rain.json")


def export(cache: dict, prefix: str, sites_dir: Path, output: Path) -> None:
    used = sorted({code for stations in cache["nearby"].values() for code, _ in stations if code.startswith(prefix)})
    if not used:
        print(f"{output.name}: no gauge used")
        return
    sites = {prefix + str(site["code"]): site for site in json.loads((sites_dir / "rain_sites.json").read_text())}
    stations = {}
    for code in used:
        site = sites[code]
        start, values = cache["series"][code]
        end = start + len(values) - 1
        recent = values[-RECENT_DAYS:]
        stations[code] = {
            **{key: value for key, value in site.items() if key != "code"},
            "latitude": round(site["latitude"], 5), "longitude": round(site["longitude"], 5),
            "seriesEnd": F.from_epoch_day(int(end)).isoformat(),
            "recentStart": int(end - len(recent) + 1),
            "recent": [None if math.isnan(v) else round(float(v), 1) for v in recent],
        }
    output.write_text(json.dumps({"stations": stations}, ensure_ascii=False, separators=(",", ":")))
    print(f"{output.name}: {len(stations)} gauges, {output.stat().st_size / 1e3:.0f} kB")


if __name__ == "__main__":
    main()
