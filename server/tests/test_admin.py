"""Admin tool: sign-in (session cookie, attempts limited), community tracks, dashboard."""
from __future__ import annotations

import dataclasses
import json

import pytest
from fastapi.testclient import TestClient

from dcserver.admin import app as admin_app
from dcserver.admin import auth as admin_auth
from dcserver.admin.app import create_admin_app
from dcserver.admin.auth import AdminAuth, client_label
from dcserver.api import create_app
from dcserver.config import load_settings

from .conftest import CANYON_ID, make_gpx, new_install_key, walk

TOKEN = "t" * 40
PAGE = {"X-DC-Admin": "1"}
INTERNET = {**PAGE, "X-Forwarded-For": "203.0.113.9", "X-Forwarded-Proto": "https"}


@pytest.fixture(autouse=True)
def no_failure_delay(monkeypatch):
    monkeypatch.setattr(admin_app, "FAILURE_DELAY_S", 0.0)


@pytest.fixture
def admin_settings(settings):
    return dataclasses.replace(settings, admin_token=TOKEN, admin_hosts=("localhost", "dc-app.fr"))


@pytest.fixture
def tunnel(admin_settings):
    with TestClient(create_admin_app(admin_settings), base_url="http://localhost:8090") as client:
        yield client


@pytest.fixture
def public(admin_settings):
    """The tool as Caddy forwards it: https, the client's address in X-Forwarded-For."""
    with TestClient(create_admin_app(admin_settings), base_url="https://dc-app.fr") as client:
        yield client


def login(client, token=TOKEN, headers=PAGE):
    return client.post("/admin/api/login", json={"token": token}, headers=headers)


def test_sign_in_opens_a_session_that_only_the_page_can_use(tunnel):
    assert tunnel.get("/admin/api/status", headers=PAGE).json() == {"error": "NOT_SIGNED_IN"}
    assert login(tunnel, "wrong-token").status_code == 401
    assert login(tunnel, headers={}).status_code == 403
    signed = login(tunnel)
    assert signed.status_code == 200
    cookie = signed.headers["set-cookie"]
    # Over the tunnel (plain http on localhost) the cookie cannot be Secure; it is HttpOnly and Strict.
    assert cookie.startswith("dc_admin=") and "HttpOnly" in cookie and "SameSite=strict" in cookie and "Path=/admin" in cookie
    assert "Secure" not in cookie
    assert tunnel.get("/admin/api/status", headers=PAGE).status_code == 200
    # The cookie alone is not enough: another site's form or image would send it too.
    assert tunnel.get("/admin/api/status").json() == {"error": "MISSING_HEADER"}
    sessions = tunnel.get("/admin/api/sessions", headers=PAGE).json()
    assert len(sessions) == 1 and sessions[0]["current"] and sessions[0]["client"].endswith("tunnel SSH")
    assert tunnel.post("/admin/api/logout", headers=PAGE).status_code == 200
    assert tunnel.get("/admin/api/status", headers=PAGE).status_code == 401


def test_through_caddy_the_cookie_is_secure_and_the_domain_accepted(public):
    signed = login(public, headers=INTERNET)
    cookie = signed.headers["set-cookie"]
    assert cookie.startswith("__Secure-dc_admin=") and "Secure" in cookie
    status = public.get("/admin/api/status", headers=INTERNET)
    assert status.status_code == 200 and status.json()["publicUrl"].startswith("https://")
    assert public.get("/admin/api/sessions", headers=INTERNET).json()[0]["client"].endswith("Internet")
    assert status.headers["x-robots-tag"] == "noindex, nofollow"


def from_ip(ip):
    return {**INTERNET, "X-Forwarded-For": ip}


def test_failed_attempts_ban_that_address_only(public, tunnel):
    for _ in range(admin_auth.FAILURES_PER_ADDRESS):
        assert login(public, "wrong-token", INTERNET).status_code == 401
    # Banned: even the right token is not compared any more, from that address.
    assert login(public, headers=INTERNET).json() == {"error": "LOCKED"}
    assert public.get("/admin/api/status", headers={**INTERNET, "X-Admin-Token": TOKEN}).status_code == 429
    # A neighbour in the same /24 is not banned, nor the tunnel.
    assert login(public, headers=from_ip("203.0.113.10")).status_code == 200
    assert login(tunnel).status_code == 200


def test_many_addresses_failing_never_lock_the_operator_out(public):
    for i in range(60):
        login(public, "wrong-token", from_ip(f"192.0.{i}.1"))
    assert login(public, headers=from_ip("100.64.0.1")).status_code == 200


def test_an_ipv6_device_is_banned_by_its_64(public):
    for i in range(admin_auth.FAILURES_PER_ADDRESS):
        assert login(public, "wrong-token", from_ip(f"2001:db8:1:2::{i + 1:x}")).status_code == 401
    # Another address of the same /64 is the same device; the next /64 is someone else.
    assert login(public, headers=from_ip("2001:db8:1:2:ffff::1")).json() == {"error": "LOCKED"}
    assert login(public, headers=from_ip("2001:db8:1:3::1")).status_code == 200


def test_banned_unit():
    assert admin_auth.banned_unit("203.0.113.9") == "203.0.113.9"
    assert admin_auth.banned_unit("::ffff:203.0.113.9") == "203.0.113.9"
    assert admin_auth.banned_unit("2001:db8:1:2:3:4:5:6") == "2001:db8:1:2::/64"
    assert admin_auth.banned_unit("not an address") == "unknown"


def test_sessions_expire_and_a_new_token_signs_everyone_out(settings):
    now = [1_800_000_000.0]
    auth = AdminAuth(settings.database_path, settings.pepper, TOKEN, clock=lambda: now[0])
    first = auth.open_session("Firefox · Linux · Internet")
    second = auth.open_session("Chrome · Android · Internet")
    assert auth.session(first) and auth.session(second) and not auth.session("x" * 43) and not auth.session(None)
    now[0] += admin_auth.IDLE_S - 60
    assert auth.session(first)
    now[0] += 120
    # [second] was last used more than a week ago, [first] a minute ago.
    assert auth.session(first) and not auth.session(second)
    assert [s["current"] for s in auth.sessions(first)] == [True]
    third = auth.open_session("Safari · iPhone · Internet")
    assert auth.close_others(third) == 1 and not auth.session(first) and auth.session(third)
    rotated = AdminAuth(settings.database_path, settings.pepper, "n" * 40, clock=lambda: now[0])
    assert not rotated.session(third)
    auth.close()
    rotated.close()


def test_client_label():
    assert client_label("Mozilla/5.0 (Android 15; Mobile; rv:133.0) Gecko/133.0 Firefox/133.0", False) == "Firefox · Android · Internet"
    assert client_label(None, True) == "Navigateur · tunnel SSH"


def test_the_tool_answers_on_the_server_domain_unless_told_otherwise():
    base = {"DC_PEPPER": "ab" * 32}
    assert load_settings({**base, "DC_DOMAIN": "dc-app.fr"}).admin_hosts == ("localhost", "127.0.0.1", "::1", "dc-app.fr")
    assert load_settings(base).admin_hosts == ("localhost", "127.0.0.1", "::1")
    assert load_settings({**base, "DC_DOMAIN": "dc-app.fr", "DC_ADMIN_HOSTS": "localhost"}).admin_hosts == ("localhost",)


def upload(client, key, points, role="APPROACH", ip="203.0.113.7"):
    response = client.post(
        f"/v1/canyons/{CANYON_ID}/tracks",
        params={"role": role},
        content=make_gpx(points),
        headers={"X-Install-Key": key, "Content-Type": "application/gpx+xml", "X-Forwarded-For": ip},
    )
    assert response.status_code == 201, response.text
    return response.json()


def test_recent_tracks_their_detail_and_takedown(admin_settings, tunnel):
    author = new_install_key()
    with TestClient(create_app(admin_settings)) as api:
        first = upload(api, author, walk())
        second = upload(api, author, walk(start_lat=45.002), role="RETURN")
        for i in range(3):
            api.put(f"/v1/tracks/{second['id']}/vote", json={"value": -1}, headers={"X-Install-Key": new_install_key(), "X-Forwarded-For": f"198.51.{i}.10"})
    headers = {"X-Admin-Token": TOKEN}

    listed = tunnel.get("/admin/api/tracks", headers=headers).json()["tracks"]
    assert [t["id"] for t in listed] == [second["id"], first["id"]]
    assert listed[0]["canyonName"] == "Test" and listed[0]["standing"] == "DISCREDITED" and listed[0]["authorTracks"] == 2
    assert "geometry" not in listed[0] and 2 <= sum(len(s) for s in listed[0]["preview"]) <= 62
    assert [t["id"] for t in tunnel.get("/admin/api/tracks?standing=DISCREDITED", headers=headers).json()["tracks"]] == [second["id"]]
    assert [t["id"] for t in tunnel.get("/admin/api/tracks?role=APPROACH&days=7", headers=headers).json()["tracks"]] == [first["id"]]
    assert tunnel.get("/admin/api/tracks?standing=BAD", headers=headers).status_code == 400

    detail = tunnel.get(f"/admin/api/tracks/{second['id']}", headers=headers).json()
    assert detail["geometry"] and detail["rawVotes"]["down"] == 3 and detail["rawVotes"]["networks"] == 3
    assert [t["id"] for t in detail["authorTracks"]] == [second["id"], first["id"]] and detail["canyonTrackCount"] == 2
    assert detail["canyon"]["points"] and detail["publicLink"].endswith(f"/c/{CANYON_ID}-test/carte?trace={second['id']}")
    gpx = tunnel.get(f"/admin/api/tracks/{second['id']}/gpx", headers=headers)
    assert gpx.headers["content-type"].startswith("application/gpx+xml") and b"<trkpt" in gpx.content

    overview = tunnel.get("/admin/api/overview", headers=headers).json()
    assert overview["tracks"]["total"] == 2 and overview["tracks"]["byStanding"] == {"NEW": 1, "DISCREDITED": 1}
    assert overview["tracks"]["sent"]["week"] == 2 and overview["tracks"]["votes"]["week"] == 3
    assert [item["type"] for item in overview["activity"]] == ["track", "track"]
    assert tunnel.get("/admin/api/status", headers=headers).json()["recentTracks"] == 2

    assert tunnel.delete(f"/admin/api/tracks/{second['id']}", headers=headers).status_code == 204
    assert tunnel.delete(f"/admin/api/tracks/{second['id']}", headers=headers).json() == {"error": "NOT_FOUND"}
    assert tunnel.get(f"/admin/api/tracks/{second['id']}", headers=headers).status_code == 404


def test_overview_without_any_data(tunnel):
    overview = tunnel.get("/admin/api/overview", headers={"X-Admin-Token": TOKEN}).json()
    assert overview["counts"]["proposals"]["pending"] == 0 and overview["activity"] == []
    assert overview["jobs"] == {"catalog": None, "predictions": None}
    assert overview["journal"] is None
    assert overview["manifest"]["sequence"] == 0 and overview["storage"]["databaseBytes"] > 0


def test_overview_shows_the_journal_of_the_latest_run_that_reached_it(tunnel, admin_settings):
    reports = admin_settings.reports_dir
    reports.mkdir(parents=True, exist_ok=True)
    journal = {"days": 90, "rows": [{"model": "abc", "shadow": False, "horizon": 0, "slot": 1, "reports": 3, "rps": 0.031}], "shadowVsMain": [], "pending": 9, "kept": 3}
    (reports / "predictions-20261130T064000Z.json").write_text(json.dumps({"modelVersion": "abc", "journal": journal, "shadow": {"model": "def"}, "finishedAt": "2026-11-30T06:47:00Z"}))
    # A later run stopped before estimating: the journal of the one before is shown.
    (reports / "predictions-20261130T124000Z.json").write_text(json.dumps({"aborted": "ALREADY_RUNNING"}))
    overview = tunnel.get("/admin/api/overview", headers={"X-Admin-Token": TOKEN}).json()
    assert overview["journal"]["rows"] == journal["rows"] and overview["journal"]["model"] == "abc"
    assert overview["journal"]["shadow"] == {"model": "def"} and overview["journal"]["at"] == "2026-11-30T06:47:00Z"
