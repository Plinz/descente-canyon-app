"""MBTiles files (SQLite): how the tile sets are stored on the server.

Rows are in TMS order (tile_row counted from the south), as the MBTiles spec says; the API converts
from the XYZ addresses MapLibre asks for.
"""
from __future__ import annotations

import sqlite3
from collections.abc import Iterator
from pathlib import Path

SCHEMA = (
    "CREATE TABLE IF NOT EXISTS metadata (name TEXT PRIMARY KEY, value TEXT)",
    "CREATE TABLE IF NOT EXISTS tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB,"
    " PRIMARY KEY (zoom_level, tile_column, tile_row)) WITHOUT ROWID",
)


def tms_row(z: int, y: int) -> int:
    return (1 << z) - 1 - y


class Writer:
    """Writes tiles in batches; the file is complete once [close] returns."""

    def __init__(self, path: Path, metadata: dict[str, str] | None = None, batch: int = 2000) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        self.path = path
        self.connection = sqlite3.connect(path, check_same_thread=False)
        self.connection.execute("PRAGMA journal_mode = OFF")
        self.connection.execute("PRAGMA synchronous = OFF")
        for statement in SCHEMA:
            self.connection.execute(statement)
        self.batch = batch
        self.pending: list[tuple[int, int, int, bytes]] = []
        self.count = 0
        self.size = 0
        if metadata:
            self.set_metadata(metadata)

    def set_metadata(self, metadata: dict[str, str]) -> None:
        self.connection.executemany("INSERT OR REPLACE INTO metadata VALUES (?, ?)", list(metadata.items()))
        self.connection.commit()

    def has(self, z: int, x: int, y: int) -> bool:
        row = self.connection.execute(
            "SELECT 1 FROM tiles WHERE zoom_level = ? AND tile_column = ? AND tile_row = ?", (z, x, tms_row(z, y))
        ).fetchone()
        return row is not None

    def put(self, z: int, x: int, y: int, data: bytes) -> None:
        self.pending.append((z, x, tms_row(z, y), data))
        self.count += 1
        self.size += len(data)
        if len(self.pending) >= self.batch:
            self.flush()

    def flush(self) -> None:
        if self.pending:
            self.connection.executemany("INSERT OR REPLACE INTO tiles VALUES (?, ?, ?, ?)", self.pending)
            self.connection.commit()
            self.pending = []

    def close(self) -> None:
        self.flush()
        self.connection.close()


def read_tile(path: Path, z: int, x: int, y: int) -> bytes | None:
    """One tile, or None (no file or no such tile). Opens the file for this read only: a job can
    replace it at any time (the replaced file stays readable by the reads in flight)."""
    try:
        connection = sqlite3.connect(f"file:{path}?mode=ro&immutable=1", uri=True)
    except sqlite3.OperationalError:
        return None
    try:
        row = connection.execute(
            "SELECT tile_data FROM tiles WHERE zoom_level = ? AND tile_column = ? AND tile_row = ?", (z, x, tms_row(z, y))
        ).fetchone()
    except sqlite3.DatabaseError:
        return None
    finally:
        connection.close()
    return row[0] if row else None


def iter_tiles(path: Path, z: int) -> Iterator[tuple[int, int, bytes]]:
    """(x, y, data) of every tile of zoom [z]."""
    connection = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    try:
        for x, row, data in connection.execute("SELECT tile_column, tile_row, tile_data FROM tiles WHERE zoom_level = ?", (z,)):
            yield x, tms_row(z, row), data
    finally:
        connection.close()


def count_tiles(path: Path) -> dict[int, tuple[int, int]]:
    """{zoom: (tiles, bytes)}."""
    connection = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    try:
        rows = connection.execute("SELECT zoom_level, COUNT(*), SUM(LENGTH(tile_data)) FROM tiles GROUP BY zoom_level").fetchall()
    finally:
        connection.close()
    return {z: (n, size or 0) for z, n, size in rows}
