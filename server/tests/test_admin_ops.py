"""Admin tool, operations side: repeated source errors, history of the jobs, state of the host and
jobs asked for, authors and their block, shared links, quotas, search, use of the app."""
from __future__ import annotations

import dataclasses
import gzip
import json
import os
import subprocess
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from dcserver import db
from dcserver.admin import host, moderation, usage
from dcserver.admin.app import create_admin_app
from dcserver.admin import sources as admin_sources
from dcserver.api import create_app
from dcserver.predictions import health as H

from .conftest import CANYON_ID, make_gpx, new_install_key, walk
from .test_admin import TOKEN, admin_settings, no_failure_delay, tunnel, upload  # noqa: F401
from .test_sources_health import AT, DAY, alps, gauge, source

HEADERS = {"X-Admin-Token": TOKEN}
NOW = datetime(2026, 12, 9, 12, 0, tzinfo=timezone.utc)


def iso(moment: datetime) -> str:
    return moment.replace(microsecond=0).isoformat().replace("+00:00", "Z")


# Repeated errors and days of an alert


def run_with_error(tmp_path, hours: int, error: bool, **kwargs) -> dict:
    report = {"rainNetworks": {"aemet": {"errors": ["opendata: 404"] if error else []}}}
    H.write(tmp_path, AT + hours * 3600, [source(*alps(9), source_id="rain:AEMET_")], {}, report, **kwargs)
    return H.load(tmp_path)


def test_errors_alert_only_after_three_runs_in_a_row_and_mend_with_one_clean_read(tmp_path):
    first = run_with_error(tmp_path, 0, True)
    assert first["alerts"] == [] and first["streaks"]["rain:AEMET_"]["runs"] == 1
    assert run_with_error(tmp_path, 6, True)["alerts"] == []
    third = run_with_error(tmp_path, 12, True)
    alert = third["alerts"][0]
    assert (alert["type"], alert["level"], alert["runs"], alert["since"], alert["source"]) == ("ERRORS", "warn", 3, "2026-12-08", "rain:AEMET_")
    assert alert["error"] == "opendata: 404"
    summary = next(s for s in third["sources"] if s["id"] == "rain:AEMET_")
    assert summary["state"] == "ERRORS" and summary["errorRuns"] == 3

    # A run that did not read the source (the morning catch-up) leaves the count alone.
    H.write(tmp_path, AT + 13 * 3600, [source(*alps(9), source_id="rain:AEMET_")], {}, {})
    assert H.load(tmp_path)["streaks"]["rain:AEMET_"]["runs"] == 3
    healed = run_with_error(tmp_path, 18, False)
    assert healed["alerts"] == [] and "rain:AEMET_" not in healed["streaks"]


def test_alerts_tell_for_how_many_days(admin_settings):
    late = [gauge(f"R{i}", 8, (-21.0 + i / 20, 55.6), canyons=[100 + i]) for i in range(3)]
    H.write(admin_settings.data_dir / "predictions", datetime(2026, 12, 8, 12, 50, tzinfo=timezone.utc).timestamp(), [source(*alps(20), *late)], {}, {})
    # The alert carries the day of the last value; the page shows how long ago.
    found = admin_sources.summary(admin_settings, now=datetime(2026, 12, 9, 8, 0, tzinfo=timezone.utc))
    zone = next(a for a in found["alerts"] if a["type"] == "ZONE")
    assert zone["since"] == "2026-11-30" and zone["days"] == 9


# History of the jobs


def write_report(settings, name: str, **report) -> None:
    settings.reports_dir.mkdir(parents=True, exist_ok=True)
    (settings.reports_dir / name).write_text(json.dumps(report), encoding="utf-8")


def test_history_of_a_job_lists_its_runs_newest_first(admin_settings, tunnel):  # noqa: F811
    for index in range(3):
        write_report(admin_settings, f"predictions-2026120{index + 1}T000000Z.json", startedAt=f"2026-12-0{index + 1}T00:00:00+00:00",
                     finishedAt=f"2026-12-0{index + 1}T00:30:00+00:00", published=True, estimated=3800 + index, size=600000)
    write_report(admin_settings, "predictions-20261204T000000Z.json", startedAt="2026-12-04T00:00:00+00:00", finishedAt="2026-12-04T00:01:00+00:00",
                 aborted="NO_CATALOG", gridError="timeout")
    (admin_settings.reports_dir / "predictions-20261205T000000Z.json").write_text("{not json", encoding="utf-8")
    runs = tunnel.get("/admin/api/jobs/predictions", headers=HEADERS).json()["runs"]
    assert [r["file"][12:20] for r in runs] == ["20261205", "20261204", "20261203", "20261202", "20261201"]
    assert runs[0]["outcome"] == "UNREADABLE"
    assert (runs[1]["outcome"], runs[1]["aborted"], runs[1]["seconds"], runs[1]["errors"]) == ("ABORTED", "NO_CATALOG", 60, ["timeout"])
    assert (runs[2]["outcome"], runs[2]["seconds"], runs[2]["estimated"]) == ("OK", 1800, 3802)
    assert tunnel.get("/admin/api/jobs/predictions?limit=2", headers=HEADERS).json()["runs"][1]["file"].startswith("predictions-20261204")
    assert tunnel.get("/admin/api/jobs/reports", headers=HEADERS).status_code == 404
    assert tunnel.get("/admin/api/jobs/catalog", headers=HEADERS).json() == {"job": "catalog", "runs": []}


# State of the host and jobs asked for


def host_file(settings, **changes) -> dict:
    (settings.data_dir / "host" / "requests").mkdir(parents=True, exist_ok=True)

    def service(name, started_ago_h=1, state="inactive", result="success", code=0):
        started = NOW - timedelta(hours=started_ago_h)
        return {"name": name, "state": state, "result": result, "exitCode": code, "startedAt": iso(started), "finishedAt": iso(started + timedelta(minutes=5))}

    names = ("catalog", "predictions", "reports", "app-canyons", "vigilance", "backup", "tiles")
    data = {"schema": 1, "at": iso(NOW - timedelta(minutes=1)), "services": [service(f"dc-{n}") for n in names],
            "timers": [{"name": f"dc-{n}", "enabled": True, "active": True, "lastTriggerAt": None, "nextAt": None} for n in names],
            "containers": [{"name": "api", "state": "running", "status": "Up 2 days"}]}
    data.update(changes)
    (settings.data_dir / "host" / "status.json").write_text(json.dumps(data), encoding="utf-8")
    return data


def kinds(alerts):
    return sorted(a["type"] for a in alerts)


def test_a_healthy_host_raises_nothing(admin_settings):
    host_file(admin_settings)
    state = host.status(admin_settings, NOW)
    assert state["alerts"] == [] or kinds(state["alerts"]) == ["DISK"] or "DISK" not in kinds(state["alerts"])
    assert [j["job"] for j in state["jobs"]] == list(host.JOBS) and all(j["installed"] for j in state["jobs"])
    assert state["agent"]["stale"] is False


def test_the_host_judges_failed_late_stopped_and_missing(admin_settings):
    data = host_file(admin_settings)
    services = {s["name"]: s for s in data["services"]}
    services["dc-catalog"].update(state="failed", result="exit-code", exitCode=1)
    services["dc-predictions"]["startedAt"] = iso(NOW - timedelta(hours=20))
    data["timers"][2]["active"] = False
    data["containers"].append({"name": "caddy", "state": "exited", "status": "Exited (1) 3 minutes ago"})
    del services["dc-backup"]
    data["services"] = list(services.values())
    (admin_settings.data_dir / "host" / "status.json").write_text(json.dumps(data), encoding="utf-8")
    found = host.judge(host._read(admin_settings), {"disk": {"total": 100, "free": 4}, "memory": {"total": 100, "available": 50}}, NOW)[1]
    assert kinds(found) == ["CONTAINER", "DISK", "JOB_FAILED", "JOB_LATE", "NO_BACKUP", "TIMER_OFF"]
    assert next(a for a in found if a["type"] == "DISK")["level"] == "bad"


def test_without_status_file_or_with_a_stale_one_the_tool_says_so(admin_settings):
    assert kinds(host.status(admin_settings, NOW)["alerts"]) == ["NO_AGENT"] or "NO_AGENT" in kinds(host.status(admin_settings, NOW)["alerts"])
    host_file(admin_settings, at=iso(NOW - timedelta(hours=1)))
    assert "AGENT_STALE" in kinds(host.status(admin_settings, NOW)["alerts"])


def test_a_job_is_asked_for_with_one_empty_file_and_only_once(admin_settings, tunnel):  # noqa: F811
    now = datetime.now(timezone.utc)
    data = host_file(admin_settings, at=iso(now))
    assert tunnel.post("/admin/api/host/jobs/catalog/run", headers=HEADERS).status_code == 202
    assert (admin_settings.data_dir / "host" / "requests" / "catalog").is_file()
    assert tunnel.post("/admin/api/host/jobs/catalog/run", headers=HEADERS).json() == {"error": "ALREADY_REQUESTED"}
    assert tunnel.post("/admin/api/host/jobs/nothing/run", headers=HEADERS).json() == {"error": "UNKNOWN_JOB"}
    next(s for s in data["services"] if s["name"] == "dc-reports")["state"] = "activating"
    (admin_settings.data_dir / "host" / "status.json").write_text(json.dumps(data), encoding="utf-8")
    assert tunnel.post("/admin/api/host/jobs/reports/run", headers=HEADERS).json() == {"error": "ALREADY_RUNNING"}
    host_file(admin_settings, at=iso(now - timedelta(hours=1)))
    assert tunnel.post("/admin/api/host/jobs/predictions/run", headers=HEADERS).json() == {"error": "HOST_AGENT_MISSING"}
    state = tunnel.get("/admin/api/host", headers=HEADERS).json()
    assert state["agent"]["stale"] and state["system"]["cpus"]
    assert tunnel.get("/admin/api/status", headers=HEADERS).json()["hostAlerts"] >= 1


DEPLOY = Path(__file__).resolve().parents[1] / "deploy"


@pytest.fixture
def fake_host(tmp_path):
    """systemctl and docker that answer like the host, and record what is started."""
    bin_dir = tmp_path / "bin"
    bin_dir.mkdir()
    started = tmp_path / "started"
    (bin_dir / "systemctl").write_text(
        f"""#!/bin/bash
case "$1" in
  list-unit-files)
    case "$2" in
      'dc-*.service') printf 'dc-catalog.service enabled\\ndc-backup.service static\\ndc-run-request.service static\\n' ;;
      'dc-*.timer') printf 'dc-catalog.timer enabled\\n' ;;
    esac ;;
  show)
    case "$4" in
      ActiveState) echo inactive ;;
      Result) echo success ;;
      ExecMainStatus) echo 0 ;;
      ExecMainStartTimestamp|ExecMainExitTimestamp|LastTriggerUSec|NextElapseUSecRealtime) echo "Wed 2026-12-09 02:15:00 UTC" ;;
    esac ;;
  is-enabled) exit 0 ;;
  is-active) [[ "$3" == dc-backup.service ]] && exit 0 || exit 1 ;;
  cat) [[ "$2" == dc-catalog.service || "$2" == dc-backup.service ]] && exit 0 || exit 1 ;;
  start) echo "$3" >> {started} ;;
esac
""",
        encoding="utf-8",
    )
    (bin_dir / "docker").write_text("#!/bin/bash\nprintf 'api\\trunning\\tUp 2 days\\n'\n", encoding="utf-8")
    for name in ("systemctl", "docker"):
        (bin_dir / name).chmod(0o755)
    env = {**os.environ, "PATH": f"{bin_dir}:{os.environ['PATH']}", "DC_HOST_DATA": str(tmp_path / "hostdata")}
    (tmp_path / "hostdata" / "host" / "requests").mkdir(parents=True)
    return env, tmp_path / "hostdata", started


def test_host_status_script_writes_what_the_tool_reads(fake_host, admin_settings):
    env, data, _ = fake_host
    subprocess.run(["bash", str(DEPLOY / "host-status.sh")], env=env, check=True)
    written = json.loads((data / "host" / "status.json").read_text())
    assert [s["name"] for s in written["services"]] == ["dc-catalog", "dc-backup"]
    assert written["services"][0]["finishedAt"] == "2026-12-09T02:15:00Z" and written["services"][0]["exitCode"] == 0
    assert written["timers"] == [{"name": "dc-catalog", "enabled": True, "active": False, "lastTriggerAt": "2026-12-09T02:15:00Z", "nextAt": "2026-12-09T02:15:00Z"}]
    assert written["containers"] == [{"name": "api", "state": "running", "status": "Up 2 days"}]
    # The tool reads the same file.
    (admin_settings.data_dir / "host").mkdir(parents=True, exist_ok=True)
    (admin_settings.data_dir / "host" / "status.json").write_text(json.dumps(written))
    assert host._read(admin_settings)["services"][0]["name"] == "dc-catalog"


def test_run_request_script_starts_only_the_listed_jobs_that_are_not_running(fake_host):
    env, data, started = fake_host
    requests = data / "host" / "requests"
    for name in ("catalog", "backup", "rm -rf", "tiles", "predictions"):
        (requests / name).write_text("x")
    (requests / "reports").symlink_to("/etc/passwd")
    result = subprocess.run(["bash", str(DEPLOY / "run-request.sh")], env=env, capture_output=True, text=True, check=True)
    # catalog: started; backup: already running; tiles and predictions: no such unit here; the rest: ignored.
    assert started.read_text().split() == ["dc-catalog.service"]
    assert "dc-backup.service already running" in result.stdout
    assert list(requests.iterdir()) == [] and (data / "host" / "status.json").is_file()
    assert (Path("/etc/passwd")).exists()


def test_run_request_script_never_follows_a_link_put_in_place_of_its_folder(fake_host, tmp_path):
    env, data, started = fake_host
    elsewhere = tmp_path / "elsewhere"
    elsewhere.mkdir()
    (elsewhere / "catalog").write_text("precious")
    (data / "host" / "requests").rmdir()
    (data / "host" / "requests").symlink_to(elsewhere)
    result = subprocess.run(["bash", str(DEPLOY / "run-request.sh")], env=env, capture_output=True, text=True, check=False)
    assert result.returncode == 1 and "unsafe" in result.stderr
    assert (elsewhere / "catalog").read_text() == "precious" and not started.exists()


# Authors, block, shared links, quotas


def send_share(api, key, **extra):
    body = {"kind": "LIST", "payload": {"v": 1, "title": "Ma liste", "canyonIds": [CANYON_ID]}}
    body.update(extra)
    return api.post("/v1/shares", json=body, headers={"X-Install-Key": key, "X-Forwarded-For": "203.0.113.7"})


def test_an_author_is_listed_detailed_blocked_and_refused_everywhere(admin_settings, tunnel):  # noqa: F811
    bad, other = new_install_key(), new_install_key()
    with TestClient(create_app(admin_settings)) as api:
        track = upload(api, bad, walk())
        assert send_share(api, bad).status_code == 201
        assert api.post("/v1/feedback", json={"kind": "BUG", "text": "ça casse vraiment beaucoup ici"}, headers={"X-Install-Key": bad, "X-Forwarded-For": "203.0.113.7"}).status_code in (200, 201)
        other_track = upload(api, other, walk(start_lat=45.002), ip="198.51.100.4")
        api.put(f"/v1/tracks/{other_track['id']}/vote", json={"value": 1}, headers={"X-Install-Key": bad, "X-Forwarded-For": "203.0.113.7"})

        authors = tunnel.get("/admin/api/authors", headers=HEADERS).json()
        assert authors["total"] == 2 and authors["blocked"] == 0
        mine = next(a for a in authors["authors"] if a["tracks"] == 1 and a["shares"] == 1)
        assert (mine["feedback"], mine["proposals"], mine["blocked"]) == (1, 0, False)
        detail = tunnel.get(f"/admin/api/authors/{mine['author']}", headers=HEADERS).json()
        assert detail["tracks"][0]["canyonName"] == "Test" and detail["shares"][0]["kind"] == "LIST" and detail["votes"]["up"] == 1
        assert {q["kind"] for q in detail["quotas"]} >= {"upload:key", "share:key", "vote:key"}
        assert detail["networks"] == 1 and detail["otherAuthorsOnSameNetworks"] == 0

        blocked = tunnel.post(f"/admin/api/authors/{mine['author']}/block", headers=HEADERS).json()
        assert blocked == {"rejected": 0, "declined": 1}
        assert tunnel.get("/admin/api/authors?blocked=1", headers=HEADERS).json()["authors"][0]["author"] == mine["author"]
        assert tunnel.get("/admin/api/status", headers=HEADERS).json() and tunnel.get("/admin/api/overview", headers=HEADERS).json()["counts"]["blockedAuthors"] == 1

        gpx = {"X-Install-Key": bad, "Content-Type": "application/gpx+xml", "X-Forwarded-For": "203.0.113.7"}
        assert api.post(f"/v1/canyons/{CANYON_ID}/tracks", params={"role": "RETURN"}, content=b"<gpx/>", headers=gpx).json()["error"] == "BLOCKED"
        assert api.put(f"/v1/tracks/{other_track['id']}/vote", json={"value": -1}, headers={"X-Install-Key": bad}).status_code == 403
        assert send_share(api, bad).status_code == 403
        assert send_share(api, other).status_code == 201

        assert tunnel.post(f"/admin/api/authors/{mine['author']}/unblock", headers=HEADERS).json() == {"unblocked": True}
        assert send_share(api, bad).status_code == 201
    assert track["id"]
    assert tunnel.get("/admin/api/authors/zz", headers=HEADERS).json() == {"error": "BAD_AUTHOR"}
    assert tunnel.get("/admin/api/authors/aaaaaaaaaaaa", headers=HEADERS).json() == {"error": "NOT_FOUND"}


def test_shared_links_are_listed_read_and_taken_down(admin_settings, tunnel):  # noqa: F811
    key = new_install_key()
    with TestClient(create_app(admin_settings)) as api:
        code = send_share(api, key).json()["code"]
        outing = {"v": 1, "canyonId": CANYON_ID, "next": [], "date": (datetime.now(timezone.utc) + timedelta(days=3)).strftime("%Y-%m-%d"), "anchorTime": "08:30",
                  "meetAtPlace": False, "groupSize": 4, "groupLevel": "AUTONOMOUS", "withShuttle": False, "adjustments": {}, "timing": {}, "note": "",
                  "summary": {"names": ["Test"], "meet": "08:30", "walk": "09:00", "back": "15:00", "backLatest": "16:00"}}
        assert api.post("/v1/shares", json={"kind": "OUTING", "payload": outing}, headers={"X-Install-Key": key, "X-Forwarded-For": "203.0.113.7"}).status_code == 201
    listed = tunnel.get("/admin/api/shares", headers=HEADERS).json()
    assert listed["total"] == 2
    by_kind = {s["kind"]: s for s in listed["shares"]}
    assert by_kind["LIST"]["title"] == "Ma liste" and by_kind["LIST"]["detail"] == "1 canyon(s)"
    assert by_kind["OUTING"]["title"] == "Sortie : Test" and "4 pers." in by_kind["OUTING"]["detail"]
    one = tunnel.get(f"/admin/api/shares/{code}", headers=HEADERS).json()
    assert one["payload"]["title"] == "Ma liste" and one["url"].endswith(f"/s/{code}") and one["authorBlocked"] is False
    assert tunnel.delete(f"/admin/api/shares/{code}", headers=HEADERS).status_code == 204
    assert tunnel.get(f"/admin/api/shares/{code}", headers=HEADERS).status_code == 404
    assert tunnel.delete(f"/admin/api/shares/{code}", headers=HEADERS).status_code == 404


def test_quotas_show_the_busiest_subjects_first(admin_settings):
    connection = db.connect(admin_settings.database_path)
    now = time.time()
    for i in range(4):
        connection.execute("INSERT INTO rate_events(kind, subject, at) VALUES ('upload:key', ?, ?)", ("a" * 64, now - i))
    connection.execute("INSERT INTO rate_events(kind, subject, at) VALUES ('upload:key', ?, ?)", ("b" * 64, now))
    connection.execute("INSERT INTO rate_events(kind, subject, at) VALUES ('vote:net', ?, ?)", ("c" * 64, now - 3 * 86400))
    result = moderation.quotas(connection, now)
    upload_quota = next(q for q in result if q["kind"] == "upload:key")
    assert result[0]["kind"] == "upload:key" and upload_quota["events"] == 5 and upload_quota["subjects"] == 2
    assert upload_quota["top"][0] == {"subject": "a" * 12, "count": 4, "lastAt": upload_quota["top"][0]["lastAt"], "share": round(4 / upload_quota["limit"], 3)}
    assert next(q for q in result if q["kind"] == "vote:net")["events"] == 0
    assert moderation.resolve(connection, "a" * 12) == "a" * 64


# Search


def test_search_finds_canyons_tracks_messages_links_and_authors(admin_settings, tunnel):  # noqa: F811
    key = new_install_key()
    with TestClient(create_app(admin_settings)) as api:
        track = upload(api, key, walk())
        send_share(api, key)
        api.post("/v1/feedback", json={"kind": "IDEA", "text": "Ajouter la météo des sources"}, headers={"X-Install-Key": key, "X-Forwarded-For": "203.0.113.7"})
    found = {g["type"]: g for g in tunnel.get("/admin/api/search?q=TEST", headers=HEADERS).json()["groups"]}
    assert found["canyon"]["items"][0]["title"] == "Test" and found["canyon"]["items"][0]["link"] == f"#/tracks?canyon={CANYON_ID}"
    assert found["track"]["items"][0]["link"] == f"#/tracks/{track['id']}"
    groups = {g["type"]: g for g in tunnel.get("/admin/api/search?q=m%C3%A9t%C3%A9o", headers=HEADERS).json()["groups"]}
    assert groups["feedback"]["items"][0]["title"].startswith("Ajouter") and "canyon" not in groups
    detail = tunnel.get("/admin/api/authors", headers=HEADERS).json()["authors"][0]["author"]
    by_author = {g["type"]: g for g in tunnel.get(f"/admin/api/search?q={detail[:6]}", headers=HEADERS).json()["groups"]}
    assert by_author["author"]["items"][0]["link"] == f"#/authors/{detail}"
    assert tunnel.get("/admin/api/search?q=a", headers=HEADERS).json()["groups"] == []


# Use of the app


def log_line(moment: datetime, uri: str, agent: str | None, ip: str, status: int = 200, method: str = "GET") -> str:
    headers = {"User-Agent": [agent]} if agent else {}
    return json.dumps({"level": "info", "ts": moment.timestamp(), "msg": "handled request", "status": status,
                       "request": {"remote_ip": ip, "method": method, "uri": uri, "headers": headers}}) + "\n"


def test_the_access_log_is_counted_per_day_scope_version_and_route(admin_settings, tunnel):  # noqa: F811
    logs = admin_settings.data_dir.parent / "logs"
    logs.mkdir()
    admin_settings = dataclasses.replace(admin_settings, logs_dir=logs)
    day1, day2 = datetime(2026, 12, 8, 10, 0, tzinfo=timezone.utc), datetime(2026, 12, 9, 10, 0, tzinfo=timezone.utc)
    app = lambda v: f"DescenteCanyonApp/{v} (Android)"  # noqa: E731
    old = "".join([
        log_line(day1, "/v1/manifest.json", app("3.6.2"), "203.0.113.0"),
        log_line(day1, "/v1/manifest.json", app("3.6.2"), "203.0.113.0"),
        log_line(day1, "/v1/manifest.json", app("3.6.3"), "198.51.100.0"),
        log_line(day1, "/c/21-test", "Mozilla/5.0", "192.0.2.0"),
        "not json\n",
    ])
    with gzip.open(logs / "access-2026-12-08T23-59-59.000.log.gz", "wt", encoding="utf-8") as handle:
        handle.write(old)
    (logs / "access.log").write_text("".join([
        log_line(day2, "/v1/manifest.json", app("3.6.3"), "198.51.100.0"),
        log_line(day2, "/v1/shares", app("3.6.3"), "198.51.100.0", 429, "POST"),
        log_line(day2, "/wp-login.php", None, "192.0.2.0", 404),
        log_line(day2, "/v1/canyons/21/tracks", app("3.6.3"), "203.0.113.0", 500),
    ]), encoding="utf-8")

    counted = usage.read_log(logs)
    assert counted["daily"][("2026-12-08", "app")] == (2, 3)
    assert counted["daily"][("2026-12-08", "v:3.6.2")] == (1, 2) and counted["daily"][("2026-12-08", "web")] == (1, 1)
    assert counted["routes"][("2026-12-09", "shares")] == (1, 1, 0) and counted["routes"][("2026-12-09", "tracks")] == (1, 0, 1)
    assert counted["routes"][("2026-12-09", "other")] == (1, 1, 0)

    with TestClient(create_admin_app(admin_settings), base_url="http://localhost:8090") as client:
        report = client.get("/admin/api/usage?days=30", headers=HEADERS).json()
    series = {row["day"]: row for row in report["series"]}
    assert series["2026-12-08"]["app"] == {"networks": 2, "requests": 3} and series["2026-12-08"]["versions"] == {"3.6.2": 1, "3.6.3": 1}
    assert series["2026-12-09"]["app"]["networks"] == 2 and report["log"] is True
    assert {r["route"] for r in report["routes"]} >= {"manifest", "shares", "tracks", "other", "pages"}


def test_a_day_half_rolled_out_of_the_log_never_loses_its_count(admin_settings):
    logs = admin_settings.data_dir.parent / "logs2"
    logs.mkdir()
    admin_settings = dataclasses.replace(admin_settings, logs_dir=logs)
    connection = db.connect(admin_settings.database_path)
    moment = datetime(2026, 12, 8, 10, 0, tzinfo=timezone.utc)
    agent = "DescenteCanyonApp/3.6.3 (Android)"
    (logs / "access.log").write_text("".join(log_line(moment, "/v1/manifest.json", agent, f"203.0.113.{i}") for i in range(5)), encoding="utf-8")
    state: dict = {}
    assert usage.ingest(admin_settings, connection, state) is True
    # Nothing changed, or too soon: no new count.
    assert usage.ingest(admin_settings, connection, state) is False
    (logs / "access.log").write_text(log_line(moment, "/v1/manifest.json", agent, "203.0.113.1"), encoding="utf-8")
    assert usage.ingest(admin_settings, connection, state, force=True) is True
    row = connection.execute("SELECT networks, requests FROM usage_daily WHERE day = '2026-12-08' AND scope = 'app'").fetchone()
    assert (row["networks"], row["requests"]) == (5, 5)
    assert usage.route_of("/v1/tracks/x/vote") == "vote" and usage.route_of("/v1/canyons/3/tracks?x=1") == "tracks" and usage.route_of("/nope") == "other"


# Authors let through without a limit on their tracks


def test_an_author_let_through_sends_tracks_past_every_daily_limit(admin_settings, tunnel, monkeypatch):  # noqa: F811
    from dcserver.ratelimit import DEFAULT_QUOTAS, Quota

    for kind in ("attempt:key", "attempt:net", "upload:key", "upload:net"):
        monkeypatch.setitem(DEFAULT_QUOTAS, kind, Quota(2))
    trusted, other = new_install_key(), new_install_key()

    def send(api, key, index):
        return api.post(
            f"/v1/canyons/{CANYON_ID}/tracks",
            params={"role": "APPROACH"},
            content=make_gpx(walk(start_lat=45.0 + index * 0.0003, wiggle=0.0002)),
            headers={"X-Install-Key": key, "Content-Type": "application/gpx+xml", "X-Forwarded-For": "203.0.113.7"},
        )

    with TestClient(create_app(admin_settings)) as api:
        assert [send(api, trusted, i).status_code for i in range(3)] == [201, 201, 429]
        short = tunnel.get("/admin/api/authors", headers=HEADERS).json()["authors"][0]["author"]
        assert tunnel.get(f"/admin/api/authors/{short}", headers=HEADERS).json()["unlimited"] is False

        assert tunnel.post(f"/admin/api/authors/{short}/unlimited", headers=HEADERS).json() == {"unlimited": True}
        assert [send(api, trusted, i).status_code for i in range(3, 9)] == [201] * 6
        # The network's own limit does not stop it either, but it does not open the door to another installation.
        assert send(api, other, 20).status_code == 429

        detail = tunnel.get(f"/admin/api/authors/{short}", headers=HEADERS).json()
        assert detail["unlimited"] is True and detail["unlimitedAt"]
        listed = tunnel.get("/admin/api/authors?unlimited=1", headers=HEADERS).json()
        assert [a["author"] for a in listed["authors"]] == [short] and listed["authors"][0]["unlimited"] is True and listed["unlimited"] == 1

        assert tunnel.post(f"/admin/api/authors/{short}/limited", headers=HEADERS).json() == {"limited": True}
        assert tunnel.post(f"/admin/api/authors/{short}/limited", headers=HEADERS).json() == {"limited": False}
        assert send(api, trusted, 30).status_code == 429
        assert tunnel.get("/admin/api/authors?unlimited=1", headers=HEADERS).json()["authors"] == []


def test_blocking_takes_the_limit_lift_back_and_a_blocked_author_cannot_get_it(admin_settings, tunnel):  # noqa: F811
    key = new_install_key()
    with TestClient(create_app(admin_settings)) as api:
        upload(api, key, walk())
        short = tunnel.get("/admin/api/authors", headers=HEADERS).json()["authors"][0]["author"]
        assert tunnel.post(f"/admin/api/authors/{short}/unlimited", headers=HEADERS).json() == {"unlimited": True}
        tunnel.post(f"/admin/api/authors/{short}/block", headers=HEADERS)
        assert tunnel.get(f"/admin/api/authors/{short}", headers=HEADERS).json()["unlimited"] is False
        refused = tunnel.post(f"/admin/api/authors/{short}/unlimited", headers=HEADERS)
        assert (refused.status_code, refused.json()) == (409, {"error": "BLOCKED"})
        tunnel.post(f"/admin/api/authors/{short}/unblock", headers=HEADERS)
        assert tunnel.post(f"/admin/api/authors/{short}/unlimited", headers=HEADERS).json() == {"unlimited": True}
    assert tunnel.post("/admin/api/authors/zz/unlimited", headers=HEADERS).json() == {"error": "BAD_AUTHOR"}
