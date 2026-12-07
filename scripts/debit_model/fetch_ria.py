"""Rain gauges of the Red de Información Agroclimática de Andalucía (RIA, IFAPA, Junta de
Andalucía), no key: REST service ``https://www.juntadeandalucia.es/agriculturaypesca/ifapa/riaws/``.

* ``estaciones``: the stations (code unique within a province only), coordinates as
  degrees-minutes-seconds strings. The ones under greenhouses (``bajoplastico``) measure no rain
  and are left out;
* ``datosdiarios/forceEt0/<province>/<station>/<from>/<to>``: one row per day (``precipitacion``,
  mm), years in one answer, up to the day before (new days around 09:30 local time).

Licence: the open data portal of the Junta lists the service ("Estaciones agroclimáticas de
Andalucía") under CC BY 4.0; older station lists and exports of the same network are listed under
CC BY-NC 4.0. Credit "IFAPA, Junta de Andalucía".

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<province>-<station>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since
again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_ria.py
"""
from __future__ import annotations

import argparse
import json
import re
import time
from datetime import date, timedelta
from pathlib import Path

from http_json import get_json

API = "https://www.juntadeandalucia.es/agriculturaypesca/ifapa/riaws"
MAX_DAY_MM = 400.0


def degrees(text: str) -> float:
    """"375951000N" = 37° 59' 51.000" north."""
    found = re.fullmatch(r"(\d+?)(\d\d)(\d\d)(\d{3})([NSEW])", text)
    if found is None:
        raise ValueError(f"coordinate {text!r}")
    whole, minutes, seconds, thousandths, side = found.groups()
    value = int(whole) + int(minutes) / 60 + (int(seconds) + int(thousandths) / 1000) / 3600
    return round(-value if side in "SW" else value, 6)


def daily(province: int, station: str, start: str, end: str) -> dict[str, float]:
    rows = get_json(f"{API}/datosdiarios/forceEt0/{province}/{station}/{start}/{end}", timeout=300)
    return {row["fecha"]: round(float(row["precipitacion"]), 1) for row in rows
            if row.get("precipitacion") is not None and 0.0 <= row["precipitacion"] <= MAX_DAY_MM}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/ria")
    parser.add_argument("--start", default="2005-01-01")
    parser.add_argument("--delay-s", type=float, default=1.0)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    sites = [{"code": f"{s['provincia']['id']}-{s['codigoEstacion']}", "latitude": degrees(s["latitud"]),
              "longitude": degrees(s["longitud"]), "altitude": s.get("altitud"), "label": s["nombre"],
              "province": s["provincia"]["nombre"]}
             for s in get_json(f"{API}/estaciones") if s.get("activa") and not s.get("bajoplastico")]
    print(f"{len(sites)} active stations", flush=True)
    yesterday = (date.today() - timedelta(days=1)).isoformat()
    for number, site in enumerate(sites, start=1):
        target = out / "rain" / f"{site['code']}.json"
        if not target.exists():
            province, station = site["code"].split("-", 1)
            values = daily(int(province), station, args.start, yesterday)
            days = sorted(values)
            target.write_text(json.dumps({"code": site["code"], "dates": days, "mm": [values[d] for d in days]}))
            time.sleep(args.delay_s)
        if number % 25 == 0:
            print(f"[{number}/{len(sites)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
