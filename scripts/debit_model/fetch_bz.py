"""Rain gauges of the Autonomous Province of Bolzano / South Tyrol (open data, CC0, no key).

``https://geoservices.buergernetz.bz.it/services/meteo/v1/`` (dataset "misure-meteo-e-idrografiche"
of data.civis.bz.it):

* ``sensors``: the latest value of every sensor in service (``TYPE = N`` is rain), what makes a gauge
  part of the real-time feed;
* ``stations``: positions (GeoJSON, ``LAT``/``LONG`` in WGS84);
* ``timeseries?station_code=…&sensor_code=N&date_from=…&date_to=…``: every measure (5 or 10 minutes,
  mm of the slot), history and the current hour alike. Read one calendar year at a time.

The day is the local day (stamps are marked CET/CEST; the slot stamped 00:00 closes the day before),
kept when [MIN_COVERAGE] of its slots at least are there.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<station>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_bz.py
"""
from __future__ import annotations

import argparse
import json
import time
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta
from pathlib import Path

from http_json import get_json

API = "https://geoservices.buergernetz.bz.it/services/meteo/v1"
MIN_COVERAGE = 0.9
# Real days above 400 mm happen in the eastern Alps: only drop what no gauge can have measured.
MAX_DAY_MM = 700.0
STALE_DAYS = 30


def day_totals(rows: list[dict], last_day: date) -> dict[str, float]:
    """The rain of each day that has enough of its slots, up to [last_day]."""
    # day -> {(minute of the day closing the slot (1..1440), CET or CEST: the hour that autumn
    # repeats is two hours of rain): mm}
    slots: dict[date, dict[tuple[int, str], float]] = defaultdict(dict)
    for row in rows:
        if row["VALUE"] is None or row["VALUE"] < 0:
            continue
        stamp = datetime.fromisoformat(row["DATE"][:19])
        day = (stamp - timedelta(seconds=1)).date()
        minute = stamp.hour * 60 + stamp.minute or 1440
        slots[day][(minute, row["DATE"][19:])] = float(row["VALUE"])
    values = {}
    for day, measures in slots.items():
        if day > last_day:
            continue
        minutes = sorted({minute for minute, _ in measures})
        steps = Counter(b - a for a, b in zip(minutes, minutes[1:]))
        if not steps:
            continue
        total = round(sum(measures.values()), 1)
        if len(minutes) >= MIN_COVERAGE * 1440 / steps.most_common(1)[0][0] and total <= MAX_DAY_MM:
            values[day.isoformat()] = total
    return values


def measures(station: str, date_from: str, date_to: str) -> list[dict]:
    return get_json(f"{API}/timeseries", {
        "station_code": station, "sensor_code": "N", "date_from": date_from, "date_to": date_to,
    }, timeout=600)


def daily(station: str, first_year: int, last_day: date) -> dict[str, float]:
    rows = []
    for year in range(first_year, last_day.year + 1):
        rows += measures(station, f"{year}0101", f"{year + 1}0101")
    return day_totals(rows, last_day)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/bz")
    parser.add_argument("--first-year", type=int, default=2012)
    parser.add_argument("--delay-s", type=float, default=0.5)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    oldest = (date.today() - timedelta(days=STALE_DAYS)).isoformat()
    live = {s["SCODE"] for s in get_json(f"{API}/sensors", timeout=120)
            if s["TYPE"] == "N" and (s.get("DATE") or "") >= oldest}
    stations = {f["properties"]["SCODE"]: f["properties"]
                for f in get_json(f"{API}/stations", timeout=120)["features"]}
    sites = [{"code": code, "latitude": stations[code]["LAT"], "longitude": stations[code]["LONG"],
              "altitude": stations[code].get("ALT"), "label": stations[code]["NAME_I"]}
             for code in sorted(live) if code in stations]
    print(f"{len(sites)} rain gauges in the real-time feed", flush=True)
    yesterday = date.today() - timedelta(days=1)
    for number, site in enumerate(sites, start=1):
        target = out / "rain" / f"{site['code']}.json"
        if not target.exists():
            values = daily(site["code"], args.first_year, yesterday)
            days = sorted(values)
            target.write_text(json.dumps({"code": site["code"], "dates": days, "mm": [values[d] for d in days]}))
            time.sleep(args.delay_s)
        if number % 10 == 0:
            print(f"[{number}/{len(sites)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
