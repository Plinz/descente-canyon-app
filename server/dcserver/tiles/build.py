"""The tile job (`dcserver job tiles`, monthly timer dc-tiles.timer).

    base      refetched from the latest Protomaps daily build each run (OSM changes)
    detail    the same, for the zones of the current canyon reference
    terrain   kept; only the tiles it lacks are fetched (new zones)
    contours  kept; only the z10 tiles not done yet are computed (new zones)
    extras    rebuilt from the new detail set

Each set is written next to the live one (<name>.mbtiles.part) and renamed over it when complete, so
the API keeps serving the previous file meanwhile. The first complete build switches the manifest's
`mapTiles` feature on: the app then uses the server's map; `dcserver manifest feature mapTiles off`
switches it back to the online OpenTopoMap tiles (the job never switches it on again).
"""
from __future__ import annotations

import concurrent.futures
import contextlib
import fcntl
import json
import os
import shutil
import threading
import time
import urllib.request
from collections import defaultdict
from collections.abc import Callable, Iterator
from pathlib import Path
from typing import Any

from .. import manifest
from ..config import Settings
from ..publish import publication_lock
from . import contours, extras, mbtiles
from .pmtiles import RemoteArchive, id_to_zxy, zxy_to_id
from .zones import EUROPE, all_tiles, box_tiles, reference_points, zone_tiles

PARTS = ("base", "detail", "terrain", "contours", "extras")
PROTOMAPS_BUILDS = "https://build-metadata.protomaps.dev/builds.json"
PROTOMAPS_BASE = "https://build.protomaps.com/"
MAPTERHORN_PLANET = "https://download.mapterhorn.com/planet.pmtiles"
FEATURE = "mapTiles"
BASE_ZOOMS = range(0, 10)
DETAIL_ZOOMS = range(10, 16)
TERRAIN_PLANET_ZOOMS = range(0, 7)
TERRAIN_EUROPE_ZOOMS = range(7, 10)
TERRAIN_ZONE_ZOOMS = range(10, 13)
MIN_FREE_BYTES = 6 * 1024**3
"""Free space the job wants before writing a new base or detail set (the old one stays meanwhile)."""
WORKERS = 6


class TilesAborted(RuntimeError):
    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code


def tiles_dir(settings: Settings) -> Path:
    return settings.data_dir / "tiles"


def tileset_path(settings: Settings, name: str) -> Path:
    return tiles_dir(settings) / f"{name}.mbtiles"


@contextlib.contextmanager
def _job_lock(path: Path) -> Iterator[None]:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("a+") as handle:
        try:
            fcntl.flock(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as exc:
            raise TilesAborted("ALREADY_RUNNING", "another tile job holds the lock") from exc
        try:
            yield
        finally:
            fcntl.flock(handle.fileno(), fcntl.LOCK_UN)


def latest_protomaps_url(user_agent: str) -> str:
    request = urllib.request.Request(PROTOMAPS_BUILDS, headers={"User-Agent": user_agent})
    with urllib.request.urlopen(request, timeout=60) as response:
        builds = json.loads(response.read())
    keys = sorted(build["key"] for build in builds if str(build.get("key", "")).endswith(".pmtiles"))
    if not keys:
        raise TilesAborted("NO_BASEMAP_BUILD", "the Protomaps build list is empty")
    return PROTOMAPS_BASE + keys[-1]


def _groups(tiles_by_zoom: dict[int, set[tuple[int, int]]], group_zoom: int = 8) -> list[list[int]]:
    """Sorted tile ids, split by ancestor at [group_zoom]: each group is a contiguous stretch of the
    archive, fetched with few requests."""
    groups: dict[tuple[int, int, int], list[int]] = defaultdict(list)
    for z, tiles in tiles_by_zoom.items():
        shift = max(z - group_zoom, 0)
        for x, y in tiles:
            groups[(z, x >> shift, y >> shift)].append(zxy_to_id(z, x, y))
    return sorted((sorted(ids) for ids in groups.values()), key=lambda ids: ids[0])


def _fetch_into(archive: RemoteArchive, writer: mbtiles.Writer, tiles_by_zoom: dict[int, set[tuple[int, int]]],
                skip_existing: bool = False, log: Callable[[str], None] = print, group_zoom: int = 8) -> int:
    lock = threading.Lock()
    if skip_existing:
        tiles_by_zoom = {z: {(x, y) for x, y in tiles if not writer.has(z, x, y)} for z, tiles in tiles_by_zoom.items()}

    def write(tile_id: int, data: bytes) -> None:
        z, x, y = id_to_zxy(tile_id)
        with lock:
            writer.put(z, x, y, data)

    groups = _groups(tiles_by_zoom, group_zoom)
    done = 0
    with concurrent.futures.ThreadPoolExecutor(WORKERS) as pool:
        for index, count in enumerate(pool.map(lambda ids: archive.fetch(ids, write), groups)):
            done += count
            if index % 500 == 499:
                log(f"  {index + 1}/{len(groups)} groups, {done} tiles, {archive.bytes_fetched / 2**20:.0f} MiB")
    with lock:
        writer.flush()
    return done


def _replace(part: Path, target: Path) -> None:
    os.replace(part, target)


def _check_free_space(path: Path, needed: int) -> None:
    path.mkdir(parents=True, exist_ok=True)
    free = shutil.disk_usage(path).free
    if free < needed:
        raise TilesAborted("DISK_FULL", f"{free / 2**30:.1f} GiB free in {path}, the job wants {needed / 2**30:.1f}")


def _zones(points: list[tuple[float, float]], zooms: range) -> dict[int, set[tuple[int, int]]]:
    return {z: zone_tiles(points, z) for z in zooms}


def _set_report(path: Path, started: float, fetched: int | None = None) -> dict[str, Any]:
    counts = mbtiles.count_tiles(path)
    return {
        "tiles": sum(n for n, _size in counts.values()),
        "bytes": sum(size for _n, size in counts.values()),
        "zooms": {str(z): n for z, (n, _size) in sorted(counts.items())},
        "seconds": round(time.time() - started),
        **({"new": fetched} if fetched is not None else {}),
    }


def run(settings: Settings, parts: tuple[str, ...] = PARTS, *, protomaps_url: str | None = None,
        terrain_url: str | None = None, log: Callable[[str], None] = print) -> dict[str, Any]:
    report: dict[str, Any] = {"parts": list(parts)}
    try:
        with _job_lock(settings.data_dir / "tiles.lock"):
            _run(settings, parts, protomaps_url, terrain_url, report, log)
    except TilesAborted as exc:
        report["aborted"] = exc.code
        report["error"] = str(exc)
    return report


def _run(settings: Settings, parts: tuple[str, ...], protomaps_url: str | None, terrain_url: str | None,
         report: dict[str, Any], log: Callable[[str], None]) -> None:
    unknown = set(parts) - set(PARTS)
    if unknown:
        raise TilesAborted("BAD_PARTS", f"unknown parts {sorted(unknown)}")
    reference_path = settings.canyon_reference_path
    if not reference_path.exists():
        raise TilesAborted("NO_REFERENCE", f"{reference_path} is missing: run the catalog job first")
    points = reference_points(json.loads(reference_path.read_text(encoding="utf-8")))
    if not points:
        raise TilesAborted("NO_POINTS", "the canyon reference has no GPS point")
    report["points"] = len(points)
    out = tiles_dir(settings)
    out.mkdir(parents=True, exist_ok=True)

    if "base" in parts or "detail" in parts:
        url = protomaps_url or latest_protomaps_url(settings.user_agent)
        archive = RemoteArchive(url, settings.user_agent)
        if archive.tile_type != 1:
            raise TilesAborted("BAD_BASEMAP", f"{url} does not hold vector tiles")
        report["basemap"] = url
        metadata = {"name": "Descente-Canyon basemap", "format": "pbf", "attribution": "© OpenStreetMap, Protomaps",
                    "source": url}
        for name, zooms in (("base", BASE_ZOOMS), ("detail", DETAIL_ZOOMS)):
            if name not in parts:
                continue
            _check_free_space(out, MIN_FREE_BYTES)
            started = time.time()
            wanted = {z: all_tiles(z) for z in zooms} if name == "base" else _zones(points, zooms)
            log(f"{name}: {sum(len(t) for t in wanted.values())} tiles wanted from {url}")
            part = out / f"{name}.mbtiles.part"
            part.unlink(missing_ok=True)
            writer = mbtiles.Writer(part, {**metadata, "minzoom": str(zooms.start), "maxzoom": str(zooms.stop - 1)})
            # The whole planet at low zooms: big groups (the archive stores them in a row), few requests.
            _fetch_into(archive, writer, wanted, log=log, group_zoom=4 if name == "base" else 8)
            writer.close()
            _replace(part, tileset_path(settings, name))
            report[name] = _set_report(tileset_path(settings, name), started)
            log(f"{name}: {report[name]['tiles']} tiles, {report[name]['bytes'] / 2**30:.2f} GiB")

    if "terrain" in parts:
        started = time.time()
        url = terrain_url or MAPTERHORN_PLANET
        archive = RemoteArchive(url, settings.user_agent)
        wanted = {z: all_tiles(z) for z in TERRAIN_PLANET_ZOOMS}
        wanted.update({z: box_tiles(EUROPE, z) for z in TERRAIN_EUROPE_ZOOMS})
        wanted.update(_zones(points, TERRAIN_ZONE_ZOOMS))
        live = tileset_path(settings, "terrain")
        part = out / "terrain.mbtiles.part"
        part.unlink(missing_ok=True)
        if live.exists():
            shutil.copyfile(live, part)
        writer = mbtiles.Writer(part, {"name": "Descente-Canyon terrain", "format": "webp", "encoding": "terrarium",
                                       "attribution": "Mapterhorn", "source": url, "minzoom": "0", "maxzoom": "12"})
        fetched = _fetch_into(archive, writer, wanted, skip_existing=live.exists(), log=log, group_zoom=4)
        writer.close()
        _replace(part, live)
        report["terrain"] = _set_report(live, started, fetched)
        log(f"terrain: {fetched} new tiles")

    if "contours" in parts:
        if not contours.gdal_available():
            raise TilesAborted("NO_GDAL", "gdal_contour and ogr2ogr are needed for the contours")
        terrain = tileset_path(settings, "terrain")
        if not terrain.exists():
            raise TilesAborted("NO_TERRAIN", "the contours need the terrain set")
        started = time.time()
        live = tileset_path(settings, "contours")
        part = out / "contours.mbtiles.part"
        part.unlink(missing_ok=True)
        if live.exists():
            shutil.copyfile(live, part)
        writer = mbtiles.Writer(part, {"name": "Descente-Canyon contours", "format": "pbf", "attribution": "Mapterhorn",
                                       "minzoom": str(contours.MIN_ZOOM), "maxzoom": str(contours.MAX_ZOOM)})
        writer.connection.execute("CREATE TABLE IF NOT EXISTS done_z10 (x INTEGER, y INTEGER, PRIMARY KEY (x, y))")
        done = {(x, y) for x, y in writer.connection.execute("SELECT x, y FROM done_z10")}
        todo = sorted(zone_tiles(points, 10) - done)
        log(f"contours: {len(todo)} z10 tiles to compute ({len(done)} done before)")
        work = out / "contours-work"
        for index, (x10, y10) in enumerate(todo):
            for (z, x, y), data in contours.contour_tiles(terrain, x10, y10, work).items():
                writer.put(z, x, y, data)
            writer.flush()
            writer.connection.execute("INSERT OR IGNORE INTO done_z10 VALUES (?, ?)", (x10, y10))
            writer.connection.commit()
            if index % 50 == 49:
                log(f"  contours {index + 1}/{len(todo)}")
        writer.close()
        _replace(part, live)
        report["contours"] = _set_report(live, started, len(todo))

    if "extras" in parts:
        detail = tileset_path(settings, "detail")
        if not detail.exists():
            raise TilesAborted("NO_DETAIL", "the extras need the detail set")
        started = time.time()
        part = out / "extras.mbtiles.part"
        part.unlink(missing_ok=True)
        writer = mbtiles.Writer(part, {"name": "Descente-Canyon extras", "format": "pbf", "attribution": "© OpenStreetMap, Protomaps",
                                       "minzoom": "12", "maxzoom": "14"})
        extras.build(detail, writer, progress=log)
        writer.close()
        _replace(part, tileset_path(settings, "extras"))
        report["extras"] = _set_report(tileset_path(settings, "extras"), started)

    report["free_bytes"] = shutil.disk_usage(out).free
    if all(tileset_path(settings, name).exists() for name in PARTS):
        report["feature"] = _switch_on(settings)


def _switch_on(settings: Settings) -> str:
    """Switches `mapTiles` on in the manifest, the first time only: once the feature is in the saved
    state (on, or off by an operator), the job leaves it as it is."""
    if settings.signing_key_path is None:
        return "unsigned"
    with publication_lock(settings.lock_path):
        state = manifest.load_state(settings)
        if FEATURE in state["features"]:
            return "on" if state["features"][FEATURE] else "kept off"
        state["features"][FEATURE] = True
        manifest.publish(settings, state)
        return "switched on"


def status(settings: Settings) -> dict[str, Any]:
    out: dict[str, Any] = {}
    for name in PARTS:
        path = tileset_path(settings, name)
        if path.exists():
            counts = mbtiles.count_tiles(path)
            out[name] = {"tiles": sum(n for n, _ in counts.values()), "bytes": path.stat().st_size,
                         "modified": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(path.stat().st_mtime))}
        else:
            out[name] = None
    return out
