"""Use of the app, counted from Caddy's access log.

Caddy keeps its log 7 days, with networks truncated (IPv4 /24, IPv6 /48) and never the installation
key (deploy/Caddyfile). This module reads it, per day (UTC), into two small tables that keep only
numbers, so the history outlives the log without keeping anything about a person:

* ``usage_daily``: per day and scope, the distinct networks and the requests. Scopes: ``app`` (the
  requests of the app, whose User-Agent is DescenteCanyonApp/<version>), ``web`` (anything else:
  browsers opening a shared link, scanners), ``v:<version>`` (the app, per version);
* ``usage_routes``: per day and kind of route, the requests and the errors.

A network is not a person (a home, a mobile operator's gateway, a club on one Wi-Fi): the figure
tells the trend, not a head count. The phones read the manifest twice a day, so the networks that
asked for it are the best count of the installations in use.

The count of a day is recomputed from the whole log each time and only replaces the stored one when
it is not smaller, so a day half rolled out of the log never loses what was counted before.
"""
from __future__ import annotations

import gzip
import json
import re
import sqlite3
import time
from collections import defaultdict
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

from ..config import Settings

APP_AGENT = re.compile(r"^DescenteCanyonApp/([0-9A-Za-z][0-9A-Za-z._+-]{0,19})\b")
KEEP_DAYS = 400
INGEST_EVERY_S = 600.0
ROUTES = (
    ("manifest", re.compile(r"^/v1/manifest\.json$")),
    ("files", re.compile(r"^/v1/(files|catalog)/")),
    ("health", re.compile(r"^/v1/health$")),
    ("vote", re.compile(r"^/v1/tracks/[^/]+/vote$")),
    ("tracks", re.compile(r"^/v1/(canyons/[^/]+/tracks|tracks/)")),
    ("proposals", re.compile(r"^/v1/canyon-proposals")),
    ("feedback", re.compile(r"^/v1/feedback")),
    ("shares", re.compile(r"^/v1/shares")),
    ("pages", re.compile(r"^/(c|s|o)/")),
    ("site", re.compile(r"^(/$|/static/|/\.well-known/)")),
    ("admin", re.compile(r"^/admin")),
)
ROUTE_LABELS = {
    "manifest": "Manifeste (téléphones)", "files": "Catalogue et estimations", "health": "Santé", "vote": "Votes", "tracks": "Traces",
    "proposals": "Propositions", "feedback": "Boîte à idées", "shares": "Liens partagés", "pages": "Pages partagées (navigateur)",
    "site": "Site et liens d'app", "admin": "Admin", "other": "Autres (robots, erreurs)",
}


def route_of(uri: str) -> str:
    path = uri.split("?", 1)[0]
    for name, pattern in ROUTES:
        if pattern.search(path):
            return name
    return "other"


def _log_files(logs_dir: Path) -> list[Path]:
    """access.log and its rolled copies (gzip by default in Caddy), oldest first."""
    try:
        found = [path for path in logs_dir.glob("access*.log*") if path.is_file()]
    except OSError:
        return []
    return sorted(found, key=lambda path: path.stat().st_mtime)


def _lines(path: Path):
    opener = gzip.open if path.suffix == ".gz" else open
    try:
        with opener(path, "rt", encoding="utf-8", errors="replace") as handle:
            yield from handle
    except (OSError, EOFError):
        return  # a file still being rolled, or cut: what was read counts


def read_log(logs_dir: Path) -> dict[str, Any]:
    """Per day: {scope: (networks, requests)} and {route: (requests, 4xx, 5xx)}, from the whole log."""
    networks: dict[tuple[str, str], set[str]] = defaultdict(set)
    requests: dict[tuple[str, str], int] = defaultdict(int)
    routes: dict[tuple[str, str], list[int]] = defaultdict(lambda: [0, 0, 0])
    for path in _log_files(logs_dir):
        for line in _lines(path):
            try:
                entry = json.loads(line)
                moment = float(entry["ts"])
                request = entry["request"]
                uri = str(request.get("uri") or "")
                status = int(entry.get("status") or 0)
            except (ValueError, KeyError, TypeError, AttributeError):
                continue
            day = datetime.fromtimestamp(moment, timezone.utc).strftime("%Y-%m-%d")
            net = str(request.get("remote_ip") or request.get("client_ip") or "?")
            agents = (request.get("headers") or {}).get("User-Agent") or [""]
            match = APP_AGENT.match(str(agents[0]))
            scopes = ["app", f"v:{match.group(1)}"] if match else ["web"]
            for scope in scopes:
                networks[(day, scope)].add(net)
                requests[(day, scope)] += 1
            row = routes[(day, route_of(uri))]
            row[0] += 1
            row[1] += 400 <= status < 500
            row[2] += status >= 500
    return {
        "daily": {key: (len(networks[key]), requests[key]) for key in requests},
        "routes": {key: tuple(value) for key, value in routes.items()},
    }


def _signature(logs_dir: Path) -> tuple:
    try:
        return tuple((path.name, path.stat().st_size, int(path.stat().st_mtime)) for path in _log_files(logs_dir))
    except OSError:
        return ()


def ingest(settings: Settings, connection: sqlite3.Connection, state: dict[str, Any], force: bool = False) -> bool:
    """Counts the log into the tables when it changed and the last count is older than
    INGEST_EVERY_S; [state] keeps the signature of the last one. Returns whether it counted."""
    now = time.monotonic()
    signature = _signature(settings.logs_dir)
    if not signature or (not force and (signature == state.get("signature") or now - state.get("at", -INGEST_EVERY_S) < INGEST_EVERY_S)):
        return False
    counted = read_log(settings.logs_dir)
    connection.execute("BEGIN IMMEDIATE")
    try:
        for (day, scope), (nets, total) in counted["daily"].items():
            connection.execute(
                "INSERT INTO usage_daily(day, scope, networks, requests) VALUES (?, ?, ?, ?)"
                " ON CONFLICT(day, scope) DO UPDATE SET networks = excluded.networks, requests = excluded.requests WHERE excluded.requests >= usage_daily.requests",
                (day, scope, nets, total),
            )
        for (day, route), (total, client, server) in counted["routes"].items():
            connection.execute(
                "INSERT INTO usage_routes(day, route, requests, client_errors, server_errors) VALUES (?, ?, ?, ?, ?)"
                " ON CONFLICT(day, route) DO UPDATE SET requests = excluded.requests, client_errors = excluded.client_errors,"
                " server_errors = excluded.server_errors WHERE excluded.requests >= usage_routes.requests",
                (day, route, total, client, server),
            )
        cutoff = (datetime.now(timezone.utc) - timedelta(days=KEEP_DAYS)).strftime("%Y-%m-%d")
        connection.execute("DELETE FROM usage_daily WHERE day < ?", (cutoff,))
        connection.execute("DELETE FROM usage_routes WHERE day < ?", (cutoff,))
        connection.execute("COMMIT")
    except BaseException:
        connection.execute("ROLLBACK")
        raise
    state["signature"], state["at"] = signature, now
    return True


def report(connection: sqlite3.Connection, days: int = 30, today: datetime | None = None) -> dict[str, Any]:
    """The last [days] days: one row per day with the networks and requests of the app and of the
    web, the app versions seen per day, and the requests per route."""
    today = today or datetime.now(timezone.utc)
    first = (today - timedelta(days=days - 1)).strftime("%Y-%m-%d")
    series: dict[str, dict[str, Any]] = {}
    for row in connection.execute("SELECT day, scope, networks, requests FROM usage_daily WHERE day >= ? ORDER BY day", (first,)):
        entry = series.setdefault(row["day"], {"day": row["day"], "versions": {}})
        if row["scope"] in ("app", "web"):
            entry[row["scope"]] = {"networks": row["networks"], "requests": row["requests"]}
        elif row["scope"].startswith("v:"):
            entry["versions"][row["scope"][2:]] = row["networks"]
    routes: dict[str, dict[str, Any]] = {}
    for row in connection.execute("SELECT day, route, requests, client_errors, server_errors FROM usage_routes WHERE day >= ? ORDER BY day", (first,)):
        entry = routes.setdefault(row["route"], {"route": row["route"], "label": ROUTE_LABELS.get(row["route"], row["route"]), "days": {}})
        entry["days"][row["day"]] = {"requests": row["requests"], "clientErrors": row["client_errors"], "serverErrors": row["server_errors"]}
    return {"days": days, "series": list(series.values()), "routes": sorted(routes.values(), key=lambda r: -sum(d["requests"] for d in r["days"].values()))}
