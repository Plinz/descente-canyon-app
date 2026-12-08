"""OpenStreetMap waterway network (river + stream ways from a GDAL GeoPackage) with downstream walks.

Extract the ways once from a Geofabrik PBF (GDAL OSM driver, a few minutes for France)::

    OSM_CONFIG_FILE=scripts/debit_model/osm_waterways.ini ogr2ogr -f GPKG \
        build/debit-model/osm-rivers/france-waterways.gpkg france.osm.pbf lines \
        -where "waterway IN ('river','stream')" -nln waterways -lco SPATIAL_INDEX=NO -gt 200000

Ways are drawn in the flow direction in OSM. Two ways are connected where they share a node (same
coordinates). A walk goes from a vertex to the end of its way, then continues on a way that holds the
end vertex and does not end there (a tributary joining a river in the middle of the river's way
continues on the river from that vertex).

Rivers are drawn through lakes, so a walk crosses them: ``Lakes`` measures how much of a path lies in
a lake or reservoir (``<name>-water.gpkg`` next to the waterways)::

    ogr2ogr -f GPKG build/debit-model/osm-rivers/france-water.gpkg france.osm.pbf multipolygons \
        -where "natural = 'water' OR landuse = 'reservoir'" -nln water -lco SPATIAL_INDEX=NO -gt 200000
"""
from __future__ import annotations

import math
import re
import sqlite3
import struct
import unicodedata
from dataclasses import dataclass

import numpy as np
import shapely
from scipy.spatial import cKDTree

KM_LAT = 110.574


def norm(s: str | None) -> str:
    if not s:
        return ""
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode().lower()
    s = re.sub(r"\[.*?\]|\(.*?\)", " ", s)
    s = re.sub(r"\b(le|la|les|l|de|du|des|d|el|los|las|del|rio|riu|barranco|barranc|torrent|torrente|riviere|ruisseau|ravin|vallon|ru|gave|canal|fleuve|rau|reg|rec)\b", " ", s.replace("'", " "))
    return re.sub(r"[^a-z]+", " ", s).strip()


def _wkb_line(blob: bytes) -> np.ndarray | None:
    flags = blob[3]
    envelope = (flags >> 1) & 0x07
    offset = 8 + {0: 0, 1: 32, 2: 48, 3: 48, 4: 64}[envelope]
    little = blob[offset] == 1
    order = "<" if little else ">"
    kind = struct.unpack_from(order + "I", blob, offset + 1)[0]
    if kind % 1000 != 2:
        return None
    dims = 3 if kind // 1000 in (1, 2) else (4 if kind // 1000 == 3 else 2)
    n = struct.unpack_from(order + "I", blob, offset + 5)[0]
    coords = np.frombuffer(blob, dtype=np.dtype(order + "f8"), count=n * dims, offset=offset + 9).reshape(n, dims)[:, :2]
    return coords


# A water body counts as a lake from this area, and when it is not a river drawn as an area.
MIN_LAKE_KM2 = 0.5
MIN_LAKE_WIDTH_KM = 0.15  # mean width, 2 x area / perimeter
NOT_LAKES = ("river", "canal", "stream", "ditch", "drain", "lock", "moat", "wastewater")


class Lakes:
    def __init__(self, gpkg: str):
        shapes = []
        for blob, tags in sqlite3.connect(gpkg).execute("SELECT geom, other_tags FROM water"):
            if blob is None or any(f'"water"=>"{kind}"' in (tags or "") for kind in NOT_LAKES):
                continue
            envelope = (blob[3] >> 1) & 0x07
            shape = shapely.from_wkb(bytes(blob[8 + {0: 0, 1: 32, 2: 48, 3: 48, 4: 64}[envelope]:]))
            west, south, east, north = shape.bounds
            kx = 111.320 * math.cos(math.radians((south + north) / 2))
            # Degrees to km, as if both axes had the mean scale: enough for these thresholds.
            area = shape.area * kx * KM_LAT
            if area >= MIN_LAKE_KM2 and 2 * area / (shape.length * math.sqrt(kx * KM_LAT)) >= MIN_LAKE_WIDTH_KM:
                shapes.append(shape)
        self.shapes = shapes
        for shape in shapes:
            shapely.prepare(shape)
        self.tree = shapely.STRtree(shapes)
        print(f"lakes: {len(shapes)}", flush=True)

    def km_inside(self, lon: np.ndarray, lat: np.ndarray, kx: float) -> float:
        """Kilometres of the line (lon, lat) inside a lake."""
        if len(lon) < 2 or not self.shapes:
            return 0.0
        mid_lon, mid_lat = (lon[1:] + lon[:-1]) / 2, (lat[1:] + lat[:-1]) / 2
        inside = np.zeros(len(mid_lon), dtype=bool)
        for i in self.tree.query(shapely.box(mid_lon.min(), mid_lat.min(), mid_lon.max(), mid_lat.max())):
            inside |= shapely.contains_xy(self.shapes[i], mid_lon, mid_lat)
        return float(np.sum(np.hypot(np.diff(lon) * kx, np.diff(lat) * KM_LAT)[inside]))


@dataclass
class Snap:
    way: int
    index: int
    dist_m: float


class Network:
    def __init__(self, gpkg: str, bbox: tuple[float, float, float, float] | None = None):
        con = sqlite3.connect(gpkg)
        rows = con.execute("SELECT geom, name, waterway FROM waterways").fetchall()
        lons, lats, way_of, idx = [], [], [], []
        self.names, self.kinds, self.start = [], [], [0]
        total = 0
        for blob, name, waterway in rows:
            if blob is None:
                continue
            c = _wkb_line(blob)
            if c is None or len(c) < 2:
                continue
            if bbox is not None:
                if c[:, 0].max() < bbox[0] or c[:, 0].min() > bbox[2] or c[:, 1].max() < bbox[1] or c[:, 1].min() > bbox[3]:
                    continue
            w = len(self.names)
            self.names.append(norm(name))
            self.kinds.append(1 if waterway == "river" else 0)
            lons.append(c[:, 0])
            lats.append(c[:, 1])
            total += len(c)
            self.start.append(total)
        self.lon = np.concatenate(lons)
        self.lat = np.concatenate(lats)
        self.start = np.array(self.start, dtype=np.int64)
        self.way_of = np.repeat(np.arange(len(self.names), dtype=np.int32), np.diff(self.start))
        lat_i = np.round(self.lat * 1e7).astype(np.int64) + 900_000_000
        lon_i = np.round(self.lon * 1e7).astype(np.int64) + 1_800_000_000
        self.key = (lat_i << 32) | lon_i
        self.order = np.argsort(self.key, kind="stable")
        self.sorted_key = self.key[self.order]
        self.lat0 = float(np.median(self.lat))
        self.kx = 111.320 * math.cos(math.radians(self.lat0))
        self.tree = cKDTree(np.column_stack([self.lon * self.kx, self.lat * KM_LAT]))
        print(f"network: {len(self.names)} ways, {len(self.lon)} vertices", flush=True)

    def way_range(self, way: int) -> tuple[int, int]:
        return int(self.start[way]), int(self.start[way + 1])

    def snap(self, lon: float, lat: float, radius_m: float, names: set[str] = frozenset(), prefer_river: bool = False) -> Snap | None:
        """Nearest vertex within radius; a way whose name is in ``names`` wins when one is within radius."""
        x, y = lon * self.kx, lat * KM_LAT
        hits = self.tree.query_ball_point([x, y], radius_m / 1000.0)
        if not hits:
            return None
        hits = np.array(hits)
        d = np.hypot(self.lon[hits] * self.kx - x, self.lat[hits] * KM_LAT - y) * 1000
        ways = self.way_of[hits]
        score = d.copy()
        if names:
            named = np.array([self.names[w] in names or any(n and (n in self.names[w].split() or self.names[w] in n.split()) for n in names) if self.names[w] else False for w in ways])
            score = np.where(named, d - 10_000, d)
        if prefer_river:
            score = score - np.array([self.kinds[w] for w in ways]) * 50
        best = int(np.argmin(score))
        v = int(hits[best])
        return Snap(int(self.way_of[v]), v - int(self.start[self.way_of[v]]), float(d[best]))

    def _continuations(self, vertex: int, current_way: int) -> list[tuple[int, int]]:
        k = self.key[vertex]
        lo = np.searchsorted(self.sorted_key, k, "left")
        hi = np.searchsorted(self.sorted_key, k, "right")
        out = []
        for j in self.order[lo:hi]:
            w = int(self.way_of[j])
            if w == current_way:
                continue
            a, b = self.way_range(w)
            if j < b - 1:  # the way goes on downstream from this vertex
                out.append((w, int(j - a)))
        return out

    def walk(self, snap: Snap, max_km: float = 150.0) -> list[tuple[int, int, int, float]]:
        """Downstream path as (way, from index, to index, km at the start of the piece)."""
        pieces = []
        way, index, km = snap.way, snap.index, 0.0
        seen = set()
        while km < max_km and (way, index) not in seen:
            seen.add((way, index))
            a, b = self.way_range(way)
            seg_lon, seg_lat = self.lon[a + index:b], self.lat[a + index:b]
            length = float(np.sum(np.hypot(np.diff(seg_lon) * self.kx, np.diff(seg_lat) * KM_LAT)))
            pieces.append((way, index, b - a - 1, km))
            km += length
            nxt = self._continuations(b - 1, way)
            if not nxt:
                break
            name = self.names[way]
            nxt.sort(key=lambda t: (-(self.names[t[0]] == name and name != ""), -self.kinds[t[0]], t[1]))
            way, index = nxt[0]
        return pieces

    def line(self, way: int, i0: int, i1: int) -> tuple[np.ndarray, np.ndarray]:
        a, _ = self.way_range(way)
        return self.lon[a + i0:a + i1 + 1], self.lat[a + i0:a + i1 + 1]

    def km_along(self, way: int, i0: int, i1: int) -> float:
        a, _ = self.way_range(way)
        lon, lat = self.lon[a + i0:a + i1 + 1], self.lat[a + i0:a + i1 + 1]
        return float(np.sum(np.hypot(np.diff(lon) * self.kx, np.diff(lat) * KM_LAT)))
