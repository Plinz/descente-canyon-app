"""Map tile sets: PMTiles reading, MVT points, extras, contours, the tile job and the /tiles route."""
from __future__ import annotations

import gzip
import io
import json
import math
import struct
from pathlib import Path

import numpy as np
import pytest
from fastapi.testclient import TestClient

from dcserver import manifest
from dcserver.api import create_app
from dcserver.tiles import build, contours, extras, mbtiles, mvt
from dcserver.tiles.pmtiles import RemoteArchive, id_to_zxy, zxy_to_id
from dcserver.tiles.zones import tile_xy, zone_tiles


# ---------------------------------------------------------------------------------------------- helpers

def _varint(value: int) -> bytes:
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        out.append(byte | (0x80 if value else 0))
        if not value:
            return bytes(out)


def _directory(entries: list[tuple[int, int, int, int]]) -> bytes:
    """entries: (tile id, run length, length, offset), sorted by id."""
    out = bytearray(_varint(len(entries)))
    last = 0
    for tile_id, *_ in entries:
        out += _varint(tile_id - last)
        last = tile_id
    for _, run, _, _ in entries:
        out += _varint(run)
    for _, _, length, _ in entries:
        out += _varint(length)
    for index, (_, _, length, offset) in enumerate(entries):
        previous = entries[index - 1] if index else None
        out += _varint(0 if previous and offset == previous[3] + previous[2] else offset + 1)
    return gzip.compress(bytes(out))


def make_pmtiles(tiles: dict[int, bytes], *, runs: dict[int, int] | None = None, leaf_size: int = 0, tile_type: int = 1) -> bytes:
    """A PMTiles v3 archive of [tiles] ({tile id: data}); [runs] repeats a tile's data over the next ids;
    with [leaf_size] the entries go to leaf directories of that size."""
    runs = runs or {}
    data = bytearray()
    entries = []
    for tile_id in sorted(tiles):
        entries.append((tile_id, runs.get(tile_id, 1), len(tiles[tile_id]), len(data)))
        data += tiles[tile_id]
    leaves = bytearray()
    if leaf_size:
        root_entries = []
        for start in range(0, len(entries), leaf_size):
            chunk = _directory(entries[start: start + leaf_size])
            root_entries.append((entries[start][0], 0, len(chunk), len(leaves)))
            leaves += chunk
        root = _directory(root_entries)
    else:
        root = _directory(entries)
    root_offset = 127
    leaf_offset = root_offset + len(root)
    data_offset = leaf_offset + len(leaves)
    header = b"PMTiles" + bytes([3]) + struct.pack(
        "<11Q", root_offset, len(root), 0, 0, leaf_offset, len(leaves), data_offset, len(data), len(entries), len(entries), len(entries)
    ) + bytes([1, 2, 2 if tile_type == 1 else 1, tile_type, 0, 15]) + bytes(127 - 102)
    assert len(header) == 127
    return header + bytes(root) + bytes(leaves) + bytes(data)


def archive_of(blob: bytes) -> RemoteArchive:
    def opener(request) -> bytes:
        start, end = request.headers["Range"].removeprefix("bytes=").split("-")
        return blob[int(start): int(end) + 1]

    return RemoteArchive("https://example.test/planet.pmtiles", "test", opener=opener, retries=0)


def point_tile(layers: dict[str, list[tuple[int, int, dict]]]) -> bytes:
    return mvt.write_tile([mvt.Layer(name, points=[mvt.Point(x, y, props) for x, y, props in points]) for name, points in layers.items()])


def terrarium_webp(elevation: np.ndarray) -> bytes:
    from PIL import Image

    value = elevation + 32768.0
    r = np.floor(value / 256.0)
    g = np.floor(value - r * 256.0)
    b = np.floor((value - r * 256.0 - g) * 256.0)
    image = Image.fromarray(np.dstack([r, g, b]).astype(np.uint8), "RGB")
    out = io.BytesIO()
    image.save(out, "WEBP", lossless=True)
    return out.getvalue()


# ---------------------------------------------------------------------------------------------- unit

def test_tile_ids_follow_the_spec() -> None:
    assert [zxy_to_id(0, 0, 0), zxy_to_id(1, 0, 0), zxy_to_id(1, 0, 1), zxy_to_id(1, 1, 1), zxy_to_id(1, 1, 0)] == [0, 1, 2, 3, 4]
    assert zxy_to_id(2, 0, 0) == 5
    for z, x, y in [(3, 5, 2), (12, 2044, 1516), (15, 17012, 11920)]:
        assert id_to_zxy(zxy_to_id(z, x, y)) == (z, x, y)


@pytest.mark.parametrize("leaf_size", [0, 2])
def test_remote_archive_fetches_wanted_tiles_only(leaf_size: int) -> None:
    tiles = {zxy_to_id(2, x, y): f"t{x}{y}".encode() for x in range(4) for y in range(4)}
    sea = zxy_to_id(3, 0, 0)
    tiles[sea] = b"sea"
    archive = archive_of(make_pmtiles(tiles, runs={sea: 5}, leaf_size=leaf_size))
    wanted = sorted([zxy_to_id(2, 1, 2), zxy_to_id(2, 3, 3), sea + 3, zxy_to_id(3, 7, 7)])
    got: dict[int, bytes] = {}

    count = archive.fetch(wanted, got.__setitem__)

    assert count == 3
    assert got == {zxy_to_id(2, 1, 2): b"t12", zxy_to_id(2, 3, 3): b"t33", sea + 3: b"sea"}


def test_point_tiles_round_trip() -> None:
    data = point_tile({"pois": [(10, 20, {"kind": "peak", "name": "Pic", "elevation": 1995, "min_zoom": 14}),
                                (-5, 4100, {"kind": "spring", "low": -3, "ratio": 0.5, "ok": True})]})

    layers = mvt.read_points(data, {"pois"})

    points = layers["pois"].points
    assert [(p.x, p.y) for p in points] == [(10, 20), (-5, 4100)]
    assert points[0].properties == {"kind": "peak", "name": "Pic", "elevation": 1995, "min_zoom": 14}
    assert points[1].properties == {"kind": "spring", "low": -3, "ratio": 0.5, "ok": True}


def test_zone_tiles_cover_the_radius() -> None:
    lat, lon = 44.0, 7.0
    tiles = zone_tiles([(lat, lon)], 12)
    x, y = tile_xy(lat, lon, 12)
    assert (int(x), int(y)) in tiles
    # 10 km at z12 (about 7 km per tile at this latitude): 3 to 5 tiles a side.
    side = int(math.isqrt(len(tiles)))
    assert 3 <= side <= 5


def test_extras_copy_points_into_lower_zooms(tmp_path: Path) -> None:
    detail = tmp_path / "detail.mbtiles"
    writer = mbtiles.Writer(detail)
    # z13 tile (4265, 2979): its z12 parent is (2132, 1489), it is the parent's bottom right quarter.
    writer.put(13, 4265, 2979, gzip.compress(point_tile({
        "pois": [(100, 200, {"kind": "peak", "name": "Tête de Piné", "elevation": 1053}), (50, 50, {"kind": "bench"})],
        "places": [(4000, 10, {"kind": "locality", "kind_detail": "hamlet", "name": "Gand"}),
                   (300, 300, {"kind": "locality", "kind_detail": "village", "name": "Breil"}),
                   (-20, 10, {"kind": "locality", "kind_detail": "hamlet", "name": "Buffer"})],
    })))
    writer.put(15, 17062, 11917, gzip.compress(point_tile({
        "pois": [(2048, 1024, {"kind": "alpine_hut", "name": "Refuge", "elevation": 1903}), (8, 8, {"kind": "drinking_water"})],
    })))
    writer.close()
    out = mbtiles.Writer(tmp_path / "extras.mbtiles")

    written = extras.build(detail, out)
    out.close()

    assert written == {12: 1, 13: 1, 14: 1}
    z12 = mvt.read_points(gzip.decompress(mbtiles.read_tile(tmp_path / "extras.mbtiles", 12, 2132, 1489)), {"pois", "places"})
    assert [(p.x, p.y, p.properties["name"]) for p in z12["pois"].points] == [(2048 + 50, 2048 + 100, "Tête de Piné")]
    assert [p.properties["name"] for p in z12["places"].points] == ["Gand"]
    z13 = mvt.read_points(gzip.decompress(mbtiles.read_tile(tmp_path / "extras.mbtiles", 13, 17062 >> 2, 11917 >> 2)), {"pois"})
    hut = z13["pois"].points[0]
    assert hut.properties["kind"] == "alpine_hut"
    assert (hut.x, hut.y) == (((17062 % 4) * 4096 + 2048) // 4, ((11917 % 4) * 4096 + 1024) // 4)


@pytest.mark.skipif(not contours.gdal_available(), reason="GDAL command line tools are not installed")
def test_contours_of_a_cone(tmp_path: Path) -> None:
    terrain = tmp_path / "terrain.mbtiles"
    writer = mbtiles.Writer(terrain)
    x10, y10 = 532, 372
    size = 4 * contours.DEM_SIZE
    yy, xx = np.mgrid[0:size, 0:size]
    cone = 1500.0 - np.hypot(xx - size / 2, yy - size / 2) * 0.4
    for dx in range(4):
        for dy in range(4):
            block = cone[dy * 512:(dy + 1) * 512, dx * 512:(dx + 1) * 512]
            writer.put(12, x10 * 4 + dx, y10 * 4 + dy, terrarium_webp(block))
    writer.close()

    tiles = contours.contour_tiles(terrain, x10, y10, tmp_path / "work")

    assert (10, x10, y10) in tiles
    assert all(x >> (z - 10) == x10 and y >> (z - 10) == y10 for z, x, y in tiles)
    top = gzip.decompress(tiles[(10, x10, y10)])
    assert b"c100" in top and b"c10" not in top.replace(b"c100", b"")
    assert any(b"c10" in gzip.decompress(data) for (z, _x, _y), data in tiles.items() if z == 14)


# ---------------------------------------------------------------------------------------------- route

def test_tile_route_serves_gzip_tiles_and_404s(settings) -> None:
    writer = mbtiles.Writer(build.tileset_path(settings, "detail"))
    writer.put(14, 8532, 5959, gzip.compress(b"vector"))
    writer.close()
    writer = mbtiles.Writer(build.tileset_path(settings, "terrain"))
    writer.put(12, 2044, 1516, b"RIFFwebp")
    writer.close()
    client = TestClient(create_app(settings))

    vector = client.get("/tiles/detail/14/8532/5959.pbf")
    image = client.get("/tiles/terrain/12/2044/1516.webp")
    missing = client.get("/tiles/detail/14/8532/5960.pbf")
    wrong = client.get("/tiles/detail/14/8532/5959.png")
    unknown = client.get("/tiles/osm/1/0/0.pbf")

    assert vector.status_code == 200
    assert vector.headers["content-encoding"] == "gzip" and vector.content == b"vector"
    assert vector.headers["content-type"] == "application/x-protobuf"
    assert "max-age" in vector.headers["cache-control"]
    assert image.status_code == 200 and image.headers["content-type"] == "image/webp" and "content-encoding" not in image.headers
    assert missing.status_code == 404 and "max-age=3600" in missing.headers["cache-control"]
    assert wrong.status_code == 404 and unknown.status_code == 404


# ---------------------------------------------------------------------------------------------- job

def _reference(settings, points: list[list[float]]) -> None:
    settings.canyon_reference_path.write_text(json.dumps({"canyons": {"21": {"name": "T", "points": points}}}), encoding="utf-8")


def test_tile_job_builds_every_set_and_switches_the_feature_on(settings, monkeypatch, public_key) -> None:
    lat, lon = 43.96, 7.50
    _reference(settings, [[lat, lon]])
    vector: dict[int, bytes] = {zxy_to_id(z, 0, 0): gzip.compress(b"low") for z in (0,)}
    for z in range(10, 16):
        x, y = tile_xy(lat, lon, z)
        props = {"kind": "peak", "name": "P", "elevation": 1000} if z == 13 else {"kind": "spring"}
        vector[zxy_to_id(z, int(x), int(y))] = gzip.compress(point_tile({"pois": [(100, 100, props)]}))
    cone = np.full((512, 512), 800.0) + np.arange(512)[None, :] * 0.5
    x12, y12 = tile_xy(lat, lon, 12)
    terrain = {zxy_to_id(12, int(x12), int(y12)): terrarium_webp(cone), zxy_to_id(0, 0, 0): terrarium_webp(cone)}
    archives = {"basemap": archive_of(make_pmtiles(vector, leaf_size=3)), "terrain": archive_of(make_pmtiles(terrain, tile_type=4))}
    monkeypatch.setattr(build, "RemoteArchive", lambda url, _ua: archives["terrain" if "terrain" in url else "basemap"])
    monkeypatch.setattr(build, "MIN_FREE_BYTES", 0)
    parts = build.PARTS if contours.gdal_available() else ("base", "detail", "terrain", "extras")

    report = build.run(settings, parts, protomaps_url="https://example.test/basemap.pmtiles",
                       terrain_url="https://example.test/terrain.pmtiles", log=lambda _m: None)

    assert "aborted" not in report, report
    assert report["base"]["tiles"] == 1 and report["detail"]["tiles"] == 6
    assert report["terrain"]["tiles"] == 2
    assert report["extras"]["tiles"] >= 2
    if contours.gdal_available():
        assert report["contours"]["tiles"] > 0
        assert report["feature"] == "switched on"
        assert manifest.read_published_payload(settings.v1_dir, public_key)["features"]["mapTiles"] is True
        # A second run fetches no terrain again and keeps the feature as the operator leaves it.
        with build.publication_lock(settings.lock_path):
            state = manifest.load_state(settings)
            state["features"]["mapTiles"] = False
            manifest.publish(settings, state)
        again = build.run(settings, ("terrain", "contours"), terrain_url="https://example.test/terrain.pmtiles", log=lambda _m: None)
        assert again["terrain"]["new"] == 0 and again["contours"]["new"] == 0
        assert again["feature"] == "kept off"


def test_tile_job_needs_the_canyon_reference(settings) -> None:
    settings.canyon_reference_path.unlink()

    report = build.run(settings, ("base",), log=lambda _m: None)

    assert report["aborted"] == "NO_REFERENCE"


def test_offline_style_lists_the_app_sources(settings) -> None:
    import dataclasses

    repo = Path(__file__).resolve().parents[2]
    settings = dataclasses.replace(settings, repo_dir=repo, public_url="https://example.org")
    client = TestClient(create_app(settings))

    response = client.get("/tiles/offline-style.json")

    assert response.status_code == 200
    style = response.json()
    assert style["layers"] == []
    assert set(style["sources"]) == {"base", "detail", "terrain", "contours", "extras"}
    assert style["sources"]["detail"]["tiles"] == ["https://example.org/tiles/detail/{z}/{x}/{y}.pbf"]
