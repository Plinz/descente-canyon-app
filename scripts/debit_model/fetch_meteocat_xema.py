"""Rain gauges of the Meteocat XEMA network (Catalonia), open data on
analisi.transparenciacatalunya.cat (Socrata, no key).

* ``yqwd-vj5e``: the stations (positions, ``nom_estat_ema = Operativa`` for the ones in service);
* ``7bvh-jvq2``: daily values since 1988, up to two days ago; variable 1300 is the rain of the UTC
  day (00-24 UT), 1301 the one from 08 UT to 08 UT (``--variable``);
* ``nzvn-apee``: half-hourly values up to the last hour (variable 35), what the server would read.

Only the stations in service with rain in the half-hourly feed over the last days are kept. The day
is the UTC day (variable 1300), dates as published.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<code>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_meteocat_xema.py
"""
from __future__ import annotations

import argparse
import json
import time
from datetime import date, timedelta
from pathlib import Path

from http_json import get_json

API = "https://analisi.transparenciacatalunya.cat/resource"
STATIONS = "yqwd-vj5e"
DAILY = "7bvh-jvq2"
HALF_HOURLY = "nzvn-apee"
DAILY_VARIABLE = "1300"
LIVE_VARIABLE = "35"
LIVE_DAYS = 3
MAX_DAY_MM = 1000.0


def live_stations() -> set[str]:
    since = (date.today() - timedelta(days=LIVE_DAYS)).isoformat()
    rows = get_json(f"{API}/{HALF_HOURLY}.json", {
        "$select": "codi_estacio, count(*) AS n",
        "$where": f"codi_variable = '{LIVE_VARIABLE}' AND data_lectura >= '{since}T00:00:00'",
        "$group": "codi_estacio", "$limit": 5000,
    }, timeout=600, pause_s=30.0)
    return {row["codi_estacio"] for row in rows}


def daily(station: str, variable: str, start: str) -> dict[str, float]:
    rows = get_json(f"{API}/{DAILY}.json", {
        "$select": "data_lectura, valor, estat",
        "$where": f"codi_estacio = '{station}' AND codi_variable = '{variable}' AND data_lectura >= '{start}T00:00:00'",
        "$order": "data_lectura", "$limit": 50000,
    }, timeout=600, pause_s=30.0)
    values: dict[str, float] = {}
    for row in rows:
        # Some days of June 2025 are there twice, one row without a state: the first valid one stays.
        if row.get("estat") == "No representatiu" or row.get("valor") is None:
            continue
        mm = float(row["valor"])
        day = row["data_lectura"][:10]
        if 0.0 <= mm <= MAX_DAY_MM and (day not in values or row.get("estat")):
            values[day] = round(mm, 1)
    return values


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/xema")
    parser.add_argument("--start", default="2005-01-01")
    parser.add_argument("--variable", default=DAILY_VARIABLE)
    parser.add_argument("--delay-s", type=float, default=0.5)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    stations = get_json(f"{API}/{STATIONS}.json", {"$limit": 5000})
    live = live_stations()
    sites = [{"code": s["codi_estacio"], "latitude": float(s["latitud"]), "longitude": float(s["longitud"]),
              "altitude": float(s["altitud"]) if s.get("altitud") else None, "label": s["nom_estacio"],
              "province": s.get("nom_provincia")}
             for s in sorted(stations, key=lambda s: s["codi_estacio"])
             if s.get("nom_estat_ema") == "Operativa" and s["codi_estacio"] in live]
    print(f"{len(sites)} rain gauges in real time ({len(live)} in the half-hourly feed, "
          f"{len(stations)} stations)", flush=True)
    for number, site in enumerate(sites, start=1):
        target = out / "rain" / f"{site['code']}.json"
        if not target.exists():
            values = daily(site["code"], args.variable, args.start)
            days = sorted(values)
            target.write_text(json.dumps({"code": site["code"], "dates": days, "mm": [values[d] for d in days]}))
            time.sleep(args.delay_s)
        if number % 25 == 0:
            print(f"[{number}/{len(sites)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
