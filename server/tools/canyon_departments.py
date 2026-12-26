"""Writes dcserver/vigilance/canyon-departments.json: the French canyons whose catchment reaches a
department the catalog does not list for them (5 % of its area or more).

Run once on the PC, from the repository, with shapely, and again when many catchments change:

    python server/tools/canyon_departments.py <catalog.db> <departments.geojson>

The departments are any GeoJSON of the mainland with a ``code`` property (gregoiredavid/france-geojson,
simplified, was used). The catchments come from the catalog.
"""
from __future__ import annotations

import json
import sqlite3
import sys
from pathlib import Path

from shapely.geometry import shape
from shapely.strtree import STRtree
from shapely.validation import make_valid

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from dcserver.vigilance import departments as D  # noqa: E402

MIN_SHARE = 0.05


def main(catalog: str, geojson: str) -> None:
    features = json.loads(Path(geojson).read_text(encoding="utf-8"))["features"]
    codes = [feature["properties"]["code"] for feature in features]
    areas = [make_valid(shape(feature["geometry"])) for feature in features]
    tree = STRtree(areas)
    listed = D.of_canyons(Path(catalog), catchments={})
    connection = sqlite3.connect(f"file:{catalog}?mode=ro", uri=True)
    found = {}
    for canyon_id, geometry in connection.execute("SELECT canyonId, geometryJson FROM watersheds ORDER BY canyonId"):
        if canyon_id not in listed or not geometry:
            continue
        catchment = make_valid(shape(json.loads(geometry)))
        if not catchment.area:
            continue
        reached = {codes[i] for i in tree.query(catchment, predicate="intersects")
                   if areas[i].intersection(catchment).area >= MIN_SHARE * catchment.area}
        if reached - set(listed[canyon_id]):
            found[canyon_id] = sorted(reached | set(listed[canyon_id]))
    lines = ",\n".join(f"  {json.dumps(str(canyon_id))}: {json.dumps(codes)}" for canyon_id, codes in found.items())
    D.DATA.write_text(f"{{\n{lines}\n}}\n", encoding="utf-8")
    print(f"{len(found)} canyons written to {D.DATA}")


if __name__ == "__main__":
    main(*sys.argv[1:])
