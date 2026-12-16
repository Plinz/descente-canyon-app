"""Search across everything the admin tool holds: canyons (catalog and added in the app), proposals,
tracks, idea-box messages, shared links and authors."""
from __future__ import annotations

import json
import sqlite3
import unicodedata
from collections.abc import Callable
from typing import Any

PER_GROUP = 8
MIN_LENGTH = 2


def fold(text: Any) -> str:
    """Lower case without accents, so that "Bénétant" is found by "benetant"."""
    decomposed = unicodedata.normalize("NFD", str(text or "").casefold())
    return "".join(char for char in decomposed if not unicodedata.combining(char))


def _group(kind: str, label: str, items: list[dict[str, Any]], total: int) -> dict[str, Any]:
    return {"type": kind, "label": label, "items": items[:PER_GROUP], "total": total}


def search(
    connection: sqlite3.Connection,
    query: str,
    catalog_entries: dict[int, dict[str, Any]],
    app_canyons: list[dict[str, Any]],
    canyon_name: Callable[[int], str],
) -> dict[str, Any]:
    wanted = fold(query).strip()
    if len(wanted) < MIN_LENGTH:
        return {"query": query, "groups": []}
    groups: list[dict[str, Any]] = []

    added = [c for c in app_canyons if wanted in fold(f"{c.get('name')} {c.get('pays')} {c.get('departement')}") or wanted == str(c.get("id"))]
    if added:
        groups.append(_group("canyon-app", "Canyons ajoutés", [
            {"title": c["name"], "sub": f"#{c['id']} · {c.get('pays') or ''} · {'masqué' if c.get('status') == 'HIDDEN' else 'publié'}", "link": f"#/canyons/{c['id']}"}
            for c in added], len(added)))

    in_catalog = [(canyon_id, entry) for canyon_id, entry in catalog_entries.items() if not entry.get("app") and (wanted in fold(entry.get("name")) or wanted == str(canyon_id))]
    in_catalog.sort(key=lambda pair: (not fold(pair[1].get("name")).startswith(wanted), fold(pair[1].get("name"))))
    if in_catalog:
        counts = {}
        ids = [canyon_id for canyon_id, _ in in_catalog[:PER_GROUP]]
        for row in connection.execute(f"SELECT canyon_id, COUNT(*) FROM tracks WHERE canyon_id IN ({','.join('?' * len(ids))}) GROUP BY canyon_id", ids):
            counts[row[0]] = row[1]
        groups.append(_group("canyon", "Canyons du catalogue", [
            {"title": entry.get("name") or f"#{canyon_id}", "sub": f"#{canyon_id}" + (f" · {plural_tracks(counts[canyon_id])}" if canyon_id in counts else ""),
             "link": f"#/tracks?canyon={canyon_id}" if canyon_id in counts else None}
            for canyon_id, entry in in_catalog[:PER_GROUP]], len(in_catalog)))

    proposals = []
    for row in connection.execute("SELECT id, kind, status, canyon_id, content, created_at FROM canyon_proposals ORDER BY created_at DESC"):
        try:
            name = str(json.loads(row["content"]).get("name") or "")
        except (ValueError, AttributeError):
            name = ""
        if wanted in fold(name) or row["id"].casefold().startswith(wanted):
            proposals.append({"title": name or "(sans nom)", "sub": f"{'Nouveau' if row['kind'] == 'NEW' else 'Modification'} · {row['status'].lower()} · {row['created_at'][:10]}",
                              "link": f"#/proposals/{row['id']}"})
    if proposals:
        groups.append(_group("proposal", "Propositions", proposals, len(proposals)))

    matched_ids = [canyon_id for canyon_id, entry in catalog_entries.items() if wanted in fold(entry.get("name"))][:200]
    track_rows = connection.execute(
        f"SELECT id, canyon_id, role, created_at FROM tracks WHERE id LIKE ? OR canyon_id IN ({','.join('?' * len(matched_ids))}) ORDER BY created_at DESC LIMIT 60",
        [query.strip() + "%", *matched_ids],
    ).fetchall()
    if track_rows:
        groups.append(_group("track", "Traces", [
            {"title": f"{canyon_name(r['canyon_id'])} · {r['role'].lower()}", "sub": f"{r['created_at'][:10]} · {r['id']}", "link": f"#/tracks/{r['id']}"} for r in track_rows],
            len(track_rows)))

    messages = [
        m
        for m in connection.execute(
            "SELECT id, kind, status, created_at, text, coalesce(contact_username, '') AS username, coalesce(contact_email, '') AS email"
            " FROM feedback ORDER BY created_at DESC LIMIT 2000"
        )
        if wanted in fold(f"{m['text']} {m['username']} {m['email']}")
    ]
    if messages:
        groups.append(_group("feedback", "Retours", [
            {"title": m["text"][:120], "sub": f"{m['kind'].lower()} · {m['status'].lower()} · {m['created_at'][:10]}", "link": f"#/feedback/{m['id']}"} for m in messages], len(messages)))

    links = [
        r
        for r in connection.execute("SELECT code, kind, created_at, payload FROM shares ORDER BY created_at DESC LIMIT 2000")
        if r["code"].startswith(query.strip()) or wanted in fold(r["payload"])
    ]
    if links:
        groups.append(_group("share", "Liens partagés", [
            {"title": f"{r['code']}", "sub": f"{r['kind'].lower()} · {r['created_at'][:10]}", "link": f"#/shares/{r['code']}"} for r in links], len(links)))

    prefix = wanted if all(char in "0123456789abcdef" for char in wanted) and len(wanted) >= 4 else None
    if prefix:
        keys = {row[0] for row in connection.execute(
            "SELECT author_key FROM tracks WHERE author_key LIKE ? UNION SELECT author_key FROM canyon_proposals WHERE author_key LIKE ?"
            " UNION SELECT author_key FROM feedback WHERE author_key LIKE ? UNION SELECT author_key FROM shares WHERE author_key LIKE ?"
            " UNION SELECT author_key FROM blocked_authors WHERE author_key LIKE ?", (prefix + "%",) * 5)}
        if keys:
            groups.append(_group("author", "Auteurs", [{"title": key[:12], "sub": "installation", "link": f"#/authors/{key[:12]}"} for key in sorted(keys)], len(keys)))
    return {"query": query, "groups": groups}


def plural_tracks(count: int) -> str:
    return f"{count} trace" + ("s" if count > 1 else "")
