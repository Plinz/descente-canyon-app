"""Upstream basin area of river gauges whose provider gives none (ACA Catalonia, Italian regions...),
from the Copernicus GLO-90 DEM (AWS open data, no key) with WhiteboxTools.

For a region (the gauges' bounding box widened by ``--margin-deg``): GLO-90 tiles mosaicked and
reprojected to ETRS89-LAEA (EPSG:3035) at 90 m, depressions breached, D8 flow directions, D8
catchment area. Each gauge is snapped to the cell of largest area within ``--snap-m``; its area is
left out (None) when its catchment reaches the region's border (``touchesEdge``: the cell lies on
the D8 path down from a border cell, so part of its catchment may be outside), or when no cell is
found.

Check on gauges of known area with ``--check``: the sites' own ``areaKm2`` is compared with the
computed one (e.g. BAFU gauges and their CAMELS-CH areas).

Check on 198 BAFU gauges (precise BAFU positions, CAMELS-CH areas, December 2026): median error
3 %, 72 % within 20 %, 82 % within a factor 2 (11 % too small: the DEM's stream more than 300 m from
the gauge; 7 % too big: a larger river within 300 m).

``--fill``: the sites file itself gets the computed area of its sites without one (``areaKm2``,
``areaSource: "dem"``; a site marked ``areaSource: "none"`` is left without one), unless the mean flow of the site's series (``--series-dir``) per km² is more
than ``MAX_RUNOFF_FACTOR`` times off the median of the sites with a known area, or of all the
computed ones when none is known (a stream picked by mistake), and unless sites of different rivers
were snapped to the same cell (a tributary gauge taken onto the main river next to it).

Input: a JSON list of sites (``code``, ``latitude``, ``longitude``, optional ``areaKm2``).
Output: ``{code: {"areaKm2", "snapM", "touchesEdge"}}``.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/gauge_areas.py \
        --sites build/debit-model/aca/sites.json --work-dir build/debit-model/gauge-areas/catalonia \
        --output build/debit-model/aca/areas.json
"""
from __future__ import annotations

import argparse
import json
import math
import subprocess
import urllib.request
from pathlib import Path

import numpy as np
import rasterio
from rasterio.warp import transform as warp_points

TILE_URL = "https://copernicus-dem-90m.s3.amazonaws.com/{name}/{name}.tif"
CELL_M = 90.0
# Mean runoff spans a factor of about 30 within a region (Catalonia: 0.4 to 28 l/s/km² between the
# coast and the Pyrenees): only far larger gaps are taken as a wrong stream.
MAX_RUNOFF_FACTOR = 10.0


def tile_name(lat: int, lon: int) -> str:
    ns = f"N{lat:02d}" if lat >= 0 else f"S{-lat:02d}"
    ew = f"E{lon:03d}" if lon >= 0 else f"W{-lon:03d}"
    return f"Copernicus_DSM_COG_30_{ns}_00_{ew}_00_DEM"


def fetch_tiles(bbox: tuple[float, float, float, float], folder: Path) -> list[Path]:
    """GLO-90 tiles over [bbox] (lon0, lat0, lon1, lat1); sea tiles do not exist (404, skipped)."""
    folder.mkdir(parents=True, exist_ok=True)
    paths = []
    for lat in range(math.floor(bbox[1]), math.ceil(bbox[3])):
        for lon in range(math.floor(bbox[0]), math.ceil(bbox[2])):
            name = tile_name(lat, lon)
            path = folder / f"{name}.tif"
            if not path.exists():
                try:
                    request = urllib.request.Request(TILE_URL.format(name=name), headers={"User-Agent": "DescenteCanyonDebitModel/3"})
                    with urllib.request.urlopen(request, timeout=300) as response:
                        path.write_bytes(response.read())
                except urllib.error.HTTPError as error:
                    if error.code in (403, 404):
                        continue
                    raise
            paths.append(path)
    return paths


def catchment_raster(tiles: list[Path], bbox: tuple[float, float, float, float], work: Path) -> Path:
    """D8 catchment area (m²) over the region, in EPSG:3035 at 90 m (cached in [work])."""
    import whitebox

    area = work / "area.tif"
    if (work / "pointer.tif").exists() and area.exists():
        return area
    wbt = whitebox.WhiteboxTools()
    wbt.set_verbose_mode(False)
    wbt.set_working_dir(str(work.resolve()))
    if area.exists():
        wbt.d8_pointer("breached.tif", "pointer.tif")
        return area
    vrt, dem = work / "dem.vrt", work / "dem.tif"
    subprocess.run(["gdalbuildvrt", "-q", str(vrt), *map(str, tiles)], check=True)
    subprocess.run(["gdalwarp", "-q", "-overwrite", "-t_srs", "EPSG:3035", "-tr", str(CELL_M), str(CELL_M), "-r", "bilinear",
                    "-te_srs", "EPSG:4326", "-te", *map(str, bbox), "-dstnodata", "-9999", "-co", "COMPRESS=DEFLATE",
                    "-co", "TILED=YES", "-co", "BIGTIFF=YES", str(vrt), str(dem)], check=True)
    # The sea is flat at 0 m in GLO-90: as no data, the rivers end at the coast (breaching flat sea
    # areas takes hours).
    with rasterio.open(dem, "r+") as src:
        values = src.read(1)
        values[(values <= 0.0) & (values != -9999)] = -9999
        src.write(values, 1)
    wbt.breach_depressions_least_cost("dem.tif", "breached.tif", dist=50, fill=True)
    wbt.d8_flow_accumulation("breached.tif", "area.tif", out_type="catchment area")
    wbt.d8_pointer("breached.tif", "pointer.tif")
    return area


# WhiteboxTools D8 pointer codes -> (row, column) step.
STEPS = {1: (-1, 1), 2: (0, 1), 4: (1, 1), 8: (1, 0), 16: (1, -1), 32: (0, -1), 64: (-1, -1), 128: (-1, 0)}


def downstream_of_border(pointer_path: Path) -> np.ndarray:
    """Cells on the D8 path down from a valid cell of the raster's outer ring: their catchment
    reaches the region's border."""
    with rasterio.open(pointer_path) as src:
        pointer = src.read(1)
        valid = src.read_masks(1) > 0
    height, width = pointer.shape
    marked = np.zeros(pointer.shape, dtype=bool)
    ring = [(0, c) for c in range(width)] + [(height - 1, c) for c in range(width)] \
        + [(r, 0) for r in range(height)] + [(r, width - 1) for r in range(height)]
    for r, c in ring:
        while 0 <= r < height and 0 <= c < width and valid[r, c] and not marked[r, c]:
            marked[r, c] = True
            step = STEPS.get(int(pointer[r, c]))
            if step is None:
                break
            r, c = r + step[0], c + step[1]
    return marked


def snap_areas(area_path: Path, sites: list[dict], snap_m: float) -> dict[str, dict]:
    out: dict[str, dict] = {}
    with rasterio.open(area_path) as src:
        grid = src.read(1, masked=True)
        xs, ys = warp_points("EPSG:4326", src.crs, [s["longitude"] for s in sites], [s["latitude"] for s in sites])
        reach = int(math.ceil(snap_m / CELL_M))
        border = downstream_of_border(area_path.parent / "pointer.tif")
        for site, x, y in zip(sites, xs, ys):
            row, col = src.index(x, y)
            if not (0 <= row < src.height and 0 <= col < src.width):
                continue
            best, best_rc = None, None
            for r in range(max(0, row - reach), min(src.height, row + reach + 1)):
                for c in range(max(0, col - reach), min(src.width, col + reach + 1)):
                    if math.hypot(r - row, c - col) * CELL_M > snap_m or grid.mask[r, c]:
                        continue
                    value = float(grid[r, c])
                    if best is None or value > best:
                        best, best_rc = value, (r, c)
            if best is None:
                continue
            km2 = best / 1e6
            r, c = best_rc
            touches = bool(border[r, c])
            out[site["code"]] = {"areaKm2": None if touches else round(km2, 1), "computedKm2": round(km2, 1),
                                 "snapM": round(math.hypot(r - row, c - col) * CELL_M), "touchesEdge": bool(touches)}
    return out


def mean_flow(series_dir: Path | None, code: str) -> float | None:
    path = None if series_dir is None else series_dir / f"{code}.json"
    if path is None or not path.exists():
        return None
    q = json.loads(path.read_text())["q"]
    return float(np.mean(q)) / 1000.0 if q else None


def fill(sites_path: Path, areas: dict[str, dict], series_dir: Path | None) -> None:
    sites = json.loads(sites_path.read_text())

    def runoff(site, area):
        flow = mean_flow(series_dir, site["code"])
        return None if flow is None or not area else flow / area

    known = [r for s in sites if s.get("areaKm2") and s.get("areaSource") != "dem" for r in [runoff(s, s["areaKm2"])] if r]
    computed = {s["code"]: (areas.get(s["code"]) or {}).get("areaKm2") for s in sites
                if (not s.get("areaKm2") or s.get("areaSource") == "dem") and s.get("areaSource") != "none"}
    reference = known or [r for s in sites for r in [runoff(s, computed.get(s["code"]))] if r]
    rivers_at: dict[float, set[str]] = {}
    for s in sites:
        area = computed.get(s["code"])
        if area:
            rivers_at.setdefault(area, set()).add((s.get("river") or "").strip().lower())
    for s in sites:
        area = computed.get(s["code"])
        if area and len(rivers_at[area]) > 1:
            computed[s["code"]] = None
    median = float(np.median(reference)) if reference else None
    added = rejected = 0
    for s in sites:
        if s["code"] not in computed:
            continue
        area = computed[s["code"]]
        r = runoff(s, area)
        if area and (median is None or r is None or 1 / MAX_RUNOFF_FACTOR < r / median < MAX_RUNOFF_FACTOR):
            s["areaKm2"], s["areaSource"] = area, "dem"
            added += 1
        else:
            s["areaKm2"] = None
            s.pop("areaSource", None)
            rejected += 1
    sites_path.write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"filled {added} areas, {rejected} left out (none computed or runoff off the median "
          f"{median and round(median * 1000, 1)} l/s/km²)", flush=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--sites", required=True)
    parser.add_argument("--work-dir", required=True)
    parser.add_argument("--tiles-dir", default="build/debit-model/gauge-areas/glo90")
    parser.add_argument("--output", required=True)
    parser.add_argument("--margin-deg", type=float, default=0.6)
    parser.add_argument("--snap-m", type=float, default=300.0)
    parser.add_argument("--check", action="store_true", help="compare with the sites' own areaKm2")
    parser.add_argument("--fill", action="store_true", help="write the computed areas into the sites file")
    parser.add_argument("--series-dir", help="series of the sites (dates, q in l/s) for the runoff check of --fill")
    args = parser.parse_args()

    sites = [s for s in json.loads(Path(args.sites).read_text()) if s.get("latitude") is not None]
    lons, lats = [s["longitude"] for s in sites], [s["latitude"] for s in sites]
    m = args.margin_deg
    bbox = (min(lons) - m, min(lats) - m, max(lons) + m, max(lats) + m)
    work = Path(args.work_dir)
    work.mkdir(parents=True, exist_ok=True)
    tiles = fetch_tiles(bbox, Path(args.tiles_dir))
    print(f"{len(sites)} sites, bbox {tuple(round(v, 2) for v in bbox)}, {len(tiles)} tiles", flush=True)
    areas = snap_areas(catchment_raster(tiles, bbox, work), sites, args.snap_m)
    Path(args.output).parent.mkdir(parents=True, exist_ok=True)
    Path(args.output).write_text(json.dumps(areas, indent=0))
    print(f"{sum(1 for a in areas.values() if a['areaKm2'])} areas, {sum(1 for a in areas.values() if a['touchesEdge'])} cut by the border", flush=True)
    if args.fill:
        fill(Path(args.sites), areas, Path(args.series_dir) if args.series_dir else None)
    if args.check:
        pairs = [(s["areaKm2"], areas[s["code"]]["areaKm2"]) for s in sites
                 if s.get("areaKm2") and areas.get(s["code"], {}).get("areaKm2")]
        errors = np.array([math.log(b / a) for a, b in pairs])
        print(f"check on {len(pairs)} gauges: |log error| median {np.median(np.abs(errors)):.3f}, "
              f"within 20 % {np.mean(np.abs(errors) < math.log(1.2)):.0%}, within x2 {np.mean(np.abs(errors) < math.log(2)):.0%}")


if __name__ == "__main__":
    main()
