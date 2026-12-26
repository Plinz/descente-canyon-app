"""Health of the host the server runs on, and the jobs asked for from the tool.

The tool is a container: it sees neither systemd nor docker. Two small scripts of the host
(deploy/host-status.sh, deploy/run-request.sh, installed by update.sh) bridge that:

* host-status.sh writes ``<data>/host/status.json`` every two minutes: the state of the dc-* timers
  and services (last start, last end, result) and of the containers;
* a job asked for in the tool is an empty file ``<data>/host/requests/<job>``: dc-run-request.path
  notices it and run-request.sh starts the matching service (a fixed list of names, whatever the
  file holds). The tool signs nothing and runs nothing itself.

The memory, load and disk come straight from /proc and the data volume (the container shares the
host's kernel). Alerts are only judged here, from those.
"""
from __future__ import annotations

import json
import os
import shutil
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from ..config import Settings

AGENT_STALE_S = 10 * 60
"""The status file is written every 2 minutes: older means the host's timer stopped."""
DISK_WARN, DISK_BAD = 0.10, 0.05
"""Share of free disk below which the tool warns."""
MEMORY_WARN = 0.08

# name -> (label, schedule shown, hours after which a run is overdue, asked for at once ok)
JOBS: dict[str, dict[str, Any]] = {
    "catalog": {"label": "Catalogue", "schedule": "chaque nuit à 02:15 UTC", "lateH": 36, "runnable": True,
                "help": "Relit une tranche des fiches du site et republie le catalogue (une vingtaine de minutes)."},
    "predictions": {"label": "Estimations de débit", "schedule": "00:20, 06:40, 12:40 et 18:40 UTC", "lateH": 8, "runnable": True,
                    "help": "Recalcule les estimations de tous les canyons (une demi-heure à une heure)."},
    "reports": {"label": "Derniers débits", "schedule": "toutes les 15 min", "lateH": 2, "runnable": True,
                "help": "Relit la grille des derniers débits du site et réestime les canyons concernés."},
    "app-canyons": {"label": "Canyons ajoutés", "schedule": "toutes les 10 min", "lateH": 2, "runnable": True,
                    "help": "Publie les canyons approuvés dans le catalogue de l'app."},
    "vigilance": {"label": "Vigilance Météo-France", "schedule": "toutes les 10 min", "lateH": 1, "runnable": True,
                  "help": "Relit le dernier bulletin de vigilance (orages, pluie, crues) et le publie s'il a changé."},
    "backup": {"label": "Sauvegarde", "schedule": "chaque nuit à 04:40 UTC", "lateH": 36, "runnable": True,
               "help": "Sauvegarde chiffrée (restic) de la base, des états et des clés."},
    "tiles": {"label": "Fond de carte", "schedule": "le 3 de chaque mois, 03:30 UTC", "lateH": None, "runnable": True,
              "help": "Reconstruit les tuiles de carte : plusieurs heures, à ne lancer qu'à bon escient."},
}


class HostError(Exception):
    def __init__(self, code: str, status: int) -> None:
        super().__init__(code)
        self.code = code
        self.status = status


def _dir(settings: Settings) -> Path:
    return settings.data_dir / "host"


def _parse(value: Any) -> datetime | None:
    try:
        return datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    except ValueError:
        return None


def _iso(moment: datetime) -> str:
    return moment.astimezone(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _meminfo() -> dict[str, int] | None:
    try:
        found = {}
        for line in Path("/proc/meminfo").read_text(encoding="utf-8").splitlines():
            name, _, rest = line.partition(":")
            if name in ("MemTotal", "MemAvailable", "SwapTotal", "SwapFree"):
                found[name] = int(rest.split()[0]) * 1024
        return found if "MemTotal" in found and "MemAvailable" in found else None
    except (OSError, ValueError, IndexError):
        return None


def system(settings: Settings) -> dict[str, Any]:
    """Memory, load, uptime and disk of the host, as the container sees them."""
    result: dict[str, Any] = {"cpus": os.cpu_count()}
    try:
        load = os.getloadavg()
        result["load"] = [round(value, 2) for value in load]
    except OSError:
        result["load"] = None
    memory = _meminfo()
    result["memory"] = memory and {"total": memory["MemTotal"], "available": memory["MemAvailable"],
                                   "swapUsed": memory.get("SwapTotal", 0) - memory.get("SwapFree", 0)}
    try:
        result["uptimeS"] = int(float(Path("/proc/uptime").read_text(encoding="utf-8").split()[0]))
    except (OSError, ValueError, IndexError):
        result["uptimeS"] = None
    try:
        usage = shutil.disk_usage(settings.data_dir)
        result["disk"] = {"total": usage.total, "free": usage.free}
    except OSError:
        result["disk"] = None
    return result


def _read(settings: Settings) -> dict[str, Any] | None:
    try:
        data = json.loads((_dir(settings) / "status.json").read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    return data if isinstance(data, dict) and data.get("schema") == 1 else None


def _alert(level: str, kind: str, label: str, text: str, since: str | None = None) -> dict[str, Any]:
    return {"level": level, "type": kind, "label": label, "text": text, **({"since": since} if since else {})}


def _hours(moment: datetime | None, now: datetime) -> float | None:
    return None if moment is None else (now - moment).total_seconds() / 3600


def judge(data: dict[str, Any] | None, sys_info: dict[str, Any], now: datetime) -> tuple[dict[str, Any], list[dict[str, Any]]]:
    """(the jobs and containers as shown, the alerts). [data]: the host's status file, None when the
    host never wrote it."""
    alerts: list[dict[str, Any]] = []
    disk, memory = sys_info.get("disk"), sys_info.get("memory")
    if disk and disk["total"]:
        free = disk["free"] / disk["total"]
        if free < DISK_WARN:
            alerts.append(_alert("bad" if free < DISK_BAD else "warn", "DISK", "Disque", f"{round(free * 100)} % de libre"))
    if memory and memory["total"] and memory["available"] / memory["total"] < MEMORY_WARN:
        alerts.append(_alert("warn", "MEMORY", "Mémoire", f"{round(100 * memory['available'] / memory['total'])} % disponible"))

    if data is None:
        alerts.append(_alert("warn", "NO_AGENT", "Hôte",
                             "Le script d'état de l'hôte n'a jamais écrit : lancer update.sh sur le VPS (état des tâches, lancement à la main, sauvegarde)."))
        return {"agent": None, "jobs": [], "timers": [], "containers": []}, alerts

    at = _parse(data.get("at"))
    age = None if at is None else max(0.0, (now - at).total_seconds())
    stale = age is None or age > AGENT_STALE_S
    agent = {"at": data.get("at"), "ageS": None if age is None else round(age), "stale": stale}
    if stale:
        alerts.append(_alert("bad", "AGENT_STALE", "Hôte", "Le script d'état de l'hôte n'écrit plus (dc-host-status.timer)", data.get("at")))

    services = {s["name"]: s for s in data.get("services") or [] if isinstance(s, dict) and "name" in s}
    timers = {t["name"]: t for t in data.get("timers") or [] if isinstance(t, dict) and "name" in t}
    jobs = []
    for job, info in JOBS.items():
        unit = f"dc-{job}"
        service, timer = services.get(unit), timers.get(unit)
        entry: dict[str, Any] = {"job": job, "label": info["label"], "schedule": info["schedule"], "help": info["help"],
                                 "installed": service is not None, "running": False}
        if service is not None:
            running = service.get("state") in ("active", "activating", "reloading")
            started, finished = _parse(service.get("startedAt")), _parse(service.get("finishedAt"))
            failed = service.get("state") == "failed" or (service.get("result") not in (None, "", "success") and not running)
            entry.update({"running": running, "state": service.get("state"), "result": service.get("result"), "exitCode": service.get("exitCode"),
                          "startedAt": service.get("startedAt"), "finishedAt": service.get("finishedAt"), "failed": failed})
            if finished and started and finished >= started:
                entry["seconds"] = round((finished - started).total_seconds())
            if failed:
                alerts.append(_alert("bad", "JOB_FAILED", info["label"], f"Dernier passage en échec (code {service.get('exitCode')})", service.get("finishedAt")))
            elif not running and info["lateH"] and started is not None:
                overdue = _hours(started, now)
                if overdue is not None and overdue > info["lateH"]:
                    alerts.append(_alert("warn", "JOB_LATE", info["label"], f"Pas de passage depuis {round(overdue)} h (attendu : {info['schedule']})", service.get("startedAt")))
        if timer is not None:
            entry.update({"timerActive": bool(timer.get("active")), "timerEnabled": bool(timer.get("enabled")),
                          "lastTriggerAt": timer.get("lastTriggerAt"), "nextAt": timer.get("nextAt")})
            if info["lateH"] and not timer.get("active"):
                alerts.append(_alert("warn", "TIMER_OFF", info["label"], "Le minuteur est arrêté : la tâche ne se lance plus toute seule"))
        if job == "backup" and service is None:
            alerts.append(_alert("warn", "NO_BACKUP", "Sauvegarde", "Aucune sauvegarde configurée (server/README.md, étape 7)"))
        jobs.append(entry)

    containers = []
    for container in data.get("containers") or []:
        if not isinstance(container, dict):
            continue
        containers.append(container)
        if container.get("state") != "running":
            alerts.append(_alert("bad", "CONTAINER", f"Conteneur {container.get('name')}", f"État : {container.get('state')} ({container.get('status')})"))
    return {"agent": agent, "jobs": jobs, "containers": containers}, alerts


def status(settings: Settings, now: datetime | None = None) -> dict[str, Any]:
    now = now or datetime.now(timezone.utc)
    info = system(settings)
    view, alerts = judge(_read(settings), info, now)
    return {"computedAt": _iso(now), "system": info, **view, "alerts": alerts}


def alert_count(settings: Settings, now: datetime | None = None) -> int:
    now = now or datetime.now(timezone.utc)
    return len(judge(_read(settings), system(settings), now)[1])


def request_job(settings: Settings, job: str, now: datetime | None = None) -> dict[str, Any]:
    """Asks the host to start [job] now. Raises HostError when it cannot."""
    if job not in JOBS or not JOBS[job]["runnable"]:
        raise HostError("UNKNOWN_JOB", 404)
    now = now or datetime.now(timezone.utc)
    data = _read(settings)
    at = _parse(data.get("at")) if data else None
    if data is None or at is None or (now - at).total_seconds() > AGENT_STALE_S:
        raise HostError("HOST_AGENT_MISSING", 503)
    service = next((s for s in data.get("services") or [] if isinstance(s, dict) and s.get("name") == f"dc-{job}"), None)
    if service is None:
        raise HostError("JOB_NOT_INSTALLED", 409)
    if service.get("state") in ("active", "activating", "reloading"):
        raise HostError("ALREADY_RUNNING", 409)
    requests = _dir(settings) / "requests"
    if not requests.is_dir():
        raise HostError("HOST_AGENT_MISSING", 503)
    try:
        fd = os.open(requests / job, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
    except FileExistsError as exc:
        raise HostError("ALREADY_REQUESTED", 409) from exc
    except OSError as exc:
        raise HostError("HOST_AGENT_MISSING", 503) from exc
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        handle.write(_iso(now) + "\n")
    return {"job": job, "requestedAt": _iso(now)}
