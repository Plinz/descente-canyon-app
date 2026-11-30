"""Contour lines of one z10 tile, computed from the terrain set with the GDAL command line tools
(gdal_contour, ogr2ogr and its MVT driver; package gdal-bin of the server image).

Layers of the output tiles (z10-14): c100 (multiples of 100 m, from z10), c50 (the other multiples of
50 m, from z12), c10 (the other 10 m lines, z14 only: they are too dense to read further out, and they
would be most of the size); attribute `ele` in metres.
"""
from __future__ import annotations

import gzip
import io
import json
import math
import shutil
import subprocess
from pathlib import Path

import numpy as np

from . import mbtiles

DEM_ZOOM = 12
DEM_SIZE = 512
MARGIN = 8
"""Pixels taken from the neighbour DEM tiles, so the lines of two z10 tiles meet at their border."""
INTERVAL_M = 10
MIN_ZOOM = 10
MAX_ZOOM = 14
NODATA = -32768.0
EARTH_HALF = 20037508.342789244
LAYERS = (
    ("c100", "CAST(ele AS INTEGER) % 100 = 0", MIN_ZOOM),
    ("c50", "CAST(ele AS INTEGER) % 100 = 50", 12),
    ("c10", "CAST(ele AS INTEGER) % 50 <> 0", 14),
)


def gdal_available() -> bool:
    return shutil.which("gdal_contour") is not None and shutil.which("ogr2ogr") is not None


def decode_terrarium(data: bytes) -> np.ndarray:
    from PIL import Image

    with Image.open(io.BytesIO(data)) as image:
        rgb = np.asarray(image.convert("RGB"), dtype=np.float32)
    return rgb[:, :, 0] * 256.0 + rgb[:, :, 1] + rgb[:, :, 2] / 256.0 - 32768.0


def _smooth(dem: np.ndarray) -> np.ndarray:
    """Separable 5-tap Gaussian (sigma about 1.1 px): smoother lines, no visible loss at z14."""
    kernel = np.array([0.0702, 0.2429, 0.3738, 0.2429, 0.0702], dtype=np.float32)
    padded = np.pad(dem, 2, mode="edge")
    rows = sum(k * padded[:, i: i + dem.shape[1]] for i, k in enumerate(kernel))
    return sum(k * rows[i: i + dem.shape[0], :] for i, k in enumerate(kernel)).astype(np.float32)


def mosaic(terrain_path: Path, x10: int, y10: int) -> np.ndarray | None:
    """Elevation of the z10 tile at the DEM resolution, with MARGIN pixels of its neighbours; None
    when the terrain set has none of its 16 z12 tiles."""
    scale = 1 << (DEM_ZOOM - 10)
    size = scale * DEM_SIZE
    out = np.full((size + 2 * MARGIN, size + 2 * MARGIN), np.nan, dtype=np.float32)
    found = 0
    n = 1 << DEM_ZOOM
    for ty in range(y10 * scale - 1, y10 * scale + scale + 1):
        for tx in range(x10 * scale - 1, x10 * scale + scale + 1):
            if not (0 <= tx < n and 0 <= ty < n):
                continue
            data = mbtiles.read_tile(terrain_path, DEM_ZOOM, tx, ty)
            if data is None:
                continue
            inside = x10 * scale <= tx < x10 * scale + scale and y10 * scale <= ty < y10 * scale + scale
            dem = decode_terrarium(data)
            # Position of this tile's top left pixel in the output.
            ox = (tx - x10 * scale) * DEM_SIZE + MARGIN
            oy = (ty - y10 * scale) * DEM_SIZE + MARGIN
            x0, y0 = max(ox, 0), max(oy, 0)
            x1, y1 = min(ox + DEM_SIZE, out.shape[1]), min(oy + DEM_SIZE, out.shape[0])
            if x0 >= x1 or y0 >= y1:
                continue
            out[y0:y1, x0:x1] = dem[y0 - oy: y1 - oy, x0 - ox: x1 - ox]
            found += inside
    if found == 0:
        return None
    return out


def _tile_bounds(z: int, x: int, y: int) -> tuple[float, float, float, float]:
    """Web Mercator bounds (xmin, ymin, xmax, ymax) of a tile."""
    size = 2 * EARTH_HALF / (1 << z)
    return -EARTH_HALF + x * size, EARTH_HALF - (y + 1) * size, -EARTH_HALF + (x + 1) * size, EARTH_HALF - y * size


def _write_dem(path: Path, dem: np.ndarray, x10: int, y10: int) -> None:
    """ESRI .bil + .hdr (no GDAL Python bindings needed); the coordinates are Web Mercator metres."""
    pixel = 2 * EARTH_HALF / (1 << DEM_ZOOM) / DEM_SIZE
    xmin, _ymin, _xmax, ymax = _tile_bounds(10, x10, y10)
    data = np.where(np.isnan(dem), NODATA, dem).astype("<f4")
    path.write_bytes(data.tobytes())
    path.with_suffix(".hdr").write_text(
        "\n".join([
            f"NROWS {dem.shape[0]}", f"NCOLS {dem.shape[1]}", "NBANDS 1", "NBITS 32", "PIXELTYPE FLOAT",
            "BYTEORDER I", "LAYOUT BIL",
            f"ULXMAP {xmin - (MARGIN - 0.5) * pixel:.4f}", f"ULYMAP {ymax + (MARGIN - 0.5) * pixel:.4f}",
            f"XDIM {pixel:.6f}", f"YDIM {pixel:.6f}", f"NODATA {NODATA:.0f}",
        ]) + "\n"
    )


def _run(command: list[str]) -> None:
    result = subprocess.run(command, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise RuntimeError(f"{command[0]} failed: {result.stderr.strip()[-500:]}")


def contour_tiles(terrain_path: Path, x10: int, y10: int, work: Path) -> dict[tuple[int, int, int], bytes]:
    """{(z, x, y): gzipped tile} of the z10 tile and its descendants down to MAX_ZOOM."""
    dem = mosaic(terrain_path, x10, y10)
    if dem is None:
        return {}
    filled = np.where(np.isnan(dem), np.nanmin(dem) if np.isfinite(np.nanmin(dem)) else 0.0, dem)
    smooth = np.where(np.isnan(dem), np.nan, _smooth(filled))
    shutil.rmtree(work, ignore_errors=True)
    work.mkdir(parents=True)
    dem_path = work / "dem.bil"
    _write_dem(dem_path, smooth, x10, y10)
    lines = work / "lines.gpkg"
    _run(["gdal_contour", "-q", "-f", "GPKG", "-a", "ele", "-i", str(INTERVAL_M), "-snodata", f"{NODATA:.0f}", "-nln", "contour", str(dem_path), str(lines)])
    xmin, ymin, xmax, ymax = _tile_bounds(10, x10, y10)
    layers = work / "layers.gpkg"
    for name, where, _minzoom in LAYERS:
        _run(["ogr2ogr", "-q", "-f", "GPKG", *(["-update"] if layers.exists() else []), "-a_srs", "EPSG:3857",
              "-clipsrc", f"{xmin}", f"{ymin}", f"{xmax}", f"{ymax}", "-nln", name,
              "-sql", f"SELECT CAST(ele AS INTEGER) AS ele, geom FROM contour WHERE {where}", str(layers), str(lines)])
    out_dir = work / "mvt"
    conf = {name: {"minzoom": minzoom, "maxzoom": MAX_ZOOM} for name, _where, minzoom in LAYERS}
    _run(["ogr2ogr", "-q", "-f", "MVT", str(out_dir), str(layers), "-dsco", f"MINZOOM={MIN_ZOOM}", "-dsco", f"MAXZOOM={MAX_ZOOM}",
          "-dsco", "COMPRESS=NO", "-dsco", "SIMPLIFICATION=1", "-dsco", f"CONF={json.dumps(conf)}"])
    tiles: dict[tuple[int, int, int], bytes] = {}
    for z in range(MIN_ZOOM, MAX_ZOOM + 1):
        shift = z - 10
        zoom_dir = out_dir / str(z)
        if not zoom_dir.is_dir():
            continue
        for x_dir in zoom_dir.iterdir():
            x = int(x_dir.name)
            if x >> shift != x10:
                continue
            for tile in x_dir.glob("*.pbf"):
                y = int(tile.stem)
                # Only this z10 tile's own descendants: its neighbours get their lines from their own run.
                if y >> shift == y10:
                    tiles[(z, x, y)] = gzip.compress(tile.read_bytes(), 6)
    shutil.rmtree(work, ignore_errors=True)
    return tiles


def pixel_size_m(lat: float) -> float:
    """Ground size of a DEM pixel at [lat] (for the docs and the report)."""
    return 2 * EARTH_HALF / (1 << DEM_ZOOM) / DEM_SIZE * math.cos(math.radians(lat))
