"""Reads tiles of a remote PMTiles v3 archive with HTTP range requests (the planet files of Protomaps and
Mapterhorn are 140 and 355 GB: only the directories and the tiles of the zones are fetched).

Spec: https://github.com/protomaps/PMTiles/blob/main/spec/v3/spec.md
"""
from __future__ import annotations

import gzip
import struct
import threading
import time
import urllib.error
import urllib.request
from array import array
from bisect import bisect_left, bisect_right
from collections import OrderedDict
from collections.abc import Callable, Iterable
from dataclasses import dataclass

from ..predictions.net import read_bounded

HEADER_SIZE = 127
COMPRESSION_NONE = 1
COMPRESSION_GZIP = 2
TILE_TYPE_MVT = 1
TILE_TYPE_WEBP = 4
MAX_GAP = 64 * 1024
"""Tiles closer than this in the archive are fetched with one request."""
MAX_REQUEST = 8 * 1024 * 1024


def zxy_to_id(z: int, x: int, y: int) -> int:
    """Tile id of the spec: tiles of lower zooms first, then the Hilbert curve order within a zoom."""
    acc = ((1 << (2 * z)) - 1) // 3
    s = 1 << (z - 1) if z > 0 else 0
    d = 0
    while s > 0:
        rx = 1 if x & s else 0
        ry = 1 if y & s else 0
        d += s * s * ((3 * rx) ^ ry)
        if ry == 0:
            if rx == 1:
                x = s - 1 - x
                y = s - 1 - y
            x, y = y, x
        s >>= 1
    return acc + d


def id_to_zxy(tile_id: int) -> tuple[int, int, int]:
    z = 0
    acc = 0
    while tile_id >= acc + (1 << (2 * z)):
        acc += 1 << (2 * z)
        z += 1
    t = tile_id - acc
    x = y = 0
    s = 1
    n = 1 << z
    while s < n:
        rx = 1 & (t // 2)
        ry = 1 & (t ^ rx)
        if ry == 0:
            if rx == 1:
                x = s - 1 - x
                y = s - 1 - y
            x, y = y, x
        x += s * rx
        y += s * ry
        t //= 4
        s *= 2
    return z, x, y


def _varint(buf: bytes, pos: int) -> tuple[int, int]:
    result = shift = 0
    while True:
        byte = buf[pos]
        pos += 1
        result |= (byte & 0x7F) << shift
        shift += 7
        if not byte & 0x80:
            return result, pos


@dataclass(frozen=True)
class Directory:
    ids: array
    run_lengths: array
    lengths: array
    offsets: array

    def find(self, tile_id: int) -> int:
        """Index of the entry holding [tile_id] (or of the leaf to read), -1 when none can."""
        return bisect_right(self.ids, tile_id) - 1


def parse_directory(raw: bytes, compression: int) -> Directory:
    data = gzip.decompress(raw) if compression == COMPRESSION_GZIP else raw
    count, pos = _varint(data, 0)
    ids, run_lengths, lengths, offsets = (array("Q") for _ in range(4))
    last = 0
    for _ in range(count):
        delta, pos = _varint(data, pos)
        last += delta
        ids.append(last)
    for _ in range(count):
        value, pos = _varint(data, pos)
        run_lengths.append(value)
    for _ in range(count):
        value, pos = _varint(data, pos)
        lengths.append(value)
    for index in range(count):
        value, pos = _varint(data, pos)
        offsets.append(offsets[index - 1] + lengths[index - 1] if value == 0 and index > 0 else value - 1)
    return Directory(ids, run_lengths, lengths, offsets)


class RemoteArchive:
    """A PMTiles archive read over HTTP. Leaf directories are kept in a small LRU cache: the zones
    are fetched in tile id order, so the same few leaves serve many requests in a row."""

    def __init__(self, url: str, user_agent: str, *, leaf_cache: int = 24, retries: int = 4,
                 opener: Callable[[urllib.request.Request], bytes] | None = None) -> None:
        self.url = url
        self.user_agent = user_agent
        self.retries = retries
        self._open = opener or self._urlopen
        self._leaves: OrderedDict[int, Directory] = OrderedDict()
        self._leaf_cache = leaf_cache
        self._lock = threading.Lock()
        self.bytes_fetched = 0
        head = self.read(0, HEADER_SIZE)
        if head[:7] != b"PMTiles" or head[7] != 3:
            raise ValueError(f"{url} is not a PMTiles v3 archive")
        fields = struct.unpack("<11Q", head[8:96])
        (self.root_offset, self.root_length, self.metadata_offset, self.metadata_length, self.leaf_offset,
         self.leaf_length, self.data_offset, self.data_length, _addressed, _entries, _contents) = fields
        self.internal_compression = head[97]
        self.tile_compression = head[98]
        self.tile_type = head[99]
        self.min_zoom = head[100]
        self.max_zoom = head[101]
        self.root = parse_directory(self.read(self.root_offset, self.root_length), self.internal_compression)

    @staticmethod
    def _urlopen(request: urllib.request.Request) -> bytes:
        # No more than the range asked is read into memory: a server ignoring `Range` would send the
        # whole archive (hundreds of GB).
        asked = request.get_header("Range")
        first, last = asked.removeprefix("bytes=").split("-")
        with urllib.request.urlopen(request, timeout=120) as response:
            return read_bounded(response, int(last) - int(first) + 1, f"{request.full_url} ({asked}, was Range ignored?)")

    def read(self, offset: int, length: int) -> bytes:
        request = urllib.request.Request(self.url, headers={"User-Agent": self.user_agent, "Range": f"bytes={offset}-{offset + length - 1}"})
        for attempt in range(self.retries + 1):
            try:
                data = self._open(request)
                if len(data) != length:
                    raise ValueError(f"asked {length} bytes at {offset}, got {len(data)}")
                with self._lock:
                    self.bytes_fetched += len(data)
                return data
            except (urllib.error.URLError, TimeoutError, ConnectionError, ValueError):
                if attempt == self.retries:
                    raise
                time.sleep(2 ** attempt)
        raise AssertionError("unreachable")

    def _leaf(self, offset: int, length: int) -> Directory:
        with self._lock:
            leaf = self._leaves.get(offset)
            if leaf is not None:
                self._leaves.move_to_end(offset)
                return leaf
        leaf = parse_directory(self.read(self.leaf_offset + offset, length), self.internal_compression)
        with self._lock:
            self._leaves[offset] = leaf
            while len(self._leaves) > self._leaf_cache:
                self._leaves.popitem(last=False)
        return leaf

    def _entries(self, lo: int, hi: int) -> Iterable[tuple[int, int, int, int]]:
        """Tile entries (id, run length, length, offset) that overlap [lo, hi)."""
        root = self.root
        index = max(root.find(lo), 0)
        while index < len(root.ids) and root.ids[index] < hi:
            tile_id, run, length, offset = root.ids[index], root.run_lengths[index], root.lengths[index], root.offsets[index]
            if run == 0:
                leaf = self._leaf(offset, length)
                start = max(leaf.find(lo), 0)
                for j in range(start, len(leaf.ids)):
                    if leaf.ids[j] >= hi:
                        break
                    if leaf.ids[j] + leaf.run_lengths[j] > lo:
                        yield leaf.ids[j], leaf.run_lengths[j], leaf.lengths[j], leaf.offsets[j]
            elif tile_id + run > lo:
                yield tile_id, run, length, offset
            index += 1

    def fetch(self, tile_ids: list[int], write: Callable[[int, bytes], None]) -> int:
        """Calls write(tile_id, data) for each tile of [tile_ids] (sorted) the archive holds; returns
        the number of tiles written. The data is stored as in the archive (gzip for vector tiles)."""
        if not tile_ids:
            return 0
        hits: list[tuple[int, int, int]] = []
        for tile_id, run, length, offset in self._entries(tile_ids[0], tile_ids[-1] + 1):
            # Runs (the same content repeated, e.g. sea) can be long: walk the wanted ids, not the run.
            first = bisect_left(tile_ids, tile_id)
            last = bisect_left(tile_ids, tile_id + run)
            hits.extend((offset, length, tile_ids[k]) for k in range(first, last))
        hits.sort()
        written = 0
        chunk: list[tuple[int, int, int]] = []
        chunk_start = chunk_end = 0

        def flush() -> int:
            if not chunk:
                return 0
            data = self.read(self.data_offset + chunk_start, chunk_end - chunk_start)
            for offset, length, t in chunk:
                write(t, data[offset - chunk_start: offset - chunk_start + length])
            return len(chunk)

        for offset, length, t in hits:
            if chunk and (offset > chunk_end + MAX_GAP or offset + length - chunk_start > MAX_REQUEST):
                written += flush()
                chunk = []
            if not chunk:
                chunk_start = offset
                chunk_end = offset
            chunk.append((offset, length, t))
            chunk_end = max(chunk_end, offset + length)
        written += flush()
        return written
