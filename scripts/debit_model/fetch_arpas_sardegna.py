"""Rain gauges of ARPAS (Sardinia), the public ArcGIS layers of the agency (no key).

* history: one table per year, 2016 to 2023 (``YEARS``), daily values (``PCG``: rain, mm) with the
  positions in some of them; published on the "Rete meteo ARPAS" hub under CC BY 4.0. Nothing was
  published for 2024 onwards in December 2026: the history has that hole;
* ``Letture_centraline``: the last 7 days of every station (``day1``..``day7``, ``pcg1``..``pcg7``),
  updated every day, what the server would read. No licence is stated on this layer;
  ARPAS authorised its use by e-mail (free app, safety purpose).

Only the gauges with a rain value in the last 7 days are kept. Positions come from the yearly tables
(the stations layer of the dashboard forbids redistribution and is not read).

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<code>.json`` (dates, mm of the day as published). Resumable: the yearly tables are kept in
``raw/`` (delete one to read it again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_arpas_sardegna.py
"""
from __future__ import annotations

import argparse
import json
import time
from datetime import datetime, timezone
from pathlib import Path

from http_json import get_json

SERVICES = "https://services6.arcgis.com/VdOe78ROZ6pyB2c8/arcgis/rest/services"
LIVE = "Letture_centraline"
YEARS = {
    2016: "dati_arpas_meteo_2016_noblanks",
    2017: "dati_arpas_meteo_2017_noblanks",
    2018: "dati_arpas_meteo_2018_noblank",
    2019: "dati_arpas_meteo_2019_noblank",
    2020: "dati_arpas_meteo_2020_noblank",
    2021: "dati_reti_arpas_2021",
    2022: "dati_arpas_meteo_2022_noblank",
    2023: "dati_meteo_2023",
}
# Sardinia has real days above 400 mm (Bitti, November 2020): only drop what no gauge can have measured.
MAX_DAY_MM = 1000.0


def query(service: str, delay_s: float, **params) -> list[dict]:
    """Every row of the first table of [service], page after page."""
    rows: list[dict] = []
    while True:
        answer = get_json(f"{SERVICES}/{service}/FeatureServer/0/query", {
            "where": "1=1", "outFields": "*", "returnGeometry": "false", "f": "json",
            "resultOffset": len(rows), "resultRecordCount": 1000, **params,
        }, timeout=300)
        if "error" in answer:
            raise RuntimeError(f"{service}: {answer['error']}")
        page = [{key.lower(): value for key, value in f["attributes"].items()} for f in answer["features"]]
        rows += page
        if not page or not answer.get("exceededTransferLimit"):
            return rows
        time.sleep(delay_s)


def iso_day(text: str) -> str:
    """The tables write ``dd/mm/yyyy`` or ``yyyy-mm-dd``."""
    return datetime.strptime(text[:10], "%d/%m/%Y" if "/" in text else "%Y-%m-%d").date().isoformat()


def millimetres(value) -> float | None:
    """A number, or its text in the 2023 table."""
    if value is None or value == "":
        return None
    mm = float(str(value).replace(",", "."))
    return round(mm, 1) if 0.0 <= mm <= MAX_DAY_MM else None


def live_codes(delay_s: float) -> set[str]:
    codes = set()
    for row in query(LIVE, delay_s):
        if any(row.get(f"pcg{i}") is not None for i in range(1, 8)):
            codes.add(row["cod_staz"])
    return codes


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/sar")
    parser.add_argument("--delay-s", type=float, default=0.3)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)
    (out / "raw").mkdir(parents=True, exist_ok=True)

    live = live_codes(args.delay_s)
    print(f"{len(live)} rain gauges in the 7-day feed", flush=True)
    positions: dict[str, dict] = {}
    values: dict[str, dict[str, float]] = {}
    for year, service in YEARS.items():
        raw = out / "raw" / f"{year}.json"
        if not raw.exists():
            rows = query(service, args.delay_s, where="PCG IS NOT NULL")
            raw.write_text(json.dumps(rows, ensure_ascii=False))
        rows = json.loads(raw.read_text())
        for row in rows:
            code = row["cod_staz"]
            mm = millimetres(row["pcg"])
            if mm is not None and row.get("datam"):
                values.setdefault(code, {})[iso_day(row["datam"])] = mm
            if row.get("wgs84_lat") and row.get("wgs84_lon"):
                # The latest year wins: a few gauges were moved.
                positions[code] = {"latitude": float(row["wgs84_lat"]), "longitude": float(row["wgs84_lon"]),
                                   "altitude": float(row["quota"]) if row.get("quota") not in (None, "") else None,
                                   "label": (row.get("nome") or row.get("stazione") or code).strip()}
        print(f"{year}: {len(rows)} rows", flush=True)

    sites = [{"code": code, **positions[code], "province": code[:2]}
             for code in sorted(live) if code in positions and code in values]
    for site in sites:
        series = values[site["code"]]
        days = sorted(series)
        (out / "rain" / f"{site['code']}.json").write_text(
            json.dumps({"code": site["code"], "dates": days, "mm": [series[d] for d in days]}))
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} rain gauges with history ({len(live) - len(sites)} of the feed without)", flush=True)
    print("done", flush=True)


if __name__ == "__main__":
    main()
