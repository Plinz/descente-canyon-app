"""The extras set: points of the detail tiles copied into lower zooms.

Protomaps puts the hamlets, localities and peaks in the z13 tiles and the huts, springs, passes and
caves in the z15 tiles only: a topo map names them earlier. The extras tiles hold copies of them, in
layers with the same names and properties ("places", "pois"), so the app's style draws them with the
same rules one or two zooms earlier:

    z12  peaks and minor places of the z13 tiles
    z13  huts, shelters, springs, passes, caves, viewpoints, camp sites of the z15 tiles
    z14  the same points again (from z15)
"""
from __future__ import annotations

import gzip
from collections import defaultdict
from collections.abc import Callable
from pathlib import Path

from . import mbtiles
from .mvt import Layer, Point, read_points, write_tile

MINOR_PLACES = {"hamlet", "locality", "isolated_dwelling", "farm", "neighbourhood", "suburb"}
PEAKS = {"peak", "volcano"}
OUTDOOR_POIS = {"alpine_hut", "wilderness_hut", "shelter", "spring", "saddle", "cave_entrance", "viewpoint", "camp_site"}
KEPT_PROPERTIES = ("kind", "kind_detail", "name", "elevation", "min_zoom", "population_rank", "sort_key")
TARGETS: tuple[tuple[int, int, str], ...] = (
    # (source zoom, target zoom, what)
    (13, 12, "peaks+places"),
    (15, 13, "pois"),
    (15, 14, "pois"),
)


def _selected(layer_name: str, properties: dict, what: str) -> bool:
    kind = properties.get("kind")
    if what == "peaks+places":
        if layer_name == "pois":
            return kind in PEAKS
        return layer_name == "places" and properties.get("kind_detail") in MINOR_PLACES
    return layer_name == "pois" and kind in OUTDOOR_POIS


def _decompress(data: bytes) -> bytes:
    return gzip.decompress(data) if data[:2] == b"\x1f\x8b" else data


def build(detail_path: Path, writer: mbtiles.Writer, progress: Callable[[str], None] = lambda _m: None) -> dict[int, int]:
    """Writes the extras tiles from the detail set; returns {zoom: tiles written}."""
    written: dict[int, int] = {}
    for source_zoom, target_zoom, what in TARGETS:
        shift = source_zoom - target_zoom
        factor = 1 << shift
        buckets: dict[tuple[int, int], dict[str, Layer]] = defaultdict(dict)
        for x, y, data in mbtiles.iter_tiles(detail_path, source_zoom):
            layers = read_points(_decompress(data), {"pois", "places"})
            for name, layer in layers.items():
                extent = layer.extent
                for point in layer.points:
                    # Points of the tile buffer belong to the neighbour tile (where they are inside).
                    if not (0 <= point.x < extent and 0 <= point.y < extent):
                        continue
                    if not _selected(name, point.properties, what):
                        continue
                    target = (x >> shift, y >> shift)
                    tx = ((x % factor) * extent + point.x) // factor
                    ty = ((y % factor) * extent + point.y) // factor
                    out = buckets[target].setdefault(name, Layer(name, extent))
                    props = {k: point.properties[k] for k in KEPT_PROPERTIES if point.properties.get(k) is not None}
                    out.points.append(Point(tx, ty, props))
        for (tx, ty), layers in buckets.items():
            writer.put(target_zoom, tx, ty, gzip.compress(write_tile(list(layers.values())), 6))
        written[target_zoom] = len(buckets)
        progress(f"extras z{target_zoom}: {len(buckets)} tiles from z{source_zoom}")
    return written
