"""``gauge_areas.py`` for lowland and confluence gauges: the OpenStreetMap rivers and streams are
burned into the DEM before the flow routing, and each gauge is snapped onto the line that bears its
river's name instead of the largest stream nearby.

Canals are not burned (they would move water between basins). A gauge whose river has no line of
that name within ``NAME_REACH_M`` gets nothing. The area is the largest one on the named line within
``ALONG_M`` of the point nearest to the gauge, cells next to a differently named river left out (a
tributary gauge just above its confluence).

``waterways``: GeoPackage from an OSM extract, e.g.
``ogr2ogr -f GPKG waterways.gpkg slovenia-latest.osm.pbf lines -where "waterway IN ('river','stream','canal')"``

Output: ``{code: {"areaKm2", "computedKm2", "snapM", "touchesEdge"}}`` (``areaKm2`` None at the
region's border).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/gauge_areas_burned.py \\
        --sites build/debit-model/lomq/sites.json --waterways build/debit-model/lomq/lombardy-waterways.gpkg \\
        --work-dir build/debit-model/gauge-areas/lombardy-burned --bbox 7.7 44.7 11.5 46.8 \\
        --output build/debit-model/lomq/burned-areas.json
"""
from __future__ import annotations

import argparse
import json
import math
import re
import sqlite3
import subprocess
import unicodedata
from pathlib import Path

import numpy as np
import rasterio
from rasterio.features import rasterize
from rasterio.warp import transform as warp_points
from shapely import wkb

from gauge_areas import CELL_M, downstream_of_border, fetch_tiles

BURN_M = {"river": 30.0, "stream": 10.0}
NAME_REACH_M = 1000.0
ALONG_M = 300.0
GENERIC = {"fiume", "torrente", "rio", "river", "reka", "potok"}


def words(name: str) -> set[str]:
    plain = unicodedata.normalize("NFKD", name or "").encode("ascii", "ignore").decode().lower()
    return set(re.findall(r"[a-z]+", plain))


def same_river(wanted: str, found: str) -> bool:
    """Every distinctive word of [wanted] is in [found] ("Fiume Chiese" and "Chiese")."""
    keys = words(wanted) - GENERIC or words(wanted)
    return bool(keys) and keys <= words(found)


def read_lines(gpkg: Path, bbox: tuple[float, float, float, float], crs) -> list[tuple[str, str, np.ndarray]]:
    """(waterway, name, [x, y] points in [crs]) of the waterways crossing [bbox]."""
    with sqlite3.connect(gpkg) as db:
        table, column = db.execute("SELECT table_name, column_name FROM gpkg_geometry_columns").fetchone()
        rows = db.execute(f'SELECT waterway, name, "{column}" FROM "{table}"').fetchall()
    kept = []
    for waterway, name, blob in rows:
        if waterway not in ("river", "stream", "canal") or blob is None:
            continue
        envelope = {0: 0, 1: 32, 2: 48, 3: 48, 4: 64}[(blob[3] >> 1) & 7]
        shape = wkb.loads(bytes(blob[8 + envelope:]))
        x0, y0, x1, y1 = shape.bounds
        if x1 < bbox[0] or x0 > bbox[2] or y1 < bbox[1] or y0 > bbox[3]:
            continue
        kept.append((waterway, name or "", np.asarray(shape.coords)))
    if not kept:
        return []
    lon = np.concatenate([points[:, 0] for _, _, points in kept])
    lat = np.concatenate([points[:, 1] for _, _, points in kept])
    x, y = warp_points("EPSG:4326", crs, lon.tolist(), lat.tolist())
    joined = np.column_stack([x, y])
    ends = np.cumsum([len(points) for _, _, points in kept])
    return [(w, n, joined[end - len(p):end]) for (w, n, p), end in zip(kept, ends)]


def densify(points: np.ndarray, step: float = CELL_M / 3) -> np.ndarray:
    out = [points[:1]]
    for a, b in zip(points[:-1], points[1:]):
        count = max(1, int(math.ceil(math.hypot(*(b - a)) / step)))
        out.append(a + (b - a) * (np.arange(1, count + 1) / count)[:, None])
    return np.concatenate(out)


def burned_raster(bbox, work: Path, tiles_dir: Path, gpkg: Path) -> Path:
    """D8 catchment area (m²) on the burned DEM (cached in [work])."""
    import whitebox

    area = work / "area.tif"
    if area.exists() and (work / "pointer.tif").exists():
        return area
    work.mkdir(parents=True, exist_ok=True)
    tiles = fetch_tiles(bbox, tiles_dir)
    vrt, dem = work / "dem.vrt", work / "dem.tif"
    subprocess.run(["gdalbuildvrt", "-q", str(vrt), *map(str, tiles)], check=True)
    subprocess.run(["gdalwarp", "-q", "-overwrite", "-t_srs", "EPSG:3035", "-tr", str(CELL_M), str(CELL_M), "-r", "bilinear",
                    "-te_srs", "EPSG:4326", "-te", *map(str, bbox), "-dstnodata", "-9999", "-co", "COMPRESS=DEFLATE",
                    "-co", "TILED=YES", str(vrt), str(dem)], check=True)
    with rasterio.open(dem, "r+") as src:
        values = src.read(1)
        values[(values <= 0.0) & (values != -9999)] = -9999
        lines = read_lines(gpkg, bbox, src.crs)
        depth = np.zeros(values.shape, dtype="float32")
        for waterway, drop in sorted(BURN_M.items(), key=lambda item: item[1]):
            shapes = [{"type": "LineString", "coordinates": p.tolist()} for w, _, p in lines if w == waterway and len(p) > 1]
            if shapes:
                cells = rasterize(shapes, out_shape=values.shape, transform=src.transform, all_touched=False)
                depth[cells > 0] = drop
        valid = values != -9999
        values[valid] -= depth[valid]
        src.write(values, 1)
    wbt = whitebox.WhiteboxTools()
    wbt.set_verbose_mode(False)
    wbt.set_working_dir(str(work.resolve()))
    wbt.breach_depressions_least_cost("dem.tif", "breached.tif", dist=50, fill=True)
    wbt.d8_flow_accumulation("breached.tif", "area.tif", out_type="catchment area")
    wbt.d8_pointer("breached.tif", "pointer.tif")
    return area


def snap_on_river(area_path: Path, gpkg: Path, bbox, sites: list[dict]) -> dict[str, dict]:
    out: dict[str, dict] = {}
    with rasterio.open(area_path) as src:
        grid = src.read(1, masked=True)
        lines = read_lines(gpkg, bbox, src.crs)
        border = downstream_of_border(area_path.parent / "pointer.tif")
        boxes = np.array([(*p.min(axis=0), *p.max(axis=0)) for _, _, p in lines])
        xs, ys = warp_points("EPSG:4326", src.crs, [s["longitude"] for s in sites], [s["latitude"] for s in sites])
        for site, x, y in zip(sites, xs, ys):
            reach = NAME_REACH_M + ALONG_M
            near = np.flatnonzero((boxes[:, 0] <= x + reach) & (boxes[:, 2] >= x - reach)
                                  & (boxes[:, 1] <= y + reach) & (boxes[:, 3] >= y - reach))
            river = site.get("river") or ""
            named = [densify(lines[i][2]) for i in near if same_river(river, lines[i][1])]
            if not named:
                continue
            points = np.concatenate(named)
            distance = np.hypot(points[:, 0] - x, points[:, 1] - y)
            closest = points[np.argmin(distance)]
            if distance.min() > NAME_REACH_M:
                continue
            points = points[np.hypot(points[:, 0] - closest[0], points[:, 1] - closest[1]) <= ALONG_M]
            others = [densify(lines[i][2]) for i in near
                      if lines[i][0] == "river" and lines[i][1] and not same_river(river, lines[i][1])]
            if others:
                other = np.concatenate(others)
                other = other[np.hypot(other[:, 0] - closest[0], other[:, 1] - closest[1]) <= ALONG_M + 2 * CELL_M]
                if len(other):
                    clear = np.min(np.hypot(points[:, None, 0] - other[None, :, 0], points[:, None, 1] - other[None, :, 1]), axis=1)
                    points = points[clear > 1.5 * CELL_M] if (clear > 1.5 * CELL_M).any() else points
            best = None
            for px, py in points:
                r, c = src.index(px, py)
                if 0 <= r < src.height and 0 <= c < src.width and not grid.mask[r, c] and (best is None or grid[r, c] > best[0]):
                    best = (float(grid[r, c]), r, c)
            if best is None:
                continue
            km2, r, c = best[0] / 1e6, best[1], best[2]
            cx, cy = src.xy(r, c)
            touches = bool(border[r, c])
            out[site["code"]] = {"areaKm2": None if touches else round(km2, 1), "computedKm2": round(km2, 1),
                                 "snapM": round(math.hypot(cx - x, cy - y)), "touchesEdge": touches}
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--sites", required=True)
    parser.add_argument("--waterways", required=True)
    parser.add_argument("--work-dir", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--tiles-dir", default="build/debit-model/gauge-areas/glo90")
    parser.add_argument("--bbox", type=float, nargs=4, help="lon0 lat0 lon1 lat1; default: the sites widened by --margin-deg")
    parser.add_argument("--margin-deg", type=float, default=0.5)
    args = parser.parse_args()
    sites = json.loads(Path(args.sites).read_text())
    bbox = tuple(args.bbox) if args.bbox else (
        min(s["longitude"] for s in sites) - args.margin_deg, min(s["latitude"] for s in sites) - args.margin_deg,
        max(s["longitude"] for s in sites) + args.margin_deg, max(s["latitude"] for s in sites) + args.margin_deg)
    area = burned_raster(bbox, Path(args.work_dir), Path(args.tiles_dir), Path(args.waterways))
    areas = snap_on_river(area, Path(args.waterways), bbox, sites)
    Path(args.output).write_text(json.dumps(areas, indent=0))
    print(f"{len(areas)} of {len(sites)} gauges on a line of their river, "
          f"{sum(1 for a in areas.values() if a['touchesEdge'])} cut by the border", flush=True)
    pairs = [(s["areaKm2"], areas[s["code"]]["areaKm2"]) for s in sites
             if s.get("areaKm2") and s.get("areaSource") not in ("dem", "dem-hand") and areas.get(s["code"], {}).get("areaKm2")]
    if pairs:
        error = np.abs(np.log([b / a for a, b in pairs]))
        print(f"check on {len(pairs)} gauges of known area: |log error| median {np.median(error):.3f}, "
              f"within 20 % {np.mean(error < math.log(1.2)):.0%}, within x2 {np.mean(error < math.log(2)):.0%}", flush=True)


if __name__ == "__main__":
    main()
