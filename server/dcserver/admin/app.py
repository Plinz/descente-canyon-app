"""Admin tool of the operator (`dcserver admin`): proposed canyons, canyons added in the app, community
tracks, idea box, and the state of the server.

A web page and its JSON API, all under /admin. Caddy forwards https://<domain>/admin to it, and it
still listens on the VPS's loopback (published by Docker on 127.0.0.1 only) for an SSH tunnel:

    https://<domain>/admin/        or   ssh -N -L 8090:127.0.0.1:8090 dc@<domain>, then http://localhost:8090/admin/

The operator signs in with DC_ADMIN_TOKEN (see admin.auth: session cookie, attempts limited). A
script can instead send the token in the X-Admin-Token header. Every call from the page carries the
X-DC-Admin header, which no other site can add to a request (the cookie is SameSite=Strict too), and
the Host header is checked so that a page served under another DNS name cannot reach the tool. The
tool never signs nor publishes anything: the app-canyons job puts the approved sheets into the
catalog within ten minutes.

    POST /admin/api/login                               {"token"}: opens a session (cookie)
    POST /admin/api/logout
    GET  /admin/api/sessions                            the open sessions
    POST /admin/api/sessions/close-others
    GET  /admin/api/status                              badges of the menu, lists the page needs
    GET  /admin/api/overview                            counts, jobs, manifest, storage, latest contributions
    GET  /admin/api/sources                             health of the data sources and what is wrong
    GET  /admin/api/sources/{id}                        the gauges of one source
    GET  /admin/api/proposals?status=PENDING|DECIDED
    GET  /admin/api/proposals/{id}                      sheet, changes, nearby canyons, author
    POST /admin/api/proposals/{id}/approve              {"content"?: corrected sheet, "note"?}
    POST /admin/api/proposals/{id}/reject               {"reason", "note"?}
    POST /admin/api/proposals/{id}/block | /unblock     the author of the proposal
    GET  /admin/api/canyons                             the canyons added in the app
    POST /admin/api/canyons                             {"content", "note"?}: added by the operator
    GET  /admin/api/canyons/{id}                        current sheet, revisions, nearby canyons
    PUT  /admin/api/canyons/{id}                        {"content", "note"?}: a new revision
    GET  /admin/api/canyons/{id}/revisions/{revision}
    POST /admin/api/canyons/{id}/restore                {"revision", "note"?}
    POST /admin/api/canyons/{id}/hidden                 {"hidden": true | false}
    GET  /admin/api/nearby?lat=&lon=&radius=            canyons of the catalog around a point
    GET  /admin/api/tracks?days=&standing=&role=&canyon=  community tracks, newest first
    GET  /admin/api/tracks/{id}                         geometry, votes, the author's other tracks
    GET  /admin/api/tracks/{id}/gpx
    DELETE /admin/api/tracks/{id}                       takedown (legal notice, obvious abuse)
    GET  /admin/api/feedback?status=OPEN|CLOSED|ALL     messages of the idea box
    GET  /admin/api/feedback/{id}                       text, technical details, contact, author
    POST /admin/api/feedback/{id}                       {"status"?, "reply"?}: the author sees both in the app
    DELETE /admin/api/feedback/{id}
    POST /admin/api/feedback/{id}/block | /unblock      the installation that sent it (its proposals too)
    GET  /admin/api/authors?blocked=1&unlimited=1&q=    installations that contributed, blocked first
    GET  /admin/api/authors/{author}                    everything one installation did, its quotas
    POST /admin/api/authors/{author}/block | /unblock   refuses its later contributions of every kind
    POST /admin/api/authors/{author}/unlimited | /limited  lifts (or restores) the daily limits on the tracks it sends
    GET  /admin/api/shares                              links shared from the app
    GET  /admin/api/shares/{code}                       one link with what it carries
    DELETE /admin/api/shares/{code}                     takedown
    GET  /admin/api/quotas                              what each quota allows and who uses it most
    GET  /admin/api/search?q=                           canyons, proposals, tracks, messages, links, authors
    GET  /admin/api/usage?days=                         use of the app per day, from Caddy's access log
    GET  /admin/api/host                                state of the jobs, containers, disk, memory
    POST /admin/api/host/jobs/{job}/run                 asks the host to start a job now
    GET  /admin/api/jobs/{catalog|predictions}          the last runs of a scheduled job
"""
from __future__ import annotations

import asyncio
import json
import threading
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from importlib import resources
from typing import Any

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse, PlainTextResponse, RedirectResponse, Response
from starlette.concurrency import run_in_threadpool

from .. import db
from ..canyons import content as sheets
from ..canyons import publication
from ..canyons.service import REJECTION_REASONS, CanyonService, ProposalError
from ..config import Settings
from ..errors import ServiceError, service_error_handler
from ..feedback.service import FeedbackService
from ..predictions import review
from ..tracks.canyons import CanyonReference
from ..tracks.gpx import write_gpx
from ..tracks.service import ROLES, TrackError, TrackService
from ..tracks.standing import DISCREDITED, DISPUTED, ENDORSED, NEW
from ..web.links import canyon_path, slug
from . import host, moderation, overview, usage
from . import search as global_search
from . import sources as data_sources
from .auth import SESSION_S, AdminAuth, client_label

PREFIX = "/admin"
API = PREFIX + "/api"
TOKEN_HEADER = "X-Admin-Token"
PAGE_HEADER = "X-DC-Admin"
"""Sent by the page with every call: a custom header no other site can add without CORS, which the tool never allows."""
COOKIE = "dc_admin"
SECURE_COOKIE = "__Secure-dc_admin"
MAX_BODY_BYTES = 512 * 1024
FAILURE_DELAY_S = 1.0
"""Pause before answering a wrong token."""
NEARBY_RADIUS_M = 5_000
TRACK_PREVIEW_POINTS = 60
MAX_TRACK_DAYS = 3650  # a larger `days` overflows timedelta arithmetic
STATIC_FILES = {"admin.js": "text/javascript; charset=utf-8", "admin.css": "text/css; charset=utf-8"}
STANDINGS = (NEW, ENDORSED, DISPUTED, DISCREDITED)
PAGE_HEADERS = {
    "Cache-Control": "no-store",
    "X-Frame-Options": "DENY",
    "Referrer-Policy": "no-referrer",
    "X-Content-Type-Options": "nosniff",
    "X-Robots-Tag": "noindex, nofollow",
    "Cross-Origin-Opener-Policy": "same-origin",
    "Content-Security-Policy": (
        "default-src 'none'; script-src 'self' https://unpkg.com; style-src 'self' 'unsafe-inline' https://unpkg.com; "
        "img-src 'self' data: blob: https://tile.openstreetmap.org https://*.tile.opentopomap.org https://data.geopf.fr https://unpkg.com; "
        "connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"
    ),
}


def host_name(raw: str | None) -> str:
    """The host of a Host header, without its port ("[::1]:8090" -> "::1")."""
    value = (raw or "").strip().lower()
    if value.startswith("["):
        return value[1 : value.find("]")] if "]" in value else value
    return value.rsplit(":", 1)[0] if value.count(":") == 1 else value


def forwarded_ip(request: Request) -> str | None:
    """The client's address as Caddy gives it; None for a request that did not come through Caddy
    (the SSH tunnel: the tool's port is published on the VPS's loopback only)."""
    forwarded = request.headers.get("x-forwarded-for")
    return forwarded.split(",")[0].strip() if forwarded else None


def is_https(request: Request) -> bool:
    return request.headers.get("x-forwarded-proto", request.url.scheme) == "https"


def nearby(reference: CanyonReference, points: list[dict] | list[tuple[float, float]], radius_m: float = NEARBY_RADIUS_M, exclude: int | None = None) -> list[dict]:
    """The canyons of the catalog with a point within [radius_m] of one of [points], nearest first."""
    targets = [(p["latitude"], p["longitude"]) if isinstance(p, dict) else (p[0], p[1]) for p in points]
    if not targets:
        return []
    found = []
    for canyon_id, entry in reference.entries().items():
        if canyon_id == exclude:
            continue
        best = None
        for lat, lon in entry.get("points", []):
            for t_lat, t_lon in targets:
                if abs(lat - t_lat) > 0.1 or abs(lon - t_lon) > 0.15:
                    continue
                distance = sheets.distance_m(lat, lon, t_lat, t_lon)
                if best is None or distance < best:
                    best = distance
        if best is not None and best <= radius_m:
            found.append(
                {
                    "id": canyon_id,
                    "name": entry.get("name", ""),
                    "distanceM": round(best),
                    "forbidden": bool(entry.get("forbidden")),
                    "app": bool(entry.get("app")),
                    "points": entry.get("points", []),
                }
            )
    found.sort(key=lambda item: item["distanceM"])
    return found[:40]


def create_admin_app(
    settings: Settings,
    service: CanyonService | None = None,
    reference: CanyonReference | None = None,
    feedback_service: FeedbackService | None = None,
    track_service: TrackService | None = None,
    auth: AdminAuth | None = None,
) -> FastAPI:
    holder: dict[str, Any] = {}

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        holder["reference"] = reference or CanyonReference(settings.canyon_reference_path)
        holder["service"] = service or CanyonService(
            settings.database_path,
            settings.pepper,
            id_floor=lambda: publication.repo_id_floor(settings.repo_dir),
            locate=holder["reference"].place_near,
        )
        holder["feedback"] = feedback_service or FeedbackService(settings.database_path, settings.pepper)
        holder["tracks"] = track_service or TrackService(settings.database_path, settings.pepper, holder["reference"])
        holder["auth"] = auth or AdminAuth(settings.database_path, settings.pepper, settings.admin_token)
        holder["db"] = db.connect(settings.database_path)
        holder["db_lock"] = threading.Lock()
        holder["usage"] = {}
        collector = asyncio.create_task(collect_usage())
        try:
            yield
        finally:
            collector.cancel()
            for name, given in (("service", service), ("feedback", feedback_service), ("tracks", track_service), ("auth", auth)):
                if given is None:
                    holder[name].close()
            holder["db"].close()

    app = FastAPI(title="Descente-Canyon admin tool", docs_url=None, redoc_url=None, openapi_url=None, lifespan=lifespan)
    allowed_hosts = set(settings.admin_hosts)

    async def collect_usage() -> None:
        """Counts Caddy's log into the daily tables now and then, so that no day is lost with the log."""
        while True:
            try:
                await run_in_threadpool(count_usage)
            except Exception:  # noqa: BLE001 - a bad line or a busy database must not stop the loop
                pass
            await asyncio.sleep(usage.INGEST_EVERY_S)

    def count_usage(force: bool = False) -> None:
        with holder["db_lock"]:
            usage.ingest(settings, holder["db"], holder["usage"], force=force)

    def canyons() -> CanyonService:
        return holder["service"]

    def catalog() -> CanyonReference:
        return holder["reference"]

    def feedback() -> FeedbackService:
        return holder["feedback"]

    def tracks() -> TrackService:
        return holder["tracks"]

    def sessions() -> AdminAuth:
        return holder["auth"]

    def count(sql: str, *params: object) -> int:
        with holder["db_lock"]:
            return holder["db"].execute(sql, params).fetchone()[0]

    def session_cookie(request: Request) -> str | None:
        return request.cookies.get(SECURE_COOKIE) or request.cookies.get(COOKIE)

    async def refusal(request: Request) -> JSONResponse | None:
        """Why the request may not reach the API (None when it may)."""
        given = request.headers.get(TOKEN_HEADER)
        if given is not None:
            client = sessions().client(forwarded_ip(request))
            if await run_in_threadpool(sessions().locked, client):
                return JSONResponse({"error": "LOCKED"}, status_code=429)
            if await run_in_threadpool(sessions().check, given, client):
                return None
            await asyncio.sleep(FAILURE_DELAY_S)
            return JSONResponse({"error": "BAD_TOKEN"}, status_code=401)
        if request.headers.get(PAGE_HEADER) != "1":
            return JSONResponse({"error": "MISSING_HEADER"}, status_code=403)
        if await run_in_threadpool(sessions().session, session_cookie(request)):
            return None
        return JSONResponse({"error": "NOT_SIGNED_IN"}, status_code=401)

    @app.middleware("http")
    async def guard(request: Request, call_next):
        if host_name(request.headers.get("host")) not in allowed_hosts:
            return PlainTextResponse("Unknown host", status_code=421)
        path = request.url.path
        if path == API or path.startswith(API + "/"):
            if not settings.admin_token:
                response = JSONResponse({"error": "ADMIN_TOKEN_NOT_SET"}, status_code=503)
            elif path != API + "/login":
                response = await refusal(request) or await call_next(request)
            else:
                response = await call_next(request)
        else:
            response = await call_next(request)
        for name, value in PAGE_HEADERS.items():
            response.headers.setdefault(name, value)
        return response

    app.add_exception_handler(ServiceError, service_error_handler())

    @app.exception_handler(moderation.ModerationError)
    async def moderation_error(_: Request, exc: moderation.ModerationError) -> JSONResponse:
        return JSONResponse({"error": exc.code}, status_code=exc.status)

    @app.exception_handler(host.HostError)
    async def host_error(_: Request, exc: host.HostError) -> JSONResponse:
        return JSONResponse({"error": exc.code}, status_code=exc.status)

    @app.exception_handler(TrackError)
    async def track_error(_: Request, exc: TrackError) -> JSONResponse:
        return JSONResponse({"error": exc.code}, status_code=exc.status)

    async def body_of(request: Request) -> dict:
        data = await request.body()
        if len(data) > MAX_BODY_BYTES:
            raise ProposalError("TOO_LARGE", 413)
        try:
            body = json.loads(data or b"{}")
        except (ValueError, RecursionError) as exc:
            raise ProposalError("BAD_REQUEST", 400) from exc
        if not isinstance(body, dict):
            raise ProposalError("BAD_REQUEST", 400)
        return body

    def ok(payload: Any, status: int = 200) -> Response:
        return Response(json.dumps(payload, ensure_ascii=False), status_code=status, media_type="application/json")

    # Page

    @app.get("/")
    @app.get(PREFIX)
    async def to_page() -> Response:
        return RedirectResponse(PREFIX + "/", status_code=308)

    @app.get(PREFIX + "/")
    async def page() -> Response:
        html = resources.files("dcserver.admin").joinpath("static/index.html").read_text(encoding="utf-8")
        return Response(html, media_type="text/html; charset=utf-8")

    @app.get(PREFIX + "/static/{name}")
    async def static(name: str) -> Response:
        if name not in STATIC_FILES:
            return PlainTextResponse("Not found", status_code=404)
        body = resources.files("dcserver.admin").joinpath("static", name).read_bytes()
        return Response(body, media_type=STATIC_FILES[name])

    # Sign-in

    @app.post(API + "/login")
    async def login(request: Request) -> Response:
        if request.headers.get(PAGE_HEADER) != "1":
            return JSONResponse({"error": "MISSING_HEADER"}, status_code=403)
        ip = forwarded_ip(request)
        client = sessions().client(ip)
        if await run_in_threadpool(sessions().locked, client):
            return JSONResponse({"error": "LOCKED"}, status_code=429)
        body = await body_of(request)
        if not await run_in_threadpool(sessions().check, body.get("token"), client):
            await asyncio.sleep(FAILURE_DELAY_S)
            return JSONResponse({"error": "BAD_TOKEN"}, status_code=401)
        raw = await run_in_threadpool(sessions().open_session, client_label(request.headers.get("user-agent"), ip is None))
        response = ok({"signedIn": True})
        secure = is_https(request)
        response.set_cookie(
            SECURE_COOKIE if secure else COOKIE, raw, max_age=int(SESSION_S), path=PREFIX, secure=secure, httponly=True, samesite="strict"
        )
        return response

    @app.post(API + "/logout")
    async def logout(request: Request) -> Response:
        await run_in_threadpool(sessions().close_session, session_cookie(request))
        response = ok({"signedIn": False})
        for name in (COOKIE, SECURE_COOKIE):
            response.delete_cookie(name, path=PREFIX, secure=name == SECURE_COOKIE, httponly=True, samesite="strict")
        return response

    @app.get(API + "/sessions")
    async def list_sessions(request: Request) -> Response:
        return ok(await run_in_threadpool(sessions().sessions, session_cookie(request)))

    @app.post(API + "/sessions/close-others")
    async def close_others(request: Request) -> Response:
        return ok({"closed": await run_in_threadpool(sessions().close_others, session_cookie(request))})

    # Dashboard

    def publication_state() -> dict:
        export = canyons().export()
        try:
            repo_document = publication.load_repo_document(settings.repo_dir)
        except (OSError, ValueError):
            repo_document = None
        merged = publication.merged_document(export, repo_document)
        state_path = settings.data_dir / "catalog" / "state.json"
        try:
            state = json.loads(state_path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            state = {}
        return {
            "publishedCanyons": len(export["canyons"]),
            "hiddenCanyons": len(export["hidden"]),
            "repoCanyons": len((repo_document or {}).get("canyons", [])),
            # Nothing added yet and no catalog built since this tool exists: nothing waits either.
            "publicationUpToDate": state.get("appCanyonsDigest") == publication.digest(merged)
            or (not merged["canyons"] and "appCanyonsDigest" not in state),
        }

    @app.get(API + "/status")
    async def status() -> Response:
        def compute() -> dict:
            week = overview.iso(datetime.now(timezone.utc) - timedelta(days=7))
            return {
                "pendingProposals": canyons().pending_count(),
                "newFeedback": feedback().new_count(),
                "recentTracks": count("SELECT COUNT(*) FROM tracks WHERE created_at >= ?", week),
                "sourceAlerts": data_sources.alert_count(settings),
                "hostAlerts": host.alert_count(settings),
                **publication_state(),
                "lastCatalogJob": overview.latest_report(settings, "catalog"),
                "rejectionReasons": list(REJECTION_REASONS[:-1]),
                "pointTypes": list(sheets.POINT_TYPES),
                "trackRoles": list(ROLES),
                "publicUrl": settings.public_url,
            }

        return ok(await run_in_threadpool(compute))

    @app.get(API + "/sources")
    async def source_list() -> Response:
        return ok(await run_in_threadpool(data_sources.summary, settings))

    @app.get(API + "/sources/{source_id}")
    async def source_detail(source_id: str) -> Response:
        found = await run_in_threadpool(data_sources.detail, settings, source_id)
        return ok(found) if found else ok({"error": "NOT_FOUND"}, 404)

    @app.get(API + "/estimates")
    async def estimate_review() -> Response:
        return ok(await run_in_threadpool(review.load, settings.data_dir / "predictions") or {"computedAt": None})

    @app.get(API + "/overview")
    async def dashboard() -> Response:
        def compute() -> dict:
            now = datetime.now(timezone.utc)
            with holder["db_lock"]:
                counts = overview.table_counts(holder["db"], now)
                activity = overview.activity(holder["db"], catalog(), now)
            return {
                "generatedAt": overview.iso(now),
                "counts": counts,
                "tracks": tracks().counts(overview.since_dates(now)),
                "publication": publication_state(),
                "jobs": {
                    "catalog": overview.latest_report(settings, "catalog"),
                    "predictions": overview.latest_report(settings, "predictions", overview.PREDICTION_KEYS),
                },
                "journal": overview.latest_journal(settings),
                "manifest": overview.manifest_summary(settings),
                "storage": overview.storage(settings),
                "activity": activity,
                "publicUrl": settings.public_url,
            }

        return ok(await run_in_threadpool(compute))

    # Proposals and canyons added in the app

    @app.get(API + "/proposals")
    async def proposals(status: str = "PENDING") -> Response:
        selected = None if status == "DECIDED" else status
        return ok(await run_in_threadpool(canyons().proposals, selected))

    @app.get(API + "/proposals/{proposal_id}")
    async def proposal(proposal_id: str) -> Response:
        def compute() -> dict:
            result = canyons().proposal(proposal_id)
            result["nearby"] = nearby(catalog(), result["content"].get("points", []), exclude=result.get("canyonId"))
            return result

        return ok(await run_in_threadpool(compute))

    @app.post(API + "/proposals/{proposal_id}/approve")
    async def approve(proposal_id: str, request: Request) -> Response:
        body = await body_of(request)
        return ok(await run_in_threadpool(canyons().approve, proposal_id, body.get("content"), body.get("note")))

    @app.post(API + "/proposals/{proposal_id}/reject")
    async def reject(proposal_id: str, request: Request) -> Response:
        body = await body_of(request)
        return ok(await run_in_threadpool(canyons().reject, proposal_id, body.get("reason"), body.get("note")))

    @app.post(API + "/proposals/{proposal_id}/block")
    async def block(proposal_id: str) -> Response:
        return ok({"rejected": await run_in_threadpool(canyons().block_author, proposal_id)})

    @app.post(API + "/proposals/{proposal_id}/unblock")
    async def unblock(proposal_id: str) -> Response:
        return ok({"unblocked": await run_in_threadpool(canyons().unblock_author, proposal_id)})

    @app.get(API + "/canyons")
    async def list_canyons() -> Response:
        return ok(await run_in_threadpool(canyons().canyons))

    @app.post(API + "/canyons")
    async def create(request: Request) -> Response:
        body = await body_of(request)
        return ok(await run_in_threadpool(canyons().create, body.get("content"), body.get("note")), status=201)

    @app.get(API + "/canyons/{canyon_id}")
    async def canyon(canyon_id: int) -> Response:
        def compute() -> dict:
            result = canyons().canyon(canyon_id)
            result["nearby"] = nearby(catalog(), result["content"].get("points", []), exclude=canyon_id)
            result["trackCount"] = count("SELECT COUNT(*) FROM tracks WHERE canyon_id = ?", canyon_id)
            return result

        return ok(await run_in_threadpool(compute))

    @app.put(API + "/canyons/{canyon_id}")
    async def edit(canyon_id: int, request: Request) -> Response:
        body = await body_of(request)
        return ok(await run_in_threadpool(canyons().edit, canyon_id, body.get("content"), body.get("note")))

    @app.get(API + "/canyons/{canyon_id}/revisions/{revision}")
    async def revision(canyon_id: int, revision: int) -> Response:
        return ok(await run_in_threadpool(canyons().revision, canyon_id, revision))

    @app.post(API + "/canyons/{canyon_id}/restore")
    async def restore(canyon_id: int, request: Request) -> Response:
        body = await body_of(request)
        number = body.get("revision")
        if isinstance(number, bool) or not isinstance(number, int):
            raise ProposalError("BAD_REQUEST", 400)
        return ok(await run_in_threadpool(canyons().restore, canyon_id, number, body.get("note")))

    @app.post(API + "/canyons/{canyon_id}/hidden")
    async def hidden(canyon_id: int, request: Request) -> Response:
        body = await body_of(request)
        if not isinstance(body.get("hidden"), bool):
            raise ProposalError("BAD_REQUEST", 400)
        return ok(await run_in_threadpool(canyons().set_hidden, canyon_id, body["hidden"]))

    @app.get(API + "/nearby")
    async def around(lat: float, lon: float, radius: float = NEARBY_RADIUS_M) -> Response:
        radius = max(100.0, min(radius, 20_000.0))
        return ok(await run_in_threadpool(nearby, catalog(), [(lat, lon)], radius))

    # Community tracks

    def canyon_of(canyon_id: int) -> dict:
        entry = catalog().entry(canyon_id) or {}
        return {
            "id": canyon_id,
            "name": entry.get("name") or f"#{canyon_id}",
            "forbidden": bool(entry.get("forbidden")),
            "app": bool(entry.get("app")),
            "known": bool(entry),
        }

    @app.get(API + "/tracks")
    async def list_tracks(days: int | None = None, standing: str | None = None, role: str | None = None, canyon: int | None = None) -> Response:
        if standing is not None and standing not in STANDINGS:
            raise TrackError("BAD_STANDING", 400)
        if role is not None and role not in ROLES:
            raise TrackError("BAD_ROLE", 400)

        def compute() -> dict:
            since = overview.iso(datetime.now(timezone.utc) - timedelta(days=min(days, MAX_TRACK_DAYS))) if days and days > 0 else None
            found = tracks().recent(since=since, canyon_id=canyon, role=role, standing_of=standing, limit=500, preview_points=TRACK_PREVIEW_POINTS)
            names: dict[int, dict] = {}
            for track in found:
                info = names.setdefault(track["canyonId"], canyon_of(track["canyonId"]))
                track["canyonName"] = info["name"]
                track["canyonForbidden"] = info["forbidden"]
            return {"tracks": found}

        return ok(await run_in_threadpool(compute))

    @app.get(API + "/tracks/{track_id}")
    async def track_detail(track_id: str) -> Response:
        def compute() -> dict:
            track = tracks().admin_detail(track_id)
            info = canyon_of(track["canyonId"])
            entry = catalog().entry(track["canyonId"]) or {}
            track["canyon"] = {**info, "points": entry.get("points", []), "url": entry.get("url") or "", "cotation": entry.get("cotation") or ""}
            track["publicLink"] = f"{settings.public_url}{canyon_path(track['canyonId'], entry.get('name') or '')}/carte?trace={track_id}"
            for other in track["authorTracks"]:
                other["canyonName"] = canyon_of(other["canyonId"])["name"]
            return track

        return ok(await run_in_threadpool(compute))

    @app.get(API + "/tracks/{track_id}/gpx")
    async def track_gpx(track_id: str) -> Response:
        track = await run_in_threadpool(tracks().get, track_id)
        name = " - ".join(part for part in ((catalog().entry(track["canyonId"]) or {}).get("name") or "", track["role"].lower()) if part)
        filename = (slug(name) or "trace") + f"-{track_id}.gpx"
        return Response(
            write_gpx(track["geometry"], name),
            media_type="application/gpx+xml",
            headers={"Content-Disposition": f'attachment; filename="{filename}"'},
        )

    @app.delete(API + "/tracks/{track_id}")
    async def track_takedown(track_id: str) -> Response:
        if not await run_in_threadpool(tracks().takedown, track_id):
            raise TrackError("NOT_FOUND", 404)
        return Response(status_code=204)

    # Idea box

    @app.get(API + "/feedback")
    async def feedback_list(status: str = "OPEN") -> Response:
        return ok(await run_in_threadpool(feedback().messages, status))

    @app.get(API + "/feedback/{feedback_id}")
    async def feedback_detail(feedback_id: str) -> Response:
        return ok(await run_in_threadpool(feedback().get, feedback_id))

    @app.post(API + "/feedback/{feedback_id}")
    async def feedback_update(feedback_id: str, request: Request) -> Response:
        body = await body_of(request)
        return ok(await run_in_threadpool(feedback().update, feedback_id, body.get("status"), body.get("reply")))

    @app.delete(API + "/feedback/{feedback_id}")
    async def feedback_delete(feedback_id: str) -> Response:
        await run_in_threadpool(feedback().delete, feedback_id)
        return Response(status_code=204)

    @app.post(API + "/feedback/{feedback_id}/block")
    async def feedback_block(feedback_id: str) -> Response:
        return ok({"declined": await run_in_threadpool(feedback().block_author, feedback_id)})

    @app.post(API + "/feedback/{feedback_id}/unblock")
    async def feedback_unblock(feedback_id: str) -> Response:
        return ok({"unblocked": await run_in_threadpool(feedback().unblock_author, feedback_id)})

    # Authors, shared links, quotas

    def known_name(canyon_id: int) -> str:
        return canyon_of(canyon_id)["name"]

    def locked(function, *args):
        def run():
            with holder["db_lock"]:
                return function(holder["db"], *args)

        return run

    @app.get(API + "/authors")
    async def author_list(blocked: bool = False, q: str = "", unlimited: bool = False) -> Response:
        return ok(await run_in_threadpool(locked(moderation.authors, blocked, q, unlimited)))

    @app.get(API + "/authors/{author}")
    async def author_one(author: str) -> Response:
        return ok(await run_in_threadpool(locked(moderation.author_detail, author, known_name)))

    @app.post(API + "/authors/{author}/block")
    async def author_block(author: str) -> Response:
        return ok(await run_in_threadpool(locked(moderation.block, author)))

    @app.post(API + "/authors/{author}/unblock")
    async def author_unblock(author: str) -> Response:
        return ok({"unblocked": await run_in_threadpool(locked(moderation.unblock, author))})

    @app.post(API + "/authors/{author}/unlimited")
    async def author_unlimited(author: str) -> Response:
        return ok({"unlimited": await run_in_threadpool(locked(moderation.set_unlimited, author, True))})

    @app.post(API + "/authors/{author}/limited")
    async def author_limited(author: str) -> Response:
        return ok({"limited": await run_in_threadpool(locked(moderation.set_unlimited, author, False))})

    @app.get(API + "/shares")
    async def share_list() -> Response:
        return ok(await run_in_threadpool(locked(moderation.shares, known_name)))

    @app.get(API + "/shares/{code}")
    async def share_one(code: str) -> Response:
        def compute() -> dict:
            found = locked(moderation.share_detail, code, known_name)()
            found["url"] = f"{settings.public_url}/s/{code}"
            return found

        return ok(await run_in_threadpool(compute))

    @app.delete(API + "/shares/{code}")
    async def share_takedown(code: str) -> Response:
        if not await run_in_threadpool(locked(moderation.delete_share, code)):
            raise moderation.ModerationError("NOT_FOUND", 404)
        return Response(status_code=204)

    @app.get(API + "/quotas")
    async def quota_list() -> Response:
        return ok({"quotas": await run_in_threadpool(locked(moderation.quotas))})

    # Search

    @app.get(API + "/search")
    async def find(q: str = "") -> Response:
        def compute() -> dict:
            return locked(global_search.search, q[:100], catalog().entries(), canyons().canyons(), known_name)()

        return ok(await run_in_threadpool(compute))

    # Use of the app, state of the host, jobs

    @app.get(API + "/usage")
    async def use(days: int = 30) -> Response:
        days = max(1, min(days, 365))

        def compute() -> dict:
            count_usage()
            with holder["db_lock"]:
                result = usage.report(holder["db"], days)
            result["log"] = any(settings.logs_dir.glob("access*.log*")) if settings.logs_dir.is_dir() else False
            return result

        return ok(await run_in_threadpool(compute))

    @app.get(API + "/host")
    async def host_state() -> Response:
        return ok(await run_in_threadpool(host.status, settings))

    @app.post(API + "/host/jobs/{job}/run")
    async def host_run(job: str) -> Response:
        return ok(await run_in_threadpool(host.request_job, settings, job), status=202)

    @app.get(API + "/jobs/{job}")
    async def job_runs(job: str, limit: int = overview.HISTORY_LIMIT) -> Response:
        if job not in overview.HISTORY_JOBS:
            raise moderation.ModerationError("NOT_FOUND", 404)
        return ok({"job": job, "runs": await run_in_threadpool(overview.job_history, settings, job, max(1, min(limit, 100)))})

    return app
