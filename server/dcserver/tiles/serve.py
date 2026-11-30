"""GET /tiles/<set>/{z}/{x}/{y}.<ext>: one tile of a set, as MapLibre asks for it.

Vector tiles are stored gzipped and sent as such (Content-Encoding: gzip); a missing tile is a 404,
which MapLibre draws as an empty tile (outside the zones, the base set shows through).
"""
from __future__ import annotations

import importlib.util
import json
from dataclasses import dataclass

from fastapi.responses import Response

from ..config import Settings
from . import mbtiles
from .build import tileset_path

MAX_ZOOM = 16
MISSING_MAX_AGE = 3600


@dataclass(frozen=True)
class TileSet:
    extension: str
    media_type: str
    max_age: int


TILESETS = {
    "base": TileSet("pbf", "application/x-protobuf", 7 * 86400),
    "detail": TileSet("pbf", "application/x-protobuf", 7 * 86400),
    "extras": TileSet("pbf", "application/x-protobuf", 7 * 86400),
    "terrain": TileSet("webp", "image/webp", 30 * 86400),
    "contours": TileSet("pbf", "application/x-protobuf", 30 * 86400),
}


STYLE_SCRIPT = "scripts/map/build_topo_style.py"
"""The app's style generator, in the repository the server runs from (one definition of the sources)."""
_offline_style: dict[str, bytes] = {}


def offline_style_response(settings: Settings) -> Response:
    """GET /tiles/offline-style.json: the sources of the app's topo style and no layer. The app
    downloads a canyon's area for offline use with it (MapLibre fetches a region's style over HTTP,
    not from the APK), and draws with its own style, whose tile addresses are the same."""
    body = _offline_style.get(settings.public_url)
    if body is None:
        script = settings.repo_dir / STYLE_SCRIPT
        if not script.exists():
            return Response(status_code=404, headers={"Cache-Control": "no-store"})
        spec = importlib.util.spec_from_file_location("dc_topo_style", script)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        sources = module.style(f"{settings.public_url}/tiles")["sources"]
        body = json.dumps({"version": 8, "name": "Descente-Canyon offline download", "sources": sources, "layers": []},
                          separators=(",", ":")).encode("utf-8")
        _offline_style[settings.public_url] = body
    return Response(body, media_type="application/json", headers={"Cache-Control": "public, max-age=86400"})


def _missing() -> Response:
    return Response(status_code=404, headers={"Cache-Control": f"public, max-age={MISSING_MAX_AGE}"})


def tile_response(settings: Settings, tileset: str, z: int, x: int, name: str) -> Response:
    spec = TILESETS.get(tileset)
    stem, _dot, extension = name.partition(".")
    if spec is None or extension != spec.extension or not stem.isdigit():
        return Response(status_code=404, headers={"Cache-Control": "no-store"})
    y = int(stem)
    if not (0 <= z <= MAX_ZOOM and 0 <= x < (1 << z) and 0 <= y < (1 << z)):
        return _missing()
    data = mbtiles.read_tile(tileset_path(settings, tileset), z, x, y)
    if data is None:
        return _missing()
    headers = {"Cache-Control": f"public, max-age={spec.max_age}"}
    if data[:2] == b"\x1f\x8b":
        headers["Content-Encoding"] = "gzip"
    return Response(data, media_type=spec.media_type, headers=headers)
