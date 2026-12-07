"""Austrian river gauges (eHYD, Hydrographischer Dienst; open data, no key, source "BMLUK -
eHYD").

* history: the package of all surface-water stations
  (``https://gis.lfrz.gv.at/api/ehyd/messstellen/paket/ehyd_messstellen_all_owf.zip``, ~105 MB):
  ``messstellen_owf.csv`` (``egarea05``: basin area, km²) and ``Q-Tagesmittel/*.csv`` (daily mean
  discharge, m³/s, latin-1; a value holds until the next stamp, ``Lücke`` opens a gap). Validated
  yearbook data: it ends on 2023-12-31 in December 2026;
* positions: layer ``i000501:messstellen_owf`` of the OGC features API of gis.lfrz.gv.at;
* real time: layer ``i000501:pegel_aktuell`` (latest value only, every station with telemetry);
  the stations that give a discharge there are marked ``realtime``. The days since the end of the
  history are not published nationally.

Outputs (``--output-dir``): ``sites.json`` (code = HZB number, position, label, river, areaKm2) and
``series/<code>.json`` (same format as ``fetch_hubeau.py``: dates and litres per second).
The package is kept in ``raw/`` (delete it to download it again). The few sites without an area
get one from ``gauge_areas.py --fill`` when the DEM allows it.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_ehyd.py
    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/gauge_areas.py \\
        --sites build/debit-model/ehyd/sites.json --work-dir build/debit-model/gauge-areas/austria \\
        --output build/debit-model/ehyd/dem-areas.json --fill --series-dir build/debit-model/ehyd/series
"""
from __future__ import annotations

import argparse
import csv
import io
import json
import urllib.request
import zipfile
from datetime import date, datetime, timedelta
from pathlib import Path

from http_json import USER_AGENT, get_json

PACKAGE = "https://gis.lfrz.gv.at/api/ehyd/messstellen/paket/ehyd_messstellen_all_owf.zip"
LAYER = "https://gis.lfrz.gv.at/api/geodata/i000501/ogc/features/v1/collections/i000501:{name}/items"


def layer(name: str) -> list[dict]:
    return get_json(LAYER.format(name=name), {"f": "application/geo+json", "limit": 10000})["features"]


def number(text: str) -> float | None:
    try:
        return float(text.strip().replace(".", "").replace(",", ".")) if "," in text else float(text.strip())
    except ValueError:
        return None


def daily_values(text: str, start: date) -> dict[str, float]:
    """Days of a ``Q-Tagesmittel`` file from [start] on."""
    lines = iter(text.splitlines())
    for line in lines:
        if line.startswith("Werte:"):
            break
    rows: list[tuple[date, float | None]] = []
    for line in lines:
        stamp, _, value = line.partition(";")
        if value:
            rows.append((datetime.strptime(stamp.strip()[:10], "%d.%m.%Y").date(), number(value)))
    out: dict[str, float] = {}
    for index, (day, value) in enumerate(rows):
        if value is None or value < 0:
            continue
        until = rows[index + 1][0] if index + 1 < len(rows) else day + timedelta(days=1)
        while day < until:
            if day >= start:
                out[day.isoformat()] = value
            day += timedelta(days=1)
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/ehyd")
    parser.add_argument("--start", default="2000-01-01")
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "series").mkdir(parents=True, exist_ok=True)
    package = out / "raw" / "ehyd_messstellen_all_owf.zip"
    if not package.exists():
        package.parent.mkdir(parents=True, exist_ok=True)
        request = urllib.request.Request(PACKAGE, headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(request, timeout=900) as response:
            partial = package.with_suffix(".part")
            partial.write_bytes(response.read())
        partial.rename(package)

    positions = {str(f["properties"]["hzbnr"]): f for f in layer("messstellen_owf")}
    live = layer("pegel_aktuell")
    (out / "pegel-aktuell.json").write_text(json.dumps(live, ensure_ascii=False))
    realtime = {str(f["properties"]["hzbnr"]) for f in live if f["properties"].get("parameter") == "Q"}
    start = date.fromisoformat(args.start)
    sites = []
    with zipfile.ZipFile(package) as archive:
        registry = {row["hzbnr01"]: row for row in csv.DictReader(
            io.StringIO(archive.read("messstellen_owf.csv").decode("latin-1")), delimiter=";")}
        names = set(archive.namelist())
        for code, row in sorted(registry.items()):
            member = f"Q-Tagesmittel/Q-Tagesmittel-{code}.csv"
            feature = positions.get(code)
            if member not in names or feature is None:
                continue
            values = daily_values(archive.read(member).decode("latin-1"), start)
            if not values:
                continue
            days = sorted(values)
            (out / "series" / f"{code}.json").write_text(
                json.dumps({"code_site": code, "dates": days, "q": [round(values[d] * 1000.0, 1) for d in days]}))
            longitude, latitude = feature["geometry"]["coordinates"]
            sites.append({"code": code, "latitude": round(latitude, 6), "longitude": round(longitude, 6),
                          "label": f"{row['gew03']} - {row['mstnam02']}", "river": row["gew03"],
                          "areaKm2": number(row["egarea05"]), "historyEnd": days[-1], "realtime": code in realtime})
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} river gauges with a discharge series, {sum(1 for s in sites if s['areaKm2'])} with an area, "
          f"{sum(1 for s in sites if s['realtime'])} with a real-time discharge", flush=True)


if __name__ == "__main__":
    main()
