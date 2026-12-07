"""Writes the assets of the rain gauge networks the server reads itself, for the gauges the model
reads (those in the canyons' rain gauge lists of the runtime lookups):

* ``modele_statistique/saih_rain.json``: SAIH Ebro (``SAIH_<station>``, its Open Data ``signal``),
  read by ``dcserver/predictions/saih_rain.py``;
* ``modele_statistique/arpap_rain.json``: ARPA Piemonte (``ARPAP_<point>``, its real-time
  ``stationCode``), read by ``dcserver/predictions/arpap_rain.py``.

Per gauge: its key, name and position, the last day of its series here (``seriesEnd``: the server
reads the following days itself) and its last ``RECENT_DAYS`` days of rain after the quality filter
of ``meteoswiss.load_saih_series`` (``recent`` from epoch day ``recentStart``, mm, null when missing).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/export_saih_rain.py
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
    parser.add_argument("--rain-cache", default="build/debit-model/meteofrance-cache/rain_stations_fr_ch_es_it.pkl")
    parser.add_argument("--saih-dir", default="build/debit-model/saih")
    parser.add_argument("--output", default="modele_statistique/saih_rain.json")
    parser.add_argument("--arpap-dir", default=W.EXTRA_RAIN[W.ARPAP_PREFIX])
    parser.add_argument("--arpap-output", default="modele_statistique/arpap_rain.json")
    args = parser.parse_args()

    cache = pd.read_pickle(args.rain_cache)
    export(cache, W.SAIH_PREFIX, Path(args.saih_dir), "signal", Path(args.output),
           "SAIH Ebro (Confederación Hidrográfica del Ebro, loi 18/2015)")
    export(cache, W.ARPAP_PREFIX, Path(args.arpap_dir), "stationCode", Path(args.arpap_output),
           "ARPA Piemonte (données ouvertes)")


def export(cache: dict, prefix: str, sites_dir: Path, key: str, output: Path, source: str) -> None:
    used = sorted({code for stations in cache["nearby"].values() for code, _ in stations if code.startswith(prefix)})
    sites = {prefix + site["code"]: site for site in json.loads((sites_dir / "rain_sites.json").read_text())}
    stations = {}
    for code in used:
        site = sites[code]
        start, values = cache["series"][code]
        end = start + len(values) - 1
        recent = values[-RECENT_DAYS:]
        stations[code] = {
            key: site.get(key), "label": site["label"],
            "latitude": round(site["latitude"], 5), "longitude": round(site["longitude"], 5),
            "seriesEnd": F.from_epoch_day(int(end)).isoformat(),
            "recentStart": int(end - len(recent) + 1),
            "recent": [None if math.isnan(v) else round(float(v), 1) for v in recent],
        }
    output.write_text(json.dumps({"source": source, "stations": stations}, ensure_ascii=False, separators=(",", ":")))
    print(f"{output.name}: {len(stations)} gauges, {sum(1 for s in stations.values() if s[key])} with a {key}, "
          f"{output.stat().st_size / 1e3:.0f} kB")


if __name__ == "__main__":
    main()
