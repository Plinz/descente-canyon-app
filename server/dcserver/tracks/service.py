"""Community tracks: intake, votes, deletion, listing. No moderator: automatic checks reject what
cannot be a track of the canyon, and the votes rank, endorse or discredit the rest."""
from __future__ import annotations

import contextlib
import json
import secrets
import sqlite3
import threading
import time
from collections.abc import Callable, Iterator
from datetime import datetime, timezone
from pathlib import Path

from .. import db, netid
from ..ratelimit import RateLimiter
from . import geometry, standing
from .canyons import CanyonReference
from .gpx import GpxError, parse_gpx

ROLES = ("APPROACH", "RETURN", "ESCAPE", "FULL")
"""Approach walk, way back, escape route, or the whole outing (approach, descent, return)."""

SIMPLIFY_TOLERANCE_M = 4.0
MAX_STORED_POINTS = 5_000
MIN_LENGTH_M = 100
MAX_LENGTH_M = 40_000
NEAR_CANYON_M = 3_000
"""At least one point of the track within this distance of a GPS point of the canyon."""
MAX_AWAY_M = 15_000
"""No point farther than this from every GPS point of the canyon (a drive from home is not a track)."""


class TrackError(Exception):
    def __init__(self, code: str, status: int) -> None:
        super().__init__(code)
        self.code = code
        self.status = status


def _iso(moment: float) -> str:
    return datetime.fromtimestamp(moment, timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _sketch(segments: list[list[list[float]]], points: int) -> list[list[list[float]]]:
    """[segments] ([lon, lat(, ele)] coordinates) cut to about [points] positions in all, ends kept."""
    total = sum(len(segment) for segment in segments)
    step = max(1, -(-total // max(points, 2)))
    sketch = []
    for segment in segments:
        kept = [coordinate[:2] for coordinate in segment[::step]]
        if segment and (len(segment) - 1) % step:
            kept.append(segment[-1][:2])
        if kept:
            sketch.append(kept)
    return sketch


class TrackService:
    def __init__(
        self,
        database_path: Path,
        pepper: bytes,
        canyons: CanyonReference,
        limiter: RateLimiter | None = None,
        rules: standing.Rules = standing.Rules(),
        clock: Callable[[], float] = time.time,
    ) -> None:
        self._connection = db.connect(database_path)
        self._lock = threading.Lock()
        self._pepper = pepper
        self._canyons = canyons
        self._limiter = limiter or RateLimiter()
        self._rules = rules
        self._clock = clock

    def close(self) -> None:
        with self._lock:
            self._connection.close()

    @contextlib.contextmanager
    def _transaction(self) -> Iterator[sqlite3.Connection]:
        with self._lock:
            self._connection.execute("BEGIN IMMEDIATE")
            try:
                yield self._connection
            except BaseException:
                self._connection.execute("ROLLBACK")
                raise
            self._connection.execute("COMMIT")

    # Reading

    def list_for_canyon(self, canyon_id: int) -> dict:
        if not self._canyons.exists(canyon_id):
            raise TrackError("UNKNOWN_CANYON", 404)
        with self._lock:
            rows = self._connection.execute("SELECT * FROM tracks WHERE canyon_id = ?", (canyon_id,)).fetchall()
            votes = self._votes_of([row["id"] for row in rows])
        tracks = [self._to_json(row, votes.get(row["id"], [])) for row in rows]
        self._mark_references(tracks)
        # Newest first among equal ranks: sort by date, then (stable sort) by rank.
        tracks.sort(key=lambda t: t["createdAt"], reverse=True)
        tracks.sort(key=lambda t: (t["standing"] == standing.DISCREDITED, not t["isReference"], -t["score"], -t["up"]))
        return {"canyonId": canyon_id, "tracks": tracks}

    def _votes_of(self, track_ids: list[str]) -> dict[str, list[tuple[str, int]]]:
        if not track_ids:
            return {}
        placeholders = ",".join("?" * len(track_ids))
        result: dict[str, list[tuple[str, int]]] = {}
        for row in self._connection.execute(
            f"SELECT track_id, voter_net, value FROM votes WHERE track_id IN ({placeholders})", track_ids
        ):
            result.setdefault(row["track_id"], []).append((row["voter_net"], row["value"]))
        return result

    def _to_json(self, row: sqlite3.Row, votes: list[tuple[str, int]]) -> dict:
        counts = standing.effective_counts(votes, self._rules)
        return {
            "id": row["id"],
            "canyonId": row["canyon_id"],
            "role": row["role"],
            "createdAt": row["created_at"],
            "recordedMonth": row["recorded_month"],
            "lengthM": row["length_m"],
            "ascentM": row["ascent_m"],
            "descentM": row["descent_m"],
            "pointCount": row["point_count"],
            "bbox": [row["min_lon"], row["min_lat"], row["max_lon"], row["max_lat"]],
            "geometry": json.loads(row["geometry"]),
            "up": counts.up,
            "down": counts.down,
            "standing": standing.standing(counts, self._rules),
            "score": round(standing.score(counts), 4),
            "isReference": False,
        }

    @staticmethod
    def _mark_references(tracks: list[dict]) -> None:
        best: dict[str, dict] = {}
        for track in tracks:
            if track["standing"] != standing.ENDORSED:
                continue
            current = best.get(track["role"])
            if current is None or (track["score"], track["up"], track["createdAt"]) > (
                current["score"],
                current["up"],
                current["createdAt"],
            ):
                best[track["role"]] = track
        for track in best.values():
            track["isReference"] = True

    def get(self, track_id: str) -> dict:
        """One track, with its geometry, as the canyon's list gives it; NOT_FOUND when deleted."""
        with self._lock:
            row = self._connection.execute("SELECT 1 FROM tracks WHERE id = ?", (track_id,)).fetchone()
            if row is None:
                raise TrackError("NOT_FOUND", 404)
            return self._track_json(self._connection, track_id)

    def _track_json(self, connection: sqlite3.Connection, track_id: str) -> dict:
        row = connection.execute("SELECT * FROM tracks WHERE id = ?", (track_id,)).fetchone()
        votes = [(r["voter_net"], r["value"]) for r in connection.execute("SELECT voter_net, value FROM votes WHERE track_id = ?", (track_id,))]
        track = self._to_json(row, votes)
        # Reference status depends on the other tracks of the canyon.
        siblings = [
            self._to_json(other, [(r["voter_net"], r["value"]) for r in connection.execute("SELECT voter_net, value FROM votes WHERE track_id = ?", (other["id"],))])
            for other in connection.execute("SELECT * FROM tracks WHERE canyon_id = ? AND id != ?", (row["canyon_id"], track_id))
        ]
        self._mark_references([track, *siblings])
        return track

    # Writing

    def _require_key(self, install_key: str | None) -> str:
        key_hash = netid.hash_install_key(self._pepper, install_key)
        if key_hash is None:
            raise TrackError("MISSING_KEY", 401)
        return key_hash

    def upload(self, canyon_id: int, role: str, data: bytes, install_key: str | None, ip: str) -> dict:
        key_hash = self._require_key(install_key)
        if role not in ROLES:
            raise TrackError("BAD_ROLE", 400)
        references = self._canyons.points(canyon_id)
        if references is None:
            raise TrackError("UNKNOWN_CANYON", 404)
        if not references:
            raise TrackError("UNLOCATED_CANYON", 422)
        net_hash = netid.hash_network(self._pepper, ip)
        # Rejected files count too: reading a hostile 2 MB file costs CPU.
        with self._transaction() as connection:
            if connection.execute("SELECT 1 FROM blocked_authors WHERE author_key = ?", (key_hash,)).fetchone():
                raise TrackError("BLOCKED", 403)
            if not self._limiter.allow(connection, [("attempt:key", key_hash), ("attempt:net", net_hash)], now=self._clock()):
                raise TrackError("RATE_LIMITED", 429)
        try:
            parsed = parse_gpx(data)
        except GpxError as exc:
            raise TrackError(exc.code, 422) from exc

        segments = self._simplified(parsed.segments)
        length = geometry.length_m(segments)
        if length < MIN_LENGTH_M:
            raise TrackError("TOO_SHORT", 422)
        if length > MAX_LENGTH_M:
            raise TrackError("TOO_LONG", 422)
        all_points = [point for segment in parsed.segments for point in segment]
        if geometry.nearest_distance_m(all_points, references) > NEAR_CANYON_M:
            raise TrackError("TOO_FAR", 422)
        if geometry.farthest_distance_m([p for s in segments for p in s], references) > MAX_AWAY_M:
            raise TrackError("TOO_FAR", 422)

        coordinates = geometry.rounded(segments)
        # Elevation gain on every point: the simplification only looks at horizontal positions.
        elevation = geometry.elevation_gain(parsed.segments)
        min_lon, min_lat, max_lon, max_lat = geometry.bbox(segments)
        track_id = "t" + secrets.token_urlsafe(9)
        now = self._clock()
        with self._transaction() as connection:
            if not self._limiter.allow(connection, [("upload:key", key_hash), ("upload:net", net_hash)], now=now):
                raise TrackError("RATE_LIMITED", 429)
            try:
                connection.execute(
                    """INSERT INTO tracks(id, canyon_id, role, created_at, recorded_month, geometry, geometry_hash,
                       point_count, length_m, ascent_m, descent_m, min_lon, min_lat, max_lon, max_lat, author_key, author_net)
                       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    (
                        track_id,
                        canyon_id,
                        role,
                        _iso(now),
                        parsed.recorded_month,
                        json.dumps(coordinates, separators=(",", ":")),
                        geometry.geometry_hash(coordinates),
                        sum(len(segment) for segment in coordinates),
                        round(length),
                        elevation[0] if elevation else None,
                        elevation[1] if elevation else None,
                        min_lon,
                        min_lat,
                        max_lon,
                        max_lat,
                        key_hash,
                        net_hash,
                    ),
                )
            except sqlite3.IntegrityError as exc:
                raise TrackError("DUPLICATE", 409) from exc
            return self._track_json(connection, track_id)

    @staticmethod
    def _simplified(segments: list[list[geometry.Point]]) -> list[list[geometry.Point]]:
        tolerance = SIMPLIFY_TOLERANCE_M
        while True:
            result = [geometry.simplify(segment, tolerance) for segment in segments]
            if sum(len(segment) for segment in result) <= MAX_STORED_POINTS:
                return result
            tolerance *= 2

    def vote(self, track_id: str, value: int, install_key: str | None, ip: str) -> dict:
        key_hash = self._require_key(install_key)
        if value not in (-1, 0, 1):
            raise TrackError("BAD_VOTE", 400)
        now = self._clock()
        net_hash = netid.hash_network(self._pepper, ip)
        with self._transaction() as connection:
            row = connection.execute("SELECT author_key FROM tracks WHERE id = ?", (track_id,)).fetchone()
            if row is None:
                raise TrackError("NOT_FOUND", 404)
            if row["author_key"] == key_hash:
                raise TrackError("OWN_TRACK", 403)
            if connection.execute("SELECT 1 FROM blocked_authors WHERE author_key = ?", (key_hash,)).fetchone():
                raise TrackError("BLOCKED", 403)
            if not self._limiter.allow(connection, [("vote:key", key_hash), ("vote:net", net_hash)], now=now):
                raise TrackError("RATE_LIMITED", 429)
            if value == 0:
                connection.execute("DELETE FROM votes WHERE track_id = ? AND voter_key = ?", (track_id, key_hash))
            else:
                connection.execute(
                    """INSERT INTO votes(track_id, voter_key, voter_net, value, updated_at) VALUES (?, ?, ?, ?, ?)
                       ON CONFLICT(track_id, voter_key) DO UPDATE SET value = excluded.value,
                       voter_net = excluded.voter_net, updated_at = excluded.updated_at""",
                    (track_id, key_hash, net_hash, value, _iso(now)),
                )
            return self._track_json(connection, track_id)

    def delete(self, track_id: str, install_key: str | None) -> None:
        key_hash = self._require_key(install_key)
        with self._transaction() as connection:
            row = connection.execute("SELECT author_key FROM tracks WHERE id = ?", (track_id,)).fetchone()
            if row is None:
                raise TrackError("NOT_FOUND", 404)
            if row["author_key"] != key_hash:
                raise TrackError("NOT_AUTHOR", 403)
            if not self._limiter.allow(connection, [("delete:key", key_hash)], now=self._clock()):
                raise TrackError("RATE_LIMITED", 429)
            connection.execute("DELETE FROM tracks WHERE id = ?", (track_id,))

    # The operator's view (admin tool): read only, but for the takedown

    def recent(
        self,
        *,
        since: str | None = None,
        canyon_id: int | None = None,
        role: str | None = None,
        standing_of: str | None = None,
        limit: int = 300,
        preview_points: int = 0,
    ) -> list[dict]:
        """Tracks newest first, without their geometry (a [preview_points] sketch of it at most)."""
        where: list[str] = []
        params: list[object] = []
        if since:
            where.append("created_at >= ?")
            params.append(since)
        if canyon_id is not None:
            where.append("canyon_id = ?")
            params.append(canyon_id)
        if role:
            where.append("role = ?")
            params.append(role)
        columns = "id, canyon_id, role, created_at, recorded_month, length_m, ascent_m, descent_m, point_count, min_lon, min_lat, max_lon, max_lat, author_key"
        if preview_points:
            columns += ", geometry"
        sql = f"SELECT {columns} FROM tracks{' WHERE ' + ' AND '.join(where) if where else ''} ORDER BY created_at DESC, rowid DESC"
        with self._lock:
            rows = self._connection.execute(sql, params).fetchall()
            votes = self._votes_of([row["id"] for row in rows])
            authors = {row["author_key"] for row in rows}
            per_author: dict[str, int] = {}
            if authors:
                placeholders = ",".join("?" * len(authors))
                per_author = {
                    r[0]: r[1]
                    for r in self._connection.execute(
                        f"SELECT author_key, COUNT(*) FROM tracks WHERE author_key IN ({placeholders}) GROUP BY author_key", list(authors)
                    )
                }
        result = []
        for row in rows:
            track_votes = votes.get(row["id"], [])
            counts = standing.effective_counts(track_votes, self._rules)
            state = standing.standing(counts, self._rules)
            if standing_of and state != standing_of:
                continue
            item = {
                "id": row["id"],
                "canyonId": row["canyon_id"],
                "role": row["role"],
                "createdAt": row["created_at"],
                "recordedMonth": row["recorded_month"],
                "lengthM": row["length_m"],
                "ascentM": row["ascent_m"],
                "descentM": row["descent_m"],
                "pointCount": row["point_count"],
                "bbox": [row["min_lon"], row["min_lat"], row["max_lon"], row["max_lat"]],
                "up": counts.up,
                "down": counts.down,
                "votes": len(track_votes),
                "standing": state,
                "score": round(standing.score(counts), 4),
                "author": row["author_key"][:12],
                "authorTracks": per_author.get(row["author_key"], 1),
            }
            if preview_points:
                item["preview"] = _sketch(json.loads(row["geometry"]), preview_points)
            result.append(item)
            if len(result) >= limit:
                break
        return result

    def admin_detail(self, track_id: str) -> dict:
        """One track with its geometry, its raw votes and what its author sent."""
        with self._lock:
            row = self._connection.execute("SELECT author_key, author_net FROM tracks WHERE id = ?", (track_id,)).fetchone()
            if row is None:
                raise TrackError("NOT_FOUND", 404)
            track = self._track_json(self._connection, track_id)
            raw = self._connection.execute(
                "SELECT SUM(value > 0) AS up, SUM(value < 0) AS down, COUNT(DISTINCT voter_net) AS networks, MAX(updated_at) AS last FROM votes WHERE track_id = ?",
                (track_id,),
            ).fetchone()
            others = self._connection.execute(
                "SELECT id, canyon_id, role, created_at, length_m FROM tracks WHERE author_key = ? ORDER BY created_at DESC LIMIT 50",
                (row["author_key"],),
            ).fetchall()
            authors_on_network = self._connection.execute(
                "SELECT COUNT(DISTINCT author_key) FROM tracks WHERE author_net = ?", (row["author_net"],)
            ).fetchone()[0]
            siblings = self._connection.execute("SELECT COUNT(*) FROM tracks WHERE canyon_id = ?", (track["canyonId"],)).fetchone()[0]
        return {
            **track,
            "author": row["author_key"][:12],
            "rawVotes": {"up": raw["up"] or 0, "down": raw["down"] or 0, "networks": raw["networks"] or 0, "lastAt": raw["last"]},
            "authorTracks": [
                {"id": o["id"], "canyonId": o["canyon_id"], "role": o["role"], "createdAt": o["created_at"], "lengthM": o["length_m"]} for o in others
            ],
            "authorsOnSameNetwork": authors_on_network,
            "canyonTrackCount": siblings,
        }

    def counts(self, since: dict[str, str]) -> dict:
        """Numbers of the admin dashboard: tracks in total, per standing, and sent / votes since each date of [since]."""
        tracks = self.recent(limit=1_000_000)
        by_standing: dict[str, int] = {}
        for track in tracks:
            by_standing[track["standing"]] = by_standing.get(track["standing"], 0) + 1
        with self._lock:
            sent = {
                name: self._connection.execute("SELECT COUNT(*) FROM tracks WHERE created_at >= ?", (moment,)).fetchone()[0]
                for name, moment in since.items()
            }
            votes = {
                name: self._connection.execute("SELECT COUNT(*) FROM votes WHERE updated_at >= ?", (moment,)).fetchone()[0]
                for name, moment in since.items()
            }
        return {"total": len(tracks), "byStanding": by_standing, "sent": sent, "votes": votes}

    def takedown(self, track_id: str) -> bool:
        """Removal by the operator after a legal notice (the only manual action there is)."""
        with self._transaction() as connection:
            return connection.execute("DELETE FROM tracks WHERE id = ?", (track_id,)).rowcount > 0
