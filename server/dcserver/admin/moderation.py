"""Authors, shared links and quotas, for the admin tool.

An author is an installation of the app, known only by the keyed hash of its random key (the tool
shows its first 12 characters). Everything one installation did is linked by that hash: tracks,
votes, proposals, idea-box messages and shared links. Blocking an author refuses its later
proposals, messages, tracks, votes and links (the services check the ``blocked_authors`` table).
Letting an author through (``unlimited_authors``) lifts the daily limits on the tracks it sends, for a
contributor who brings a hundred at once; blocking it takes that back.
"""
from __future__ import annotations

import json
import re
import sqlite3
import time
from collections.abc import Callable
from datetime import datetime, timezone
from typing import Any

from ..ratelimit import DEFAULT_QUOTAS

SHORT = 12
_HEX = re.compile(r"^[0-9a-f]{6,64}$")
AUTHOR_LIMIT = 300
SHARE_LIMIT = 300
KEY_SOURCES = (
    ("tracks", "author_key"),
    ("canyon_proposals", "author_key"),
    ("feedback", "author_key"),
    ("shares", "author_key"),
    ("blocked_authors", "author_key"),
    ("unlimited_authors", "author_key"),
    ("votes", "voter_key"),
)

QUOTA_LABELS = {
    "attempt:key": "Essais d'envoi de trace (par installation)", "attempt:net": "Essais d'envoi de trace (par réseau)",
    "upload:key": "Traces envoyées (par installation)", "upload:net": "Traces envoyées (par réseau)",
    "vote:key": "Votes (par installation)", "vote:net": "Votes (par réseau)",
    "delete:key": "Suppressions de trace", "proposal:key": "Propositions de canyon (par installation)",
    "proposal:net": "Propositions de canyon (par réseau)", "feedback:key": "Messages (par installation)",
    "feedback:net": "Messages (par réseau)", "share:key": "Liens créés (par installation)", "share:net": "Liens créés (par réseau)",
    "share-update:key": "Liens mis à jour",
}


class ModerationError(Exception):
    def __init__(self, code: str, status: int) -> None:
        super().__init__(code)
        self.code = code
        self.status = status


def _iso(moment: float | datetime) -> str:
    if not isinstance(moment, datetime):
        moment = datetime.fromtimestamp(moment, timezone.utc)
    return moment.astimezone(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def resolve(connection: sqlite3.Connection, author: str) -> str:
    """The full key hash an [author] prefix (6 to 64 hex characters) stands for."""
    prefix = (author or "").lower()
    if not _HEX.match(prefix):
        raise ModerationError("BAD_AUTHOR", 400)
    found: set[str] = set()
    for table, column in KEY_SOURCES:
        for row in connection.execute(f"SELECT DISTINCT {column} FROM {table} WHERE {column} LIKE ? LIMIT 3", (prefix + "%",)):
            found.add(row[0])
    for row in connection.execute("SELECT DISTINCT subject FROM rate_events WHERE kind LIKE '%:key' AND subject LIKE ? LIMIT 3", (prefix + "%",)):
        found.add(row[0])
    if not found:
        raise ModerationError("NOT_FOUND", 404)
    if len(found) > 1:
        raise ModerationError("AMBIGUOUS", 409)
    return found.pop()


def authors(connection: sqlite3.Connection, blocked_only: bool = False, query: str = "", unlimited_only: bool = False) -> dict[str, Any]:
    """The authors that did something, the latest first, with what they did and whether they are blocked
    or let through without a limit."""
    blocked = {row[0]: row[1] for row in connection.execute("SELECT author_key, created_at FROM blocked_authors")}
    unlimited = {row[0]: row[1] for row in connection.execute("SELECT author_key, created_at FROM unlimited_authors")}
    rows = connection.execute(
        """SELECT author_key, SUM(t) AS tracks, SUM(p) AS proposals, SUM(f) AS feedback, SUM(s) AS shares, MAX(at) AS last FROM (
               SELECT author_key, 1 AS t, 0 AS p, 0 AS f, 0 AS s, created_at AS at FROM tracks
               UNION ALL SELECT author_key, 0, 1, 0, 0, created_at FROM canyon_proposals
               UNION ALL SELECT author_key, 0, 0, 1, 0, created_at FROM feedback
               UNION ALL SELECT author_key, 0, 0, 0, 1, created_at FROM shares
               UNION ALL SELECT author_key, 0, 0, 0, 0, created_at FROM blocked_authors
               UNION ALL SELECT author_key, 0, 0, 0, 0, created_at FROM unlimited_authors
           ) GROUP BY author_key ORDER BY last DESC"""
    ).fetchall()
    wanted = (query or "").strip().lower()
    items = []
    for row in rows:
        key = row["author_key"]
        if blocked_only and key not in blocked:
            continue
        if unlimited_only and key not in unlimited:
            continue
        if wanted and not key.startswith(wanted):
            continue
        items.append({"author": key[:SHORT], "blocked": key in blocked, "blockedAt": blocked.get(key), "unlimited": key in unlimited, "tracks": row["tracks"], "proposals": row["proposals"],
                      "feedback": row["feedback"], "shares": row["shares"], "lastAt": row["last"]})
    # Blocked ones first, so that the list is the list of the blocked when there are some.
    items.sort(key=lambda item: (not item["blocked"],))
    return {"authors": items[:AUTHOR_LIMIT], "total": len(items), "blocked": len(blocked), "unlimited": len(unlimited)}


def author_detail(connection: sqlite3.Connection, author: str, canyon_name: Callable[[int], str]) -> dict[str, Any]:
    key = resolve(connection, author)
    row = connection.execute("SELECT created_at FROM blocked_authors WHERE author_key = ?", (key,)).fetchone()
    lifted = connection.execute("SELECT created_at FROM unlimited_authors WHERE author_key = ?", (key,)).fetchone()
    tracks = connection.execute(
        "SELECT id, canyon_id, role, created_at, length_m FROM tracks WHERE author_key = ? ORDER BY created_at DESC LIMIT 100", (key,)
    ).fetchall()
    proposals = connection.execute(
        "SELECT id, kind, canyon_id, status, reason, created_at, content FROM canyon_proposals WHERE author_key = ? ORDER BY created_at DESC LIMIT 100", (key,)
    ).fetchall()
    messages = connection.execute(
        "SELECT id, kind, status, created_at, substr(text, 1, 140) AS excerpt FROM feedback WHERE author_key = ? ORDER BY created_at DESC LIMIT 100", (key,)
    ).fetchall()
    links = connection.execute(
        "SELECT code, kind, created_at, expires_at FROM shares WHERE author_key = ? ORDER BY created_at DESC LIMIT 100", (key,)
    ).fetchall()
    votes = connection.execute("SELECT SUM(value > 0), SUM(value < 0), MAX(updated_at) FROM votes WHERE voter_key = ?", (key,)).fetchone()
    networks = {
        r[0]
        for r in connection.execute(
            "SELECT author_net FROM tracks WHERE author_key = ? UNION SELECT author_net FROM canyon_proposals WHERE author_key = ?"
            " UNION SELECT author_net FROM feedback WHERE author_key = ? UNION SELECT author_net FROM shares WHERE author_key = ?",
            (key, key, key, key),
        )
    }
    others = 0
    for net in networks:
        others += connection.execute(
            "SELECT COUNT(*) FROM (SELECT author_key FROM tracks WHERE author_net = ? UNION SELECT author_key FROM canyon_proposals WHERE author_net = ?"
            " UNION SELECT author_key FROM feedback WHERE author_net = ? UNION SELECT author_key FROM shares WHERE author_net = ?) WHERE author_key != ?",
            (net, net, net, net, key),
        ).fetchone()[0]
    now = time.time()
    quotas = []
    for kind, quota in DEFAULT_QUOTAS.items():
        if kind.endswith(":key"):
            n = connection.execute("SELECT COUNT(*) FROM rate_events WHERE kind = ? AND subject = ? AND at > ?", (kind, key, now - quota.window_s)).fetchone()[0]
            if n:
                quotas.append({"kind": kind, "label": QUOTA_LABELS.get(kind, kind), "used": n, "limit": quota.limit})

    def proposal_name(raw: str) -> str:
        try:
            return str(json.loads(raw).get("name") or "")
        except (ValueError, AttributeError):
            return ""

    return {
        "author": key[:SHORT],
        "blocked": row is not None,
        "blockedAt": row[0] if row else None,
        "unlimited": lifted is not None,
        "unlimitedAt": lifted[0] if lifted else None,
        "tracks": [{"id": t["id"], "canyonId": t["canyon_id"], "canyonName": canyon_name(t["canyon_id"]), "role": t["role"], "createdAt": t["created_at"], "lengthM": t["length_m"]} for t in tracks],
        "proposals": [{"id": p["id"], "kind": p["kind"], "canyonId": p["canyon_id"], "name": proposal_name(p["content"]), "status": p["status"], "reason": p["reason"], "createdAt": p["created_at"]} for p in proposals],
        "feedback": [{"id": m["id"], "kind": m["kind"], "status": m["status"], "createdAt": m["created_at"], "excerpt": m["excerpt"]} for m in messages],
        "shares": [{"code": s["code"], "kind": s["kind"], "createdAt": s["created_at"], "expiresAt": s["expires_at"]} for s in links],
        "votes": {"up": votes[0] or 0, "down": votes[1] or 0, "lastAt": votes[2]},
        "networks": len(networks),
        "otherAuthorsOnSameNetworks": others,
        "quotas": quotas,
    }


def block(connection: sqlite3.Connection, author: str) -> dict[str, int]:
    """Blocks [author]: later proposals, messages, tracks, votes and links are refused; its pending
    proposals are rejected (reason BLOCKED) and its open messages declined."""
    key = resolve(connection, author)
    now = _iso(time.time())
    connection.execute("BEGIN IMMEDIATE")
    try:
        connection.execute("INSERT OR IGNORE INTO blocked_authors(author_key, created_at) VALUES (?, ?)", (key, now))
        connection.execute("DELETE FROM unlimited_authors WHERE author_key = ?", (key,))
        rejected = connection.execute(
            "UPDATE canyon_proposals SET status = 'REJECTED', decided_at = ?, reason = 'BLOCKED' WHERE author_key = ? AND status = 'PENDING'", (now, key)
        ).rowcount
        declined = connection.execute(
            "UPDATE feedback SET status = 'DECLINED', updated_at = ? WHERE author_key = ? AND status IN ('NEW', 'READ', 'PLANNED')", (now, key)
        ).rowcount
        connection.execute("COMMIT")
    except BaseException:
        connection.execute("ROLLBACK")
        raise
    return {"rejected": rejected, "declined": declined}


def unblock(connection: sqlite3.Connection, author: str) -> bool:
    key = resolve(connection, author)
    return connection.execute("DELETE FROM blocked_authors WHERE author_key = ?", (key,)).rowcount > 0


def set_unlimited(connection: sqlite3.Connection, author: str, unlimited: bool) -> bool:
    """Lets [author] send tracks without a daily limit (or takes it back). A blocked author cannot be
    let through: unblock it first. True when something changed."""
    key = resolve(connection, author)
    if not unlimited:
        return connection.execute("DELETE FROM unlimited_authors WHERE author_key = ?", (key,)).rowcount > 0
    if connection.execute("SELECT 1 FROM blocked_authors WHERE author_key = ?", (key,)).fetchone():
        raise ModerationError("BLOCKED", 409)
    return connection.execute("INSERT OR IGNORE INTO unlimited_authors(author_key, created_at) VALUES (?, ?)", (key, _iso(time.time()))).rowcount > 0


# Shared links


def _summary(kind: str, payload: Any, canyon_name: Callable[[int], str]) -> tuple[str, str]:
    """(title, detail) of a shared link, from what its payload holds."""
    if not isinstance(payload, dict):
        return "(illisible)", ""
    try:
        if kind == "LIST":
            ids = payload.get("canyonIds") or []
            return str(payload.get("title") or "Liste sans titre"), f"{len(ids)} canyon(s)"
        if kind == "STAY":
            place = payload.get("place") or {}
            outings = payload.get("outings") or []
            return f"Séjour : {place.get('name') or '?'}", f"{payload.get('start')} → {payload.get('end')} · {len(outings)} sortie(s)"
        canyon_id = payload.get("canyonId")
        following = len(payload.get("next") or [])
        name = canyon_name(canyon_id) if isinstance(canyon_id, int) else "?"
        return f"Sortie : {name}", " · ".join(part for part in (payload.get("date"), f"{payload.get('groupSize')} pers." if payload.get("groupSize") else "", f"+{following} à la suite" if following else "") if part)
    except (AttributeError, TypeError):
        return "(illisible)", ""


def shares(connection: sqlite3.Connection, canyon_name: Callable[[int], str], now: datetime | None = None) -> dict[str, Any]:
    now_iso = _iso(now or datetime.now(timezone.utc))
    rows = connection.execute(
        "SELECT code, kind, payload, version, created_at, updated_at, expires_at, author_key, length(payload) AS size FROM shares ORDER BY created_at DESC LIMIT ?",
        (SHARE_LIMIT,),
    ).fetchall()
    items = []
    for row in rows:
        try:
            payload = json.loads(row["payload"])
        except ValueError:
            payload = None
        title, detail = _summary(row["kind"], payload, canyon_name)
        items.append({"code": row["code"], "kind": row["kind"], "title": title, "detail": detail, "version": row["version"], "size": row["size"],
                      "createdAt": row["created_at"], "updatedAt": row["updated_at"], "expiresAt": row["expires_at"],
                      "expired": row["expires_at"] < now_iso, "author": row["author_key"][:SHORT]})
    total = connection.execute("SELECT COUNT(*) FROM shares").fetchone()[0]
    return {"shares": items, "total": total}


def share_detail(connection: sqlite3.Connection, code: str, canyon_name: Callable[[int], str]) -> dict[str, Any]:
    row = connection.execute("SELECT * FROM shares WHERE code = ?", (code,)).fetchone()
    if row is None:
        raise ModerationError("NOT_FOUND", 404)
    try:
        payload = json.loads(row["payload"])
    except ValueError:
        payload = None
    title, detail = _summary(row["kind"], payload, canyon_name)
    blocked = connection.execute("SELECT 1 FROM blocked_authors WHERE author_key = ?", (row["author_key"],)).fetchone() is not None
    return {"code": row["code"], "kind": row["kind"], "title": title, "detail": detail, "version": row["version"], "createdAt": row["created_at"],
            "updatedAt": row["updated_at"], "expiresAt": row["expires_at"], "author": row["author_key"][:SHORT], "authorBlocked": blocked,
            "payload": payload}


def delete_share(connection: sqlite3.Connection, code: str) -> bool:
    return connection.execute("DELETE FROM shares WHERE code = ?", (code,)).rowcount > 0


# Quotas


def quotas(connection: sqlite3.Connection, now: float | None = None) -> list[dict[str, Any]]:
    """For each quota, what was used in its window: events, subjects, and the busiest subjects."""
    now = time.time() if now is None else now
    result = []
    for kind, quota in DEFAULT_QUOTAS.items():
        since = now - quota.window_s
        events, subjects = connection.execute("SELECT COUNT(*), COUNT(DISTINCT subject) FROM rate_events WHERE kind = ? AND at > ?", (kind, since)).fetchone()
        top = [
            {"subject": row[0][:SHORT], "count": row[1], "lastAt": _iso(row[2]), "share": round(row[1] / quota.limit, 3)}
            for row in connection.execute(
                "SELECT subject, COUNT(*) AS n, MAX(at) FROM rate_events WHERE kind = ? AND at > ? GROUP BY subject ORDER BY n DESC LIMIT 5", (kind, since)
            )
        ]
        result.append({"kind": kind, "label": QUOTA_LABELS.get(kind, kind), "limit": quota.limit, "windowH": round(quota.window_s / 3600),
                       "events": events, "subjects": subjects, "perAuthor": kind.endswith(":key"), "top": top})
    result.sort(key=lambda item: (-(item["top"][0]["share"] if item["top"] else 0), item["kind"]))
    return result
