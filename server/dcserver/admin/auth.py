"""Sign-in of the operator to the admin tool.

The tool answers on the server's own domain, under /admin (Caddy forwards it), and on the VPS's
loopback (SSH tunnel, still possible). The operator types DC_ADMIN_TOKEN once; the tool answers with
a session cookie (HttpOnly, SameSite=Strict, Secure over https, path /admin) that lasts 30 days, and
7 days without use. Only the hash of the cookie is stored, with a tag of the token: a new
DC_ADMIN_TOKEN signs every session out.

Failed attempts are counted per client address, like fail2ban: past the quota, that address alone is
banned for an hour (the token is no longer even compared). An IPv4 address counts as is; an IPv6
address by its /64, the block one device gets, so that changing addresses within it does not help.
No total quota: an attack from elsewhere never locks the operator out. Only a hash of the address is
stored. The SSH tunnel counts as one address of its own.
"""
from __future__ import annotations

import contextlib
import hashlib
import hmac
import ipaddress
import re
import secrets
import sqlite3
import threading
import time
from collections.abc import Callable, Iterator
from datetime import datetime, timezone
from pathlib import Path

from .. import db

SESSION_S = 30 * 24 * 3600.0
IDLE_S = 7 * 24 * 3600.0
TOUCH_EVERY_S = 300.0
"""The last use of a session is written at most this often (every request reads it)."""
FAILURE_WINDOW_S = 3600.0
FAILURES_PER_ADDRESS = 10
TUNNEL = "tunnel"
"""Network name of the requests that do not come through Caddy (SSH tunnel to the loopback)."""
MAX_SESSIONS = 20

_KIND = "admin-login:address"


def _iso(moment: float) -> str:
    return datetime.fromtimestamp(moment, timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _hash(raw: str) -> str:
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


_BROWSERS = (("Edg/", "Edge"), ("Firefox/", "Firefox"), ("Chrome/", "Chrome"), ("Safari/", "Safari"))
_SYSTEMS = (("Android", "Android"), ("iPhone", "iPhone"), ("iPad", "iPad"), ("Windows", "Windows"), ("Mac OS X", "macOS"), ("Linux", "Linux"))


def client_label(user_agent: str | None, through_tunnel: bool) -> str:
    """"Firefox · Android · Internet": enough for the operator to recognise a session, nothing more."""
    agent = user_agent or ""
    browser = next((name for marker, name in _BROWSERS if marker in agent), "Navigateur")
    system = next((name for marker, name in _SYSTEMS if marker in agent), "")
    return " · ".join(part for part in (browser, system, "tunnel SSH" if through_tunnel else "Internet") if part)


def banned_unit(ip: str) -> str:
    """The address a failure counts against: an IPv4 address itself, the /64 of an IPv6 one."""
    try:
        address = ipaddress.ip_address(ip.strip())
    except ValueError:
        return "unknown"
    if isinstance(address, ipaddress.IPv6Address) and address.ipv4_mapped is not None:
        address = address.ipv4_mapped
    if address.version == 4:
        return str(address)
    return str(ipaddress.ip_network(f"{address}/64", strict=False))


_SESSION_ID = re.compile(r"^[A-Za-z0-9_-]{43}$")


class AdminAuth:
    def __init__(self, database_path: Path, pepper: bytes, token: str | None, clock: Callable[[], float] = time.time) -> None:
        self._connection = db.connect(database_path)
        self._lock = threading.Lock()
        self._pepper = pepper
        self._token = token
        self._tag = hmac.new(pepper, f"admin-token:{token or ''}".encode("utf-8"), hashlib.sha256).hexdigest()[:24]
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

    # The token

    def client(self, ip: str | None) -> str:
        """What the failures are counted against: a hash of [ip] (its /64 for IPv6), or the tunnel."""
        if ip is None:
            return TUNNEL
        return hmac.new(self._pepper, f"admin-address:{banned_unit(ip)}".encode("utf-8"), hashlib.sha256).hexdigest()

    def locked(self, client: str) -> bool:
        """Whether [client] is banned: FAILURES_PER_ADDRESS wrong tokens within the last hour."""
        since = self._clock() - FAILURE_WINDOW_S
        with self._lock:
            count = self._connection.execute(
                "SELECT COUNT(*) FROM rate_events WHERE kind = ? AND subject = ? AND at > ?", (_KIND, client, since)
            ).fetchone()[0]
        return count >= FAILURES_PER_ADDRESS

    def check(self, given: str | None, client: str) -> bool:
        """Compares [given] with the token, counting a failure; call [locked] first."""
        if self._token and isinstance(given, str) and hmac.compare_digest(given.strip().encode("utf-8"), self._token.encode("utf-8")):
            return True
        now = self._clock()
        with self._transaction() as connection:
            connection.execute("INSERT INTO rate_events(kind, subject, at) VALUES (?, ?, ?)", (_KIND, client, now))
            connection.execute("DELETE FROM rate_events WHERE kind = ? AND at < ?", (_KIND, now - 24 * 3600))
        return False

    # Sessions

    def open_session(self, client: str) -> str:
        raw = secrets.token_urlsafe(32)
        now = self._clock()
        with self._transaction() as connection:
            self._prune(connection, now)
            connection.execute(
                "INSERT INTO admin_sessions(id_hash, token_tag, created_at, last_seen_at, client) VALUES (?, ?, ?, ?, ?)",
                (_hash(raw), self._tag, now, now, client[:80]),
            )
            # A forgotten browser should not keep sessions forever: the oldest go past MAX_SESSIONS.
            connection.execute(
                "DELETE FROM admin_sessions WHERE id_hash NOT IN (SELECT id_hash FROM admin_sessions ORDER BY last_seen_at DESC LIMIT ?)",
                (MAX_SESSIONS,),
            )
        return raw

    def session(self, raw: str | None) -> bool:
        """Whether [raw] is a live session of the current token (its last use is updated)."""
        if not raw or not self._token or not _SESSION_ID.match(raw):
            return False
        now = self._clock()
        key = _hash(raw)
        with self._lock:
            row = self._connection.execute("SELECT * FROM admin_sessions WHERE id_hash = ?", (key,)).fetchone()
        if row is None or row["token_tag"] != self._tag or now - row["created_at"] > SESSION_S or now - row["last_seen_at"] > IDLE_S:
            return False
        if now - row["last_seen_at"] > TOUCH_EVERY_S:
            with self._transaction() as connection:
                connection.execute("UPDATE admin_sessions SET last_seen_at = ? WHERE id_hash = ?", (now, key))
        return True

    def close_session(self, raw: str | None) -> None:
        if not raw:
            return
        with self._transaction() as connection:
            connection.execute("DELETE FROM admin_sessions WHERE id_hash = ?", (_hash(raw),))

    def sessions(self, current: str | None) -> list[dict]:
        now = self._clock()
        current_key = _hash(current) if current else None
        with self._transaction() as connection:
            self._prune(connection, now)
            rows = connection.execute("SELECT * FROM admin_sessions ORDER BY last_seen_at DESC").fetchall()
        return [
            {
                "client": row["client"],
                "createdAt": _iso(row["created_at"]),
                "lastSeenAt": _iso(row["last_seen_at"]),
                "expiresAt": _iso(min(row["created_at"] + SESSION_S, row["last_seen_at"] + IDLE_S)),
                "current": row["id_hash"] == current_key,
            }
            for row in rows
        ]

    def close_others(self, current: str | None) -> int:
        with self._transaction() as connection:
            return connection.execute("DELETE FROM admin_sessions WHERE id_hash != ?", (_hash(current) if current else "",)).rowcount

    def _prune(self, connection: sqlite3.Connection, now: float) -> None:
        connection.execute(
            "DELETE FROM admin_sessions WHERE token_tag != ? OR created_at < ? OR last_seen_at < ?",
            (self._tag, now - SESSION_S, now - IDLE_S),
        )
