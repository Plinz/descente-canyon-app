"""River gauges of the Catalan internal basins (Agència Catalana de l'Aigua, open data, no key).

Socrata dataset ``hprm-xuw7`` of analisi.transparenciacatalunya.cat ("Cabals dels rius a les conques
internes de Catalunya"): one row per station, variable and day since 2000 (``dia``, the day's
value), up to yesterday. Kept: ``tipus_variable = "Cabal riu"`` (river discharge, m³/s); a station
with several discharge variables keeps the one with the most days. Positions are UTM 31N
(EPSG:25831). The ACA gives no basin area: ``gauge_areas.py --fill`` computes them afterwards.

Outputs (``--output-dir``): ``sites.json`` (code, position, label, river, basin) and
``series/<code>.json`` (same format as ``fetch_hubeau.py``: dates and litres per second).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_aca.py
    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/gauge_areas.py \\
        --sites build/debit-model/aca/sites.json --work-dir build/debit-model/gauge-areas/catalonia \\
        --output build/debit-model/aca/dem-areas.json --fill --series-dir build/debit-model/aca/series
"""
from __future__ import annotations

import argparse
import json
from collections import defaultdict
from pathlib import Path

from rasterio.warp import transform as warp_points

from http_json import get_json

API = "https://analisi.transparenciacatalunya.cat/resource/hprm-xuw7.json"
PAGE = 50000


def river_of(description: str, station: str) -> str | None:
    """River name from the variable description ("EA116_Amer_Cabal riu Brugent" -> "Brugent")."""
    for marker in ("Cabal riu ", "Cabal riera ", "Cabal "):
        if marker in description:
            return description.split(marker, 1)[1].split("_")[0].strip() or None
    return None


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/aca")
    parser.add_argument("--start", default="2000-01-01")
    args = parser.parse_args()

    out = Path(args.output_dir)
    (out / "series").mkdir(parents=True, exist_ok=True)
    values: dict[tuple[str, str], dict[str, float]] = defaultdict(dict)
    meta: dict[str, dict] = {}
    offset = 0
    while True:
        rows = get_json(API, {"$where": f"tipus_variable = 'Cabal riu' AND dia >= '{args.start}T00:00:00'", "$order": "dia, codi_variable",
                    "$limit": PAGE, "$offset": offset})
        for row in rows:
            if row.get("valor") in (None, ""):
                continue
            code = row["codi_estacio"]
            values[(code, row["codi_variable"])][row["dia"][:10]] = float(row["valor"])
            meta.setdefault(code, row)
            meta[code].setdefault("_descriptions", {})[row["codi_variable"]] = row.get("descripcio_variable") or ""
        print(f"{offset + len(rows)} rows", flush=True)
        if len(rows) < PAGE:
            break
        offset += PAGE
    best: dict[str, str] = {}
    for (code, variable), days in values.items():
        if code not in best or len(days) > len(values[(code, best[code])]):
            best[code] = variable
    sites = []
    for code, variable in sorted(best.items()):
        series = sorted(values[(code, variable)].items())
        (out / "series" / f"{code}.json").write_text(json.dumps({"code_site": code, "dates": [d for d, _ in series],
                                                                  "q": [round(q * 1000.0, 1) for _, q in series]}))
        row = meta[code]
        lons, lats = warp_points("EPSG:25831", "EPSG:4326", [float(row["utm_x"])], [float(row["utm_y"])])
        lon, lat = lons[0], lats[0]
        river = river_of(row["_descriptions"][variable], row.get("estacio") or "") or row.get("subconca")
        sites.append({"code": code, "latitude": round(lat, 6), "longitude": round(lon, 6),
                      "label": f"{river} - {(row.get('estacio') or '').replace('Aforament - ', '')}", "river": river,
                      "basin": row.get("conca"), "subbasin": row.get("subconca"), "variable": variable, "areaKm2": None})
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} stations with a discharge series", flush=True)


if __name__ == "__main__":
    main()
