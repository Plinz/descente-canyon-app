"""River gauges of South Tyrol (Autonomous Province of Bolzano, open data, CC0, no key): the stations
of ``fetch_bz.py``'s API with a discharge sensor (``TYPE = Q``, m³/s every 5 or 10 minutes).

The day is the local day (the value stamped 00:00 closes the day before), kept when [MIN_COVERAGE]
of its values at least are there. The province gives no basin area: ``gauge_areas.py --fill``.

Outputs (``--output-dir``): ``sites.json`` (code = station, position, label, river) and
``series/<code>.json`` (same format as ``fetch_hubeau.py``: dates and litres per second). Resumable
(delete ``series/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_bzq.py
    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/gauge_areas.py \\
        --sites build/debit-model/bzq/sites.json --work-dir build/debit-model/gauge-areas/south-tyrol \\
        --output build/debit-model/bzq/dem-areas.json --fill --series-dir build/debit-model/bzq/series
"""
from __future__ import annotations

import argparse
import json
import re
import time
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta
from pathlib import Path

from http_json import get_json

API = "https://geoservices.buergernetz.bz.it/services/meteo/v1"
MIN_COVERAGE = 0.75


def river_of(name: str) -> str:
    """"ADIGE A SALORNO" -> "Adige", "RIO SOLDA - PONTE STELVIO" -> "Rio Solda"."""
    return re.split(r" - | A ", name)[0].strip().title()


def day_means(rows: list[dict], last_day: date) -> dict[str, float]:
    """The mean flow (m³/s) of each day that has enough of its values, up to [last_day]."""
    days: dict[date, dict[str, float]] = defaultdict(dict)
    for row in rows:
        if row["VALUE"] is not None and row["VALUE"] >= 0:
            stamp = datetime.fromisoformat(row["DATE"][:19])
            days[(stamp - timedelta(seconds=1)).date()][row["DATE"]] = float(row["VALUE"])
    # Values per day of the station, 144 or 288.
    usual = Counter(len(values) for values in days.values()).most_common(1)[0][0] if days else 0
    return {day.isoformat(): sum(values.values()) / len(values) for day, values in days.items()
            if day <= last_day and len(values) >= MIN_COVERAGE * usual}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/bzq")
    parser.add_argument("--first-year", type=int, default=2018)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "series").mkdir(parents=True, exist_ok=True)
    codes = {s["SCODE"] for s in get_json(f"{API}/sensors", {}) if s["TYPE"] == "Q"}
    stations = {f["properties"]["SCODE"]: f for f in get_json(f"{API}/stations", {})["features"]}
    yesterday = date.today() - timedelta(days=1)
    sites = []
    for code in sorted(codes & set(stations)):
        properties = stations[code]["properties"]
        path = out / "series" / f"{code}.json"
        if not path.exists():
            values: dict[str, float] = {}
            for year in range(args.first_year, yesterday.year + 1):
                rows = get_json(f"{API}/timeseries", {"station_code": code, "sensor_code": "Q",
                                                      "date_from": f"{year}0101", "date_to": f"{year + 1}0101"})
                values.update({day: q for day, q in day_means(rows, yesterday).items() if day.startswith(str(year))})
                time.sleep(0.3)
            days = sorted(values)
            path.write_text(json.dumps({"code_site": code, "dates": days, "q": [round(values[d] * 1000.0, 1) for d in days]}))
            print(f"{code} {properties['NAME_I']}: {len(days)} days", flush=True)
        name = properties["NAME_I"]
        sites.append({"code": code, "latitude": round(properties["LAT"], 6), "longitude": round(properties["LONG"], 6),
                      "label": name.title(), "river": river_of(name.upper())})
    previous = {s["code"]: s for s in json.loads((out / "sites.json").read_text())} if (out / "sites.json").exists() else {}
    sites = [{**{k: v for k, v in previous.get(s["code"], {}).items() if k.startswith("area")}, **s} for s in sites]
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} river gauges with a discharge", flush=True)


if __name__ == "__main__":
    main()
