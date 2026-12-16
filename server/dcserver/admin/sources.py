"""What the "Sources" page shows: the health file of the predictions job (predictions/health.py),
with what has happened since it was written."""
from __future__ import annotations

import json
from datetime import date, datetime, timezone
from typing import Any

from ..config import Settings
from ..predictions import health

# Full runs are 6 hours apart: an older file means the job no longer finishes.
STALE_H = 8


def _read(settings: Settings) -> dict[str, Any]:
    return health.load(settings.data_dir / "predictions")


def _last_grid_error(settings: Settings, since: str) -> str | None:
    """The error of the "derniers débits" grid at the last quarter-hour run, when it is newer than
    the file."""
    try:
        report = json.loads((settings.reports_dir / "reports-latest.json").read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    newer = str(report.get("startedAt", ""))[:19] > since[:19]
    return str(report["gridError"]) if newer and report.get("gridError") else None


def _days_since(since: Any, now: datetime) -> int | None:
    """Whole days from the day of [since] (a date or a timestamp) to today (UTC)."""
    try:
        return max(0, (now.date() - date.fromisoformat(str(since)[:10])).days)
    except ValueError:
        return None


def summary(settings: Settings, now: datetime | None = None) -> dict[str, Any]:
    """The sources and the alerts; ``computedAt`` None before the first run."""
    data = _read(settings)
    if not data:
        return {"computedAt": None, "stale": False, "sources": [], "alerts": []}
    sources, alerts = data["sources"], list(data["alerts"])
    now = now or datetime.now(timezone.utc)
    for alert in alerts:
        if alert.get("since"):
            alert["days"] = _days_since(alert["since"], now)
    computed = datetime.fromisoformat(data["computedAt"].replace("Z", "+00:00"))
    stale = (now - computed).total_seconds() > STALE_H * 3600
    if stale:
        alerts.insert(0, {"source": None, "label": "Tâche des estimations", "kind": "job", "level": "bad", "type": "STALE",
                          "gauges": 0, "canyons": 0, "since": data["computedAt"], "days": _days_since(data["computedAt"], now)})
    error = _last_grid_error(settings, data["computedAt"])
    if error and not any(a["source"] == health.SITE and a["level"] == "bad" for a in alerts):
        alerts.append({"source": health.SITE, "label": "descente-canyon.com", "kind": "site", "level": "warn", "type": "GRID",
                       "gauges": 0, "canyons": 0, "error": error})
    return {"computedAt": data["computedAt"], "today": data["today"], "stale": stale, "sources": sources, "alerts": alerts}


def alert_count(settings: Settings) -> int:
    return len(summary(settings)["alerts"])


def detail(settings: Settings, source_id: str) -> dict[str, Any] | None:
    data = _read(settings)
    source = next((s for s in data.get("sources", []) if s["id"] == source_id), None)
    if source is None:
        return None
    return {"today": data["today"], "source": source, "gauges": data["gauges"].get(source_id, [])}
