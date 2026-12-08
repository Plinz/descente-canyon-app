"""Rain gauges of ARPA Lombardia (open data on dati.lombardia.it, Socrata, no key).

* ``nf78-nj6b``: the sensors (``tipologia = Precipitazione``, ``storico = N`` for the ones in
  service: 254 in December 2026), positions;
* rain (``valore``, mm; ``stato = VA`` validated or provisional) in four datasets: ``e7r2-7m84``
  (1987-2010, hourly), then 10-minute values in ``2kar-pnuk`` (2011-2020), ``pstb-pga6`` (2021 to early 2026) and ``647i-nhxk`` (from
  2023-05-30 to the current hour, also what the server would read).

The daily rain of a gauge is summed by the API (``date_trunc_ymd`` of the stamp: the slot stamped
00:00, the last 10 minutes of the day before, falls into the next day), kept when
[MIN_SLOTS] of the 144 slots at least are there; the later dataset wins where they overlap.
Stamps are in solar time (UTC+1 all year, to check): a day starts at 01:00 local time in summer.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<sensor>.json`` (dates, mm). Resumable.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_arpa_lombardia.py
"""
from __future__ import annotations

import argparse
import json
import time
from pathlib import Path

from http_json import get_json

API = "https://www.dati.lombardia.it/resource"
SENSORS = "nf78-nj6b"
# Oldest first: a later dataset overwrites the days an earlier one also has.
DATASETS = ["e7r2-7m84", "2kar-pnuk", "pstb-pga6", "647i-nhxk"]
MIN_SLOTS = 132
# The oldest dataset is hourly: a day of it holds 24 values at most.
HOURLY_DATASET = "e7r2-7m84"
MIN_HOURS = 22
FIRST_DAY = "2004-01-01"
# Real days above 400 mm happen: only drop what no gauge can have measured (the rest is checked
# against the neighbours, ``meteoswiss._saih_quality``).
MAX_DAY_MM = 1000.0


def complete(dataset: str, slots: int) -> bool:
    if dataset == HOURLY_DATASET and slots <= 24:
        return slots >= MIN_HOURS
    return slots >= MIN_SLOTS


def daily(dataset: str, sensor: str) -> dict[str, float]:
    rows = get_json(f"{API}/{dataset}.json", {
        "$select": "date_trunc_ymd(data) AS day, sum(valore) AS mm, count(*) AS n",
        "$where": f"idsensore = '{sensor}' AND stato = 'VA' AND valore >= 0 AND data >= '{FIRST_DAY}T00:00:00'",
        "$group": "day", "$order": "day", "$limit": 50000,
    }, timeout=600, pause_s=30.0)
    return {row["day"][:10]: round(float(row["mm"]), 1) for row in rows
            if complete(dataset, int(row["n"])) and float(row["mm"]) <= MAX_DAY_MM}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/arpalom")
    parser.add_argument("--delay-s", type=float, default=0.5)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    sensors = get_json(f"{API}/{SENSORS}.json", {"tipologia": "Precipitazione", "storico": "N", "$limit": 5000})
    sites = [{"code": s["idsensore"], "latitude": float(s["lat"]), "longitude": float(s["lng"]),
              "altitude": float(s["quota"]) if s.get("quota") else None, "label": s["nomestazione"],
              "station": s["idstazione"], "province": s.get("provincia")}
             for s in sensors if s.get("lat") and s.get("lng")]
    print(f"{len(sites)} rain gauges in service", flush=True)
    for number, site in enumerate(sites, start=1):
        target = out / "rain" / f"{site['code']}.json"
        if not target.exists():
            values: dict[str, float] = {}
            for dataset in DATASETS:
                values.update(daily(dataset, site["code"]))
                time.sleep(args.delay_s)
            days = sorted(values)
            target.write_text(json.dumps({"code": site["code"], "dates": days, "mm": [values[d] for d in days]}))
        if number % 25 == 0:
            print(f"[{number}/{len(sites)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))


if __name__ == "__main__":
    main()
