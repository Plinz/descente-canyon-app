"""What the dashboard and the "Serveur" page of the admin tool show: counts, the last runs of the
scheduled jobs, the manifest the phones read, storage, and the latest contributions."""
from __future__ import annotations

import json
import shutil
import sqlite3
from datetime import datetime, timedelta, timezone
from typing import Any

from .. import manifest
from ..config import Settings
from ..tracks.canyons import CanyonReference

ACTIVITY_DAYS = 30
ACTIVITY_ITEMS = 40

CATALOG_KEYS = ("startedAt", "finishedAt", "published", "unchanged", "aborted", "detail", "appCanyons", "dataVersion", "dryRun", "counts", "catalogChanges")
PREDICTION_KEYS = ("startedAt", "finishedAt", "published", "aborted", "detail", "unpublished", "estimated", "ready", "modelVersion", "gridCells", "gridError", "gaugeError", "dryRun", "size")


def iso(moment: datetime) -> str:
    return moment.astimezone(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def since_dates(now: datetime) -> dict[str, str]:
    return {"day": iso(now - timedelta(days=1)), "week": iso(now - timedelta(days=7)), "month": iso(now - timedelta(days=30))}


def latest_report(settings: Settings, job: str, keys: tuple[str, ...] = CATALOG_KEYS) -> dict | None:
    """The newest report of [job] (reports/<job>-<UTC time>.json), cut to [keys]."""
    if not settings.reports_dir.exists():
        return None
    for path in sorted(settings.reports_dir.glob(f"{job}-*.json"), reverse=True)[:1]:
        try:
            report = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return {"unreadable": path.name}
        result = {key: report[key] for key in keys if key in report}
        if isinstance(result.get("catalogChanges"), list):
            result["catalogChanges"] = len(result["catalogChanges"])
        debit_pages = report.get("debitPages")
        if isinstance(debit_pages, dict):
            result["debitPages"] = {key: debit_pages.get(key) for key in ("newReports", "read", "neverRead")}
        live = report.get("liveCheck")
        if isinstance(live, dict):
            result["liveCheck"] = {key: value for key, value in live.items() if isinstance(value, (int, float, str, bool)) or value is None}
        result["file"] = path.name
        return result
    return None


HISTORY_JOBS = {"catalog": CATALOG_KEYS, "predictions": PREDICTION_KEYS}
HISTORY_LIMIT = 30


def _seconds(start: Any, end: Any) -> int | None:
    try:
        return max(0, round((datetime.fromisoformat(str(end)) - datetime.fromisoformat(str(start))).total_seconds()))
    except ValueError:
        return None


def job_history(settings: Settings, job: str, limit: int = HISTORY_LIMIT) -> list[dict]:
    """The last [limit] runs of [job] (catalog or predictions), newest first: when, how long, how it
    ended and the numbers that tell a drift (sheets read, canyons estimated, size). The quarter-hour
    jobs keep only their latest report, so they have no history."""
    keys = HISTORY_JOBS[job]
    if not settings.reports_dir.exists():
        return []
    runs = []
    for path in sorted(settings.reports_dir.glob(f"{job}-*.json"), reverse=True)[:limit]:
        try:
            report = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            runs.append({"file": path.name, "outcome": "UNREADABLE"})
            continue
        if not isinstance(report, dict):
            runs.append({"file": path.name, "outcome": "UNREADABLE"})
            continue
        outcome = "ABORTED" if report.get("aborted") else "DRY" if report.get("dryRun") else "UNCHANGED" if report.get("unchanged") else "OK"
        counts = report.get("counts") if isinstance(report.get("counts"), dict) else {}
        run = {
            "file": path.name,
            "startedAt": report.get("startedAt"),
            "finishedAt": report.get("finishedAt"),
            "seconds": _seconds(report.get("startedAt"), report.get("finishedAt")),
            "outcome": outcome,
            "aborted": report.get("aborted"),
            "detail": report.get("detail"),
            "published": report.get("published"),
        }
        errors = [report.get(key) for key in ("gridError", "gaugeError") if report.get(key)]
        if errors:
            run["errors"] = [str(e)[:200] for e in errors]
        for key in ("estimated", "ready", "size", "appCanyons", "dataVersion", "modelVersion"):
            if key in keys and key in report:
                run[key] = report[key]
        if counts.get("canyons") is not None:
            run["canyons"] = counts["canyons"]
        changes = report.get("catalogChanges")
        if changes is not None:
            run["catalogChanges"] = len(changes) if isinstance(changes, list) else changes
        runs.append(run)
    return runs


def latest_journal(settings: Settings, look_back: int = 12) -> dict | None:
    """The journal of the estimates (predictions/journal.py) as the latest predictions run that
    reached it left it, with the published and shadow model versions."""
    if not settings.reports_dir.exists():
        return None
    for path in sorted(settings.reports_dir.glob("predictions-*.json"), reverse=True)[:look_back]:
        try:
            report = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        journal = report.get("journal")
        if isinstance(journal, dict):
            return {**journal, "model": report.get("modelVersion"), "shadow": report.get("shadow"), "at": report.get("finishedAt")}
    return None


def manifest_summary(settings: Settings) -> dict:
    """The manifest as last signed (its state file): sequence, switches, messages, files."""
    try:
        state = manifest.load_state(settings)
    except (OSError, ValueError) as exc:
        return {"error": repr(exc)[:200]}
    catalogs = state.get("catalogs") or []
    latest = catalogs[-1] if catalogs else None
    predictions = state.get("predictions")
    return {
        "sequence": state.get("sequence"),
        "generatedAt": state.get("generatedAt"),
        "minVersionCode": state.get("minVersionCode"),
        "features": state.get("features", {}),
        "messages": [
            {"id": m.get("id"), "level": m.get("level"), "text": (m.get("text") or {}).get("fr", ""), "link": m.get("link")}
            for m in state.get("messages", [])
        ],
        "catalog": {key: latest.get(key) for key in ("dataVersion", "schemaVersion", "canyonCount", "size", "path")} if latest else None,
        "catalogCount": len(catalogs),
        "predictions": {key: predictions.get(key) for key in ("dataVersion", "size", "path") if key in predictions}
        if isinstance(predictions, dict)
        else None,
    }


def storage(settings: Settings) -> dict:
    sizes = {}
    for suffix in ("", "-wal"):
        path = settings.database_path.with_name(settings.database_path.name + suffix)
        sizes[suffix or "db"] = path.stat().st_size if path.exists() else 0
    try:
        usage = shutil.disk_usage(settings.data_dir)
        disk = {"total": usage.total, "free": usage.free}
    except OSError:
        disk = None
    return {"databaseBytes": sizes["db"] + sizes["-wal"], "disk": disk}


def table_counts(connection: sqlite3.Connection, now: datetime) -> dict:
    since = since_dates(now)
    one = lambda sql, *params: connection.execute(sql, params).fetchone()[0]  # noqa: E731
    return {
        "proposals": {
            "pending": one("SELECT COUNT(*) FROM canyon_proposals WHERE status = 'PENDING'"),
            "week": one("SELECT COUNT(*) FROM canyon_proposals WHERE created_at >= ?", since["week"]),
            "decidedMonth": one("SELECT COUNT(*) FROM canyon_proposals WHERE decided_at >= ?", since["month"]),
        },
        "appCanyons": {
            "published": one("SELECT COUNT(*) FROM app_canyons WHERE status = 'PUBLISHED'"),
            "hidden": one("SELECT COUNT(*) FROM app_canyons WHERE status = 'HIDDEN'"),
        },
        "feedback": {
            "new": one("SELECT COUNT(*) FROM feedback WHERE status = 'NEW'"),
            "open": one("SELECT COUNT(*) FROM feedback WHERE status IN ('NEW', 'READ', 'PLANNED')"),
            "week": one("SELECT COUNT(*) FROM feedback WHERE created_at >= ?", since["week"]),
        },
        "shares": {
            "active": one("SELECT COUNT(*) FROM shares WHERE expires_at >= ?", iso(now)),
            "week": one("SELECT COUNT(*) FROM shares WHERE created_at >= ?", since["week"]),
        },
        "blockedAuthors": one("SELECT COUNT(*) FROM blocked_authors"),
    }


def activity(connection: sqlite3.Connection, reference: CanyonReference, now: datetime) -> list[dict[str, Any]]:
    """The latest contributions of the last 30 days, newest first: tracks, proposals and their
    decisions, messages of the idea box."""
    since = iso(now - timedelta(days=ACTIVITY_DAYS))
    entries = reference.entries()
    name = lambda canyon_id: (entries.get(canyon_id) or {}).get("name") or f"#{canyon_id}"  # noqa: E731
    items: list[dict[str, Any]] = []
    for row in connection.execute(
        "SELECT id, canyon_id, role, created_at, length_m FROM tracks WHERE created_at >= ? ORDER BY created_at DESC LIMIT ?", (since, ACTIVITY_ITEMS)
    ):
        items.append({"type": "track", "id": row["id"], "at": row["created_at"], "canyonId": row["canyon_id"], "canyonName": name(row["canyon_id"]), "role": row["role"], "lengthM": row["length_m"]})
    for row in connection.execute(
        """SELECT id, kind, canyon_id, content, status, created_at, decided_at FROM canyon_proposals
           WHERE created_at >= ? OR decided_at >= ? ORDER BY COALESCE(decided_at, created_at) DESC LIMIT ?""",
        (since, since, ACTIVITY_ITEMS),
    ):
        try:
            title = json.loads(row["content"]).get("nom") or ""
        except ValueError:
            title = ""
        base = {"id": row["id"], "kind": row["kind"], "canyonId": row["canyon_id"], "name": title}
        if row["created_at"] >= since:
            items.append({"type": "proposal", "at": row["created_at"], **base})
        if row["decided_at"] and row["decided_at"] >= since and row["status"] != "WITHDRAWN":
            items.append({"type": "decision", "at": row["decided_at"], "status": row["status"], **base})
    for row in connection.execute(
        "SELECT id, kind, text, status, created_at FROM feedback WHERE created_at >= ? ORDER BY created_at DESC LIMIT ?", (since, ACTIVITY_ITEMS)
    ):
        items.append({"type": "feedback", "id": row["id"], "at": row["created_at"], "kind": row["kind"], "status": row["status"], "excerpt": row["text"].split("\n", 1)[0][:100]})
    items.sort(key=lambda item: item["at"], reverse=True)
    return items[:ACTIVITY_ITEMS]
