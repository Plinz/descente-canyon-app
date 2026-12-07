"""Rain gauges of the Cabildo de Tenerife (open data, CC BY, no key): REST API
``https://datos.tenerife.es/api/meteo/latest/`` (OpenAPI at ``openapi.json``).

* ``stations`` and ``stations/<id>/sensors``: the stations and their sensors (``sensor_alias =
  RAIN``);
* ``readings/summarized/station/<id>/year/<year>?idWeatherstationsensor=<sensor>``: one row per
  day of the year (``total``, mm; empty when there is no value), up to the day before;
  ``is_validated`` is false for the recent days;
* ``readings/station/<id>/sensor/<sensor>/from/<day>/to/<day>/<page>``: 10-minute values.

The API now and then leaves a connection hanging: short timeouts and several retries.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<station>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since again).
Credit "Cabildo de Tenerife".

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_tenerife.py
"""
from __future__ import annotations

import argparse
import json
import time
from datetime import date
from pathlib import Path

from http_json import get_json

API = "https://datos.tenerife.es/api/meteo/latest"
MAX_DAY_MM = 400.0


def daily(station: int, sensor: int, year: int) -> dict[str, float]:
    answer = get_json(f"{API}/readings/summarized/station/{station}/year/{year}",
                      {"idWeatherstationsensor": sensor}, retries=8, timeout=30, pause_s=3.0)
    values = {}
    today = date.today().isoformat()
    for found in (answer.get("summarized") or {}).get("sensors") or []:
        for row in found.get("dates") or []:
            total = row["values"][0].get("total") if row.get("values") else None
            if total in (None, "") or row["observation_date"] >= today:
                continue
            if 0.0 <= float(total) <= MAX_DAY_MM:
                values[row["observation_date"]] = round(float(total), 1)
    return values


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/tenerife")
    parser.add_argument("--start-year", type=int, default=2015)
    parser.add_argument("--delay-s", type=float, default=0.3)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    stations = [s for s in get_json(f"{API}/stations", retries=8, timeout=30, pause_s=3.0)["stations"]
                if not s.get("date_uninstall")]
    print(f"{len(stations)} stations in service", flush=True)
    sites = []
    for number, station in enumerate(stations, start=1):
        code = str(station["id_weatherstation"])
        detail = get_json(f"{API}/stations/{code}/sensors", retries=8, timeout=30, pause_s=3.0)["stations"][0]
        sensors = [s["id_weatherstationsensor"] for s in detail["sensors"] if s["sensor_alias"] == "RAIN"]
        if not sensors:
            continue
        target = out / "rain" / f"{code}.json"
        if not target.exists():
            first = max(args.start_year, int((station.get("date_install") or "2015")[:4]))
            values: dict[str, float] = {}
            for sensor in sorted(sensors):  # the sensor installed last wins
                for year in range(first, date.today().year + 1):
                    values.update(daily(int(code), sensor, year))
                    time.sleep(args.delay_s)
            days = sorted(values)
            target.write_text(json.dumps({"code": code, "dates": days, "mm": [values[d] for d in days]}))
        sites.append({"code": code, "latitude": float(station["latitude"]), "longitude": float(station["longitude"]),
                      "altitude": station.get("altitude"), "label": station["name"],
                      "municipality": station.get("municipality_name"), "sensors": sensors})
        if number % 10 == 0:
            print(f"[{number}/{len(stations)}] stations", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
