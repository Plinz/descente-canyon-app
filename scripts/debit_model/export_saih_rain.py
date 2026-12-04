"""Writes ``modele_statistique/saih_rain.json``: the SAIH Ebro rain gauges the model reads (those in
the canyons' rain gauge lists of the runtime lookups), for the server (``dcserver/predictions/saih_rain.py``).

Per gauge (``SAIH_<station>``): its Open Data ``signal``, name and position, the last day of its
series here (``seriesEnd``: the server reads the following days itself) and its last
``RECENT_DAYS`` days of rain after the quality filter of ``meteoswiss.load_saih_series``
(``recent`` from epoch day ``recentStart``, mm, null when missing).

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
    parser.add_argument("--rain-cache", default="build/debit-model/meteofrance-cache/rain_stations_fr_ch_es.pkl")
    parser.add_argument("--saih-dir", default="build/debit-model/saih")
    parser.add_argument("--output", default="modele_statistique/saih_rain.json")
    args = parser.parse_args()

    cache = pd.read_pickle(args.rain_cache)
    used = sorted({code for stations in cache["nearby"].values() for code, _ in stations if code.startswith(W.SAIH_PREFIX)})
    sites = {W.SAIH_PREFIX + site["code"]: site for site in json.loads((Path(args.saih_dir) / "rain_sites.json").read_text())}
    stations = {}
    for code in used:
        site = sites[code]
        start, values = cache["series"][code]
        end = start + len(values) - 1
        recent = values[-RECENT_DAYS:]
        stations[code] = {
            "signal": site["signal"], "label": site["label"],
            "latitude": round(site["latitude"], 5), "longitude": round(site["longitude"], 5),
            "seriesEnd": F.from_epoch_day(int(end)).isoformat(),
            "recentStart": int(end - len(recent) + 1),
            "recent": [None if math.isnan(v) else round(float(v), 1) for v in recent],
        }
    payload = {"source": "SAIH Ebro (Confederación Hidrográfica del Ebro, loi 18/2015)", "stations": stations}
    Path(args.output).write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")))
    print(f"{len(stations)} SAIH rain gauges, {sum(1 for s in stations.values() if s['signal'])} with a signal, "
          f"{Path(args.output).stat().st_size / 1e3:.0f} kB")


if __name__ == "__main__":
    main()
