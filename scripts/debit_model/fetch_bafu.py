"""Swiss federal river gauges (FOEN/BAFU hydrological observations, open data, no key).

* stations: ``water.observations.stations`` of the BAFU data platform GraphQL API
  (``https://data.bafu.admin.ch/api``, anonymous POST), kept when in service (``Aufgebaut``);
* basin areas: the API gives none; CAMELS-CH (Höge et al. 2023, Zenodo 15025258, CC BY 4.0)
  ``CAMELS_CH_topographic_attributes.csv`` (``gauge_id`` = BAFU station number, ``area`` in km²),
  lakes left out;
* daily mean discharge ``Q`` (``data_1day_mean``) since ``--start``, by windows of 9 years (the API
  rejects a query above 10 000 rows). A day is stamped at 23:00 UTC of the previous calendar day
  (local midnight in winter, 22:00 UTC in summer): it is the Swiss local day.

Outputs (``--output-dir``): ``sites.json`` (code, position, label, river, areaKm2) and
``series/<code>.json`` (same format as ``fetch_hubeau.py``: dates and litres per second).
Resumable: series already downloaded are skipped.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_bafu.py \
        --camels build/debit-model/bafu/camels/camels_ch/static_attributes/CAMELS_CH_topographic_attributes.csv
"""
from __future__ import annotations

import argparse
import csv
import json
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

from http_json import get_json

API = "https://data.bafu.admin.ch/api"
SWISS = ZoneInfo("Europe/Zurich")
WINDOW_YEARS = 9


def query(text: str) -> dict:
    payload = get_json(API, body={"query": text}, timeout=180)
    if payload.get("errors"):
        raise RuntimeError(payload["errors"])
    return payload["data"]


def local_day(timestamp: str) -> str:
    """Swiss local calendar day of a BAFU daily stamp (start of the day in UTC)."""
    moment = datetime.fromisoformat(timestamp.replace("Z", "+00:00")).astimezone(SWISS)
    return moment.date().isoformat()


def camels_areas(path: Path) -> dict[str, float]:
    with path.open(encoding="utf-8", errors="replace") as handle:
        lines = [line for line in handle if not line.startswith("#")]
    return {row["gauge_id"]: float(row["area"]) for row in csv.DictReader(lines)
            if row.get("area") and row.get("water_body_type") != "lake"}


def daily_series(code: str, start: date) -> list[tuple[str, float]]:
    rows: dict[str, float] = {}
    begin = start
    end_all = datetime.now(timezone.utc).date() + timedelta(days=1)
    while begin < end_all:
        end = min(date(begin.year + WINDOW_YEARS, 1, 1), end_all)
        data = query('{ water { observations { data_1day_mean(where: {station: {no: {_eq: "%s"}}, parameterName: {_eq: "Q"}, '
                     'timestamp: {_gte: "%sT00:00:00Z", _lt: "%sT00:00:00Z"}}, limit: 10000) { timestamp value } } } }'
                     % (code, (begin - timedelta(days=1)).isoformat(), (end - timedelta(days=1)).isoformat()))
        for row in data["water"]["observations"]["data_1day_mean"]:
            if row["value"] is not None:
                rows[local_day(row["timestamp"])] = float(row["value"])
        begin = end
    return sorted(rows.items())


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/bafu")
    parser.add_argument("--camels", required=True, help="CAMELS_CH_topographic_attributes.csv")
    parser.add_argument("--start", default="2000-01-01")
    parser.add_argument("--delay-s", type=float, default=1.0)
    args = parser.parse_args()

    out = Path(args.output_dir)
    (out / "series").mkdir(parents=True, exist_ok=True)
    stations = query("{ water { observations { stations(limit: 5000) { no name riverName catchmentName latitude longitude "
                     "status coverageFrom coverageTo } } } }")["water"]["observations"]["stations"]
    (out / "stations-raw.json").write_text(json.dumps(stations, ensure_ascii=False))
    areas = camels_areas(Path(args.camels))
    active = [s for s in stations if s["status"] == "Aufgebaut" and s["latitude"] is not None]
    sites = []
    for number, s in enumerate(active, start=1):
        code = s["no"]
        target = out / "series" / f"{code}.json"
        if not target.exists():
            series = daily_series(code, date.fromisoformat(args.start))
            target.write_text(json.dumps({"code_site": code, "dates": [d for d, _ in series],
                                          "q": [round(q * 1000.0, 1) for _, q in series]}))
            time.sleep(args.delay_s)
        count = len(json.loads(target.read_text())["dates"])
        if count:
            sites.append({"code": code, "latitude": s["latitude"], "longitude": s["longitude"], "label": f"{s['riverName']} - {s['name']}",
                          "river": s["riverName"], "catchment": s["catchmentName"], "areaKm2": areas.get(code)})
        if number % 25 == 0:
            print(f"[{number}/{len(active)}] stations", flush=True)
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(active)} stations in service, {len(sites)} with a discharge series, "
          f"{sum(1 for s in sites if s['areaKm2'])} with a CAMELS-CH area", flush=True)


if __name__ == "__main__":
    main()
