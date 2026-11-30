"""The canyon zones: tiles within ZONE_RADIUS_KM of a GPS point of a canyon (parking, start, exit...).

They come from the canyon reference (canyon-reference.json, rebuilt by the catalog job from the
catalog's geo_points), so a canyon added in the app gets its zone at the next tile build.
"""
from __future__ import annotations

import math
from collections.abc import Iterable

ZONE_RADIUS_KM = 10.0
KM_PER_DEGREE = 111.32
MAX_LAT = 85.0

EUROPE = (35.0, -10.0, 56.0, 30.0)
"""South, west, north, east of the box that gets terrain at z7-9 (most canyons are in it)."""


def tile_xy(lat: float, lon: float, z: int) -> tuple[float, float]:
    lat = max(-MAX_LAT, min(MAX_LAT, lat))
    n = 1 << z
    x = (lon + 180.0) / 360.0 * n
    y = (1.0 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2.0 * n
    return x, y


def _clamp(value: int, z: int) -> int:
    return max(0, min((1 << z) - 1, value))


def zone_tiles(points: Iterable[tuple[float, float]], z: int, radius_km: float = ZONE_RADIUS_KM) -> set[tuple[int, int]]:
    """Tiles of zoom [z] that intersect the square of half side [radius_km] around each point."""
    tiles: set[tuple[int, int]] = set()
    for lat, lon in points:
        dlat = radius_km / KM_PER_DEGREE
        dlon = radius_km / (KM_PER_DEGREE * max(math.cos(math.radians(lat)), 0.01))
        x0, y0 = tile_xy(lat + dlat, lon - dlon, z)
        x1, y1 = tile_xy(lat - dlat, lon + dlon, z)
        for x in range(_clamp(int(x0), z), _clamp(int(x1), z) + 1):
            for y in range(_clamp(int(y0), z), _clamp(int(y1), z) + 1):
                tiles.add((x, y))
    return tiles


def box_tiles(box: tuple[float, float, float, float], z: int) -> set[tuple[int, int]]:
    south, west, north, east = box
    x0, y0 = tile_xy(north, west, z)
    x1, y1 = tile_xy(south, east, z)
    return {(x, y) for x in range(_clamp(int(x0), z), _clamp(int(x1), z) + 1) for y in range(_clamp(int(y0), z), _clamp(int(y1), z) + 1)}


def all_tiles(z: int) -> set[tuple[int, int]]:
    n = 1 << z
    return {(x, y) for x in range(n) for y in range(n)}


def reference_points(reference: dict) -> list[tuple[float, float]]:
    """Every GPS point of the canyon reference ({"canyons": {id: {"points": [[lat, lon], ...]}}})."""
    points = []
    for entry in reference.get("canyons", {}).values():
        for lat, lon in entry.get("points", []):
            if -MAX_LAT <= lat <= MAX_LAT and -180.0 <= lon <= 180.0:
                points.append((float(lat), float(lon)))
    return points
