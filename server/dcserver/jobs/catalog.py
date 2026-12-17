"""Nightly catalog job.

The site's base takes no new canyon since 2019 and few sheets change (122 in four months in 2026),
so the job re-reads one slice of the sheets each night (every sheet once per DC_ROTATION_DAYS),
with the scraper of the app repository, then rebuilds catalog.db with the same generator as the APK
build. It publishes only a catalog whose content changed and that passes every check; otherwise the
previous one stays published and the report says why.
"""
from __future__ import annotations

import gzip
import hashlib
import importlib.util
import json
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import time
from collections.abc import Callable, Iterable
from dataclasses import dataclass
from datetime import date, datetime, timezone
from pathlib import Path
from types import ModuleType
from typing import Any
from urllib.error import HTTPError

from .. import manifest
from ..canyons import publication as app_canyons
from ..canyons.service import CanyonService
from ..config import Settings
from ..publish import atomic_write_bytes, prune_files, publication_lock, publish_file
from ..tracks.canyons import build_reference_from_catalog, write_reference
from ..util import exclusive_file_lock

SCRAPER = Path("scripts/app/scrape_descente_canyon_samples.py")
GENERATOR = Path("scripts/app/generate_prepackaged_room_db.py")
SCHEMAS = Path("core/data/schemas/fr.descentecanyon.app.data.local.catalog.CatalogDatabase")
ROOM_IMPORT = Path("offline-data/full/room-import")
REPO_CANYONS = Path("offline-data/full/canyons")
# From this version of a canyon file, "forbidden" is what the site says; before, a guess from the texts.
SITE_FORBIDDEN_SCHEMA = 3
CHAINS = Path("data-overlay/canyon-chains.json")
RECOVERED_POINTS = Path("data-overlay/recovered-geo-points.json")
BUNDLES = Path("scripts/app/catalog_bundles.py")
BUNDLE_PATH = "catalog/bundles/{hash}.json.gz"
SHARED_PATH = "catalog/shared/{table}-{hash}.json.gz"
BUNDLE_RETENTION_S = 7 * 24 * 3600

MAX_FORMAT_FAILURE_SHARE = 0.05
MAX_NETWORK_FAILURE_SHARE = 0.30
MIN_KEPT_SHARE = {"canyons": 0.98, "geo_points": 0.97, "regulation_texts": 0.95}
IGNORED_TABLES = {"room_master_table", "sqlite_sequence", "android_metadata", "sqlite_stat1"}


class JobAborted(RuntimeError):
    """The job stopped without publishing (the reason is a short code for the report)."""

    def __init__(self, reason: str, detail: str) -> None:
        super().__init__(f"{reason}: {detail}")
        self.reason = reason
        self.detail = detail


@dataclass(frozen=True)
class ScrapeResult:
    scraped: list[int]
    changed: list[int]
    format_failures: list[int]
    network_failures: list[tuple[int, str]]


def load_module(path: Path, name: str) -> ModuleType:
    spec = importlib.util.spec_from_file_location(name, path)
    if spec is None or spec.loader is None:
        raise JobAborted("REPO_INCOMPLETE", f"{path} not found")
    module = importlib.util.module_from_spec(spec)
    # Registered first: dataclasses with postponed annotations look their module up there.
    sys.modules[name] = module
    spec.loader.exec_module(module)
    return module


def write_if_absent(path: Path, data: bytes, fsync: bool = True) -> bool:
    if path.exists() and path.stat().st_size > 0:
        return False
    atomic_write_bytes(path, data, fsync=fsync)
    return True


def write_bundles(v1_dir: Path, bundles: list, gzip_bytes: Callable[[bytes], bytes]) -> int:
    """Writes the bundles not published yet (their name is their content hash), then syncs once."""
    written = sum(write_if_absent(v1_dir / BUNDLE_PATH.format(hash=b.hash), gzip_bytes(b.data), fsync=False) for b in bundles)
    if written:
        os.sync()
    return written


def prune_bundles(v1_dir: Path, hashes: set[str], forum_hash: str, now: float | None = None) -> int:
    """Removes the bundles no index refers to any more, a week after: a phone reading the previous
    index can still fetch them."""
    now = time.time() if now is None else now
    removed = 0
    for folder, keep in ((v1_dir / "catalog" / "bundles", lambda name: name.split(".")[0] in hashes),
                         (v1_dir / "catalog" / "shared", lambda name: forum_hash in name)):
        if not folder.exists():
            continue
        for path in folder.iterdir():
            if not keep(path.name) and now - path.stat().st_mtime > BUNDLE_RETENTION_S:
                path.unlink()
                removed += 1
    return removed


def load_scraper(repo: Path, user_agent: str, delay_s: float) -> ModuleType:
    spec = importlib.util.spec_from_file_location("dc_site_scraper", repo / SCRAPER)
    if spec is None or spec.loader is None:
        raise JobAborted("REPO_INCOMPLETE", f"{SCRAPER} not found")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    module.USER_AGENT = user_agent
    module.REQUEST_DELAY_SECONDS = delay_s
    return module


def rotation_slice(ids: Iterable[int], today: date, period_days: int) -> list[int]:
    ordered = sorted(set(ids))
    return ordered[today.toordinal() % period_days :: period_days]


def _scraped_at(document: dict[str, Any]) -> str:
    return str(document.get("scrapedAt") or "")


def strip_volatile(document: dict[str, Any]) -> dict[str, Any]:
    return {key: value for key, value in document.items() if key != "scrapedAt"}


def _read_json(path: Path) -> dict[str, Any]:
    return json.loads(path.read_text(encoding="utf-8"))


def current_canyon_files(repo: Path, scraped_dir: Path) -> dict[int, Path]:
    """For every canyon, the newest of the repository file and the file scraped by the server."""
    chosen: dict[int, Path] = {}
    for path in (repo / REPO_CANYONS).glob("*.json"):
        if path.stem.isdigit():
            chosen[int(path.stem)] = path
    if scraped_dir.exists():
        for path in scraped_dir.glob("*.json"):
            if not path.stem.isdigit():
                continue
            canyon_id = int(path.stem)
            existing = chosen.get(canyon_id)
            if existing is None or _scraped_at(_read_json(path)) >= _scraped_at(_read_json(existing)):
                chosen[canyon_id] = path
    return chosen


def scrape_slice(scraper: ModuleType, ids: list[int], files: dict[int, Path], scraped_dir: Path) -> ScrapeResult:
    scraped: list[int] = []
    changed: list[int] = []
    format_failures: list[int] = []
    network_failures: list[tuple[int, str]] = []
    scraped_dir.mkdir(parents=True, exist_ok=True)
    for canyon_id in ids:
        scraper.FETCH_CACHE.clear()  # bounds memory; the regulation cache is shared on purpose
        try:
            document = scraper.scrape_canyon(canyon_id)
        except HTTPError as exc:
            network_failures.append((canyon_id, f"HTTP {exc.code}"))
            continue
        except Exception as exc:  # noqa: BLE001 - any failure leaves the previous copy in place
            network_failures.append((canyon_id, type(exc).__name__))
            continue
        name = (((document.get("canyon") or {}).get("identity") or {}).get("nom") or "").strip()
        if not name:
            # A page without a canyon name means the layout changed: never keep it.
            format_failures.append(canyon_id)
            continue
        previous = files.get(canyon_id)
        if previous is None or strip_volatile(_read_json(previous)) != strip_volatile(document):
            changed.append(canyon_id)
        target = scraped_dir / f"{canyon_id}.json"
        atomic_write_bytes(target, json.dumps(document, ensure_ascii=False, indent=2).encode("utf-8"))
        files[canyon_id] = target
        scraped.append(canyon_id)
    return ScrapeResult(scraped, changed, format_failures, network_failures)


def check_scrape(result: ScrapeResult, requested: int) -> None:
    if requested == 0:
        return
    if len(result.format_failures) > max(3, MAX_FORMAT_FAILURE_SHARE * requested):
        raise JobAborted("SITE_FORMAT_CHANGED", f"{len(result.format_failures)} pages without a canyon name")
    if len(result.network_failures) > MAX_NETWORK_FAILURE_SHARE * requested:
        raise JobAborted("SITE_UNREACHABLE", f"{len(result.network_failures)}/{requested} canyons not read")


def _iso_to_ms(value: str) -> int | None:
    try:
        return int(datetime.fromisoformat(value.replace("Z", "+00:00")).timestamp() * 1000)
    except ValueError:
        return None


def keep_repo_forbidden_flags(canyons: list[dict[str, Any]], repo: Path, files: dict[int, Path]) -> None:
    """A sheet the server read with the older scraper takes the repository's word on "forbidden",
    until its next reading."""
    for item in canyons:
        canyon_id = item["canyon"]["id"]
        repo_file = repo / REPO_CANYONS / f"{canyon_id}.json"
        if item.get("schemaVersion", 0) >= SITE_FORBIDDEN_SCHEMA or files[canyon_id] == repo_file or not repo_file.exists():
            continue
        repo_regulation = _read_json(repo_file)["canyon"]["reglementation"]
        item["canyon"]["reglementation"]["isForbidden"] = repo_regulation.get("isForbidden", False)


def build_room_import(scraper: ModuleType, repo: Path, files: dict[int, Path], work: Path) -> Path:
    """Room-import tables from the chosen canyon files; the other tables (watersheds, members...)
    come from the repository as they are."""
    full = work / "full"
    canyon_dir = full / "canyons"
    canyon_dir.mkdir(parents=True)
    for canyon_id, path in files.items():
        os.symlink(path.resolve(), canyon_dir / f"{canyon_id}.json")
    shutil.copytree(repo / ROOM_IMPORT, full / "room-import")
    canyons = scraper.load_canyons_from_output(full)
    keep_repo_forbidden_flags(canyons, repo, files)
    records = scraper.build_room_import_records(canyons)
    # The build stamps every row with "now": keep the real reading time of each sheet instead, so
    # the app refreshes a sheet from the site only when the server copy itself is old.
    read_at = {item["canyon"]["id"]: _iso_to_ms(_scraped_at(item)) for item in canyons}
    for row in records["tables"]["canyons"]:
        row["lastUpdated"] = read_at.get(row["id"]) or row["lastUpdated"]
    scraper.write_room_import_dataset(full, records)
    return full / "room-import"


def latest_schema(repo: Path) -> tuple[Path, dict[str, Any]]:
    candidates = [p for p in (repo / SCHEMAS).glob("*.json") if p.stem.isdigit()]
    if not candidates:
        raise JobAborted("REPO_INCOMPLETE", f"no Room schema in {SCHEMAS}")
    path = max(candidates, key=lambda p: int(p.stem))
    return path, _read_json(path)


def app_canyons_document(settings: Settings) -> dict[str, Any]:
    """The sheets of the canyons added in the app that the catalog must hold (see canyons.publication)."""
    service = CanyonService(settings.database_path, settings.pepper)
    try:
        export = service.export()
    finally:
        service.close()
    try:
        repo_document = app_canyons.load_repo_document(settings.repo_dir)
    except ValueError as exc:
        raise JobAborted("REPO_INCOMPLETE", str(exc)) from exc
    return app_canyons.merged_document(export, repo_document)


def generate_catalog(repo: Path, room_import: Path, schema_path: Path, output: Path, app_canyons_file: Path | None = None) -> None:
    command = [
        sys.executable,
        "-I",
        str(repo / GENERATOR),
        "--room-import-dir",
        str(room_import),
        "--schema",
        str(schema_path),
        "--output",
        str(output),
        "--canyon-chains",
        str(repo / CHAINS),
        "--recovered-geo-points",
        str(repo / RECOVERED_POINTS),
    ]
    if app_canyons_file is not None:
        command += ["--app-canyons", str(app_canyons_file)]
    completed = subprocess.run(command, capture_output=True, text=True, timeout=900, check=False)
    if completed.returncode != 0:
        tail = (completed.stderr or completed.stdout)[-1500:]
        raise JobAborted("GENERATOR_FAILED", tail)


def catalog_stats(db_path: Path, schema: dict[str, Any]) -> dict[str, Any]:
    """Checks that Room will open the file as this schema, and counts its rows."""
    connection = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
    try:
        version = connection.execute("PRAGMA user_version").fetchone()[0]
        expected_version = schema["database"]["version"]
        if version != expected_version:
            raise JobAborted("CATALOG_INVALID", f"user_version {version}, expected {expected_version}")
        row = connection.execute("SELECT identity_hash FROM room_master_table WHERE id = 42").fetchone()
        expected_hash = schema["database"]["identityHash"]
        if row is None or row[0] != expected_hash:
            raise JobAborted("CATALOG_INVALID", "Room identity hash differs from the schema")
        integrity = connection.execute("PRAGMA integrity_check").fetchone()[0]
        if integrity != "ok":
            raise JobAborted("CATALOG_INVALID", f"integrity_check: {integrity}")
        tables = [r[0] for r in connection.execute("SELECT name FROM sqlite_master WHERE type = 'table'")]
        counts = {
            table: connection.execute(f'SELECT COUNT(*) FROM "{table}"').fetchone()[0]
            for table in tables
            if table not in IGNORED_TABLES
        }
        blank = connection.execute("SELECT COUNT(*) FROM canyons WHERE TRIM(COALESCE(nom, '')) = ''").fetchone()[0]
        if blank:
            raise JobAborted("CATALOG_INVALID", f"{blank} canyons without a name")
    finally:
        connection.close()
    return {"schemaVersion": expected_version, "identityHash": expected_hash, "counts": counts}


def check_against_previous(stats: dict[str, Any], previous: dict[str, Any] | None) -> None:
    if not previous:
        return
    for table, share in MIN_KEPT_SHARE.items():
        before = previous.get("counts", {}).get(table, 0)
        after = stats["counts"].get(table, 0)
        if before and after < share * before:
            raise JobAborted("CATALOG_SHRANK", f"{table}: {after} rows, previously {before}")


def _blob_text(value: object) -> str:
    if isinstance(value, (bytes, bytearray, memoryview)):
        return bytes(value).hex()
    raise TypeError(f"unexpected value {type(value).__name__}")


def content_fingerprints(db_path: Path) -> tuple[str, dict[int, str]]:
    """Hash of the whole content without the reading times, and one hash per canyon row."""
    connection = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
    try:
        digest = hashlib.sha256()
        per_canyon: dict[int, str] = {}
        tables = sorted(r[0] for r in connection.execute("SELECT name FROM sqlite_master WHERE type = 'table'"))
        for table in tables:
            if table in IGNORED_TABLES:
                continue
            columns = [r[1] for r in connection.execute(f'PRAGMA table_info("{table}")')]
            if table == "canyons":
                columns = [c for c in columns if c != "lastUpdated"]
            selected = ", ".join(f'"{c}"' for c in columns)
            digest.update(f"\x00{table}\x00".encode())
            for row in connection.execute(f'SELECT {selected} FROM "{table}" ORDER BY {selected}'):
                encoded = json.dumps(row, ensure_ascii=False, separators=(",", ":"), default=_blob_text).encode("utf-8")
                digest.update(encoded)
                if table == "canyons":
                    per_canyon[row[columns.index("id")]] = hashlib.sha256(encoded).hexdigest()[:16]
    finally:
        connection.close()
    return digest.hexdigest(), per_canyon


def _gzip(source: Path, target: Path) -> None:
    with source.open("rb") as raw, target.open("wb") as out:
        with gzip.GzipFile(fileobj=out, mode="wb", compresslevel=9, mtime=0) as packed:
            shutil.copyfileobj(raw, packed, 1 << 20)


def _job_lock(path: Path):
    return exclusive_file_lock(path, lambda: JobAborted("ALREADY_RUNNING", "another catalog job holds the lock"))


def _current_path(settings: Settings) -> Path:
    return settings.data_dir / "catalog" / "current.db"


def _keep_current(settings: Settings, db_path: Path) -> None:
    """Copy of the last catalog built, read by the estimates job (canyons, weather points)."""
    current = _current_path(settings)
    shutil.copyfile(db_path, current.with_suffix(".db.part"))
    os.replace(current.with_suffix(".db.part"), current)


def _state_path(settings: Settings) -> Path:
    return settings.data_dir / "catalog" / "state.json"


def run(
    settings: Settings,
    *,
    ids: list[int] | None = None,
    limit: int | None = None,
    today: date | None = None,
    publish: bool = True,
    scraper_loader: Callable[[Path, str, float], ModuleType] = load_scraper,
) -> dict[str, Any]:
    """Runs the job and returns its report (also written to the reports folder)."""
    started = datetime.now(timezone.utc)
    report: dict[str, Any] = {"job": "catalog", "startedAt": started.isoformat(), "published": False}
    try:
        with _job_lock(settings.data_dir / "catalog.lock"):
            report.update(_run_locked(settings, ids=ids, limit=limit, today=today or started.date(), publish=publish, scraper_loader=scraper_loader))
    except JobAborted as exc:
        report.update({"aborted": exc.reason, "detail": exc.detail})
    report["finishedAt"] = datetime.now(timezone.utc).isoformat()
    settings.reports_dir.mkdir(parents=True, exist_ok=True)
    report_path = settings.reports_dir / f"catalog-{started.strftime('%Y%m%dT%H%M%SZ')}.json"
    atomic_write_bytes(report_path, json.dumps(report, ensure_ascii=False, indent=2).encode("utf-8"))
    return report


def _run_locked(
    settings: Settings,
    *,
    ids: list[int] | None,
    limit: int | None,
    today: date,
    publish: bool,
    scraper_loader: Callable[[Path, str, float], ModuleType],
) -> dict[str, Any]:
    repo = settings.repo_dir
    for required in (SCRAPER, GENERATOR, BUNDLES, ROOM_IMPORT, CHAINS, RECOVERED_POINTS):
        if not (repo / required).exists():
            raise JobAborted("REPO_INCOMPLETE", f"{required} is missing in {repo}")
    scraper = scraper_loader(repo, settings.user_agent, settings.request_delay_s)
    files = current_canyon_files(repo, settings.scraped_canyons_dir)
    if not files:
        raise JobAborted("REPO_INCOMPLETE", f"no canyon file in {REPO_CANYONS}")

    selection = ids if ids is not None else rotation_slice(files.keys(), today, settings.rotation_days)
    if limit is not None:
        selection = selection[:limit]
    result = scrape_slice(scraper, selection, files, settings.scraped_canyons_dir)
    check_scrape(result, len(selection))
    report: dict[str, Any] = {
        "requested": len(selection),
        "scraped": len(result.scraped),
        "changedCanyons": result.changed,
        "formatFailures": result.format_failures,
        "networkFailures": [{"id": i, "error": e} for i, e in result.network_failures],
    }

    schema_path, schema = latest_schema(repo)
    state_path = _state_path(settings)
    state = _read_json(state_path) if state_path.exists() else {}
    added = app_canyons_document(settings)
    added_digest = app_canyons.digest(added)
    report["appCanyons"] = len(added["canyons"])
    with tempfile.TemporaryDirectory(prefix="dc-catalog-", dir=settings.data_dir) as tmp:
        work = Path(tmp)
        room_import = build_room_import(scraper, repo, files, work)
        added_file = work / "app-canyons.json"
        added_file.write_bytes(app_canyons.to_bytes(added))
        db_path = work / "catalog.db"
        generate_catalog(repo, room_import, schema_path, db_path, added_file)
        stats = catalog_stats(db_path, schema)
        same_schema = state.get("stats", {}).get("identityHash") == stats["identityHash"]
        check_against_previous(stats, state.get("stats") if same_schema else None)
        fingerprint, _ = content_fingerprints(db_path)
        bundles_module = load_module(repo / BUNDLES, "dc_catalog_bundles")
        bundles = list(bundles_module.canyon_bundles(db_path))
        bundle_hashes = {str(b.canyon_id): b.hash for b in bundles}
        previous_hashes: dict[str, str] = state.get("bundleHashes", {})
        if previous_hashes:
            touched = {k for k, v in bundle_hashes.items() if previous_hashes.get(k) != v} | (previous_hashes.keys() - bundle_hashes.keys())
            report["catalogChanges"] = sorted(int(k) for k in touched)
        report["counts"] = stats["counts"]
        content_changed = not same_schema or state.get("fingerprint") != fingerprint
        forum_hash, forum_data = bundles_module.shared_table(db_path, "forum_users")
        index_core = {
            "bundleSchema": bundles_module.BUNDLE_SCHEMA,
            "schemaVersion": stats["schemaVersion"],
            "identityHash": stats["identityHash"],
            "bundlePath": BUNDLE_PATH,
            "canyons": {str(b.canyon_id): [b.hash, b.read_at_ms] for b in bundles},
            "shared": {"forum_users": {"hash": forum_hash, "path": SHARED_PATH.format(table="forum_users", hash=forum_hash)}},
        }
        index_digest = hashlib.sha256(manifest.encode_payload(index_core)).hexdigest()
        if not content_changed and state.get("indexDigest") == index_digest:
            report["unchanged"] = True
            if not _current_path(settings).exists():
                _keep_current(settings, db_path)
            if publish and state.get("appCanyonsDigest") != added_digest:
                atomic_write_bytes(state_path, json.dumps({**state, "appCanyonsDigest": added_digest}, ensure_ascii=False).encode("utf-8"))
            return report
        if not publish:
            report["dryRun"] = True
            return report

        data_version = manifest.utc_now_iso()
        with publication_lock(settings.lock_path):
            new_bundles = write_bundles(settings.v1_dir, bundles, bundles_module.gzip_bytes)
            write_if_absent(settings.v1_dir / index_core["shared"]["forum_users"]["path"], bundles_module.gzip_bytes(forum_data))
            index_file = work / "catalog-index.json.gz"
            index_file.write_bytes(bundles_module.gzip_bytes(manifest.encode_payload({**index_core, "dataVersion": data_version})))
            index_published = publish_file(settings.v1_dir, index_file, ".json.gz")
            manifest_state = manifest.load_state(settings)
            published = None
            if content_changed or not manifest_state.get("catalogs"):
                packed = work / "catalog.db.gz"
                _gzip(db_path, packed)
                published = publish_file(settings.v1_dir, packed, ".db.gz")
                manifest_state["catalogs"] = [
                    {
                        "schemaVersion": stats["schemaVersion"],
                        "identityHash": stats["identityHash"],
                        "dataVersion": data_version,
                        "path": published["path"],
                        "sha256": published["sha256"],
                        "size": published["size"],
                        "uncompressedSize": db_path.stat().st_size,
                        "canyonCount": stats["counts"].get("canyons", 0),
                    }
                ]
            manifest_state["catalogIndex"] = {
                "schemaVersion": stats["schemaVersion"],
                "identityHash": stats["identityHash"],
                "dataVersion": data_version,
                "path": index_published["path"],
                "sha256": index_published["sha256"],
                "size": index_published["size"],
            }
            manifest.publish(settings, manifest_state)
            prune_files(settings.v1_dir, manifest.referenced_files(manifest_state))
            prune_bundles(settings.v1_dir, set(bundle_hashes.values()), forum_hash)
        write_reference(settings.canyon_reference_path, build_reference_from_catalog(db_path))
        _keep_current(settings, db_path)
        new_state = {
            "fingerprint": fingerprint,
            "stats": stats,
            "dataVersion": data_version if content_changed else state.get("dataVersion", data_version),
            "file": published or state.get("file"),
            "bundleHashes": bundle_hashes,
            "indexDigest": index_digest,
            "appCanyonsDigest": added_digest,
        }
        atomic_write_bytes(state_path, json.dumps(new_state, ensure_ascii=False).encode("utf-8"))
        report.update({"published": True, "dataVersion": data_version, "catalogFile": published is not None, "newBundles": new_bundles})
        return report


def run_app_canyons(settings: Settings) -> dict[str, Any]:
    """Frequent light job: when the published sheets of the canyons added in the app changed since
    the last catalog, builds and publishes the catalog again without reading the site."""
    state_path = _state_path(settings)
    state = _read_json(state_path) if state_path.exists() else {}
    try:
        added = app_canyons_document(settings)
    except JobAborted as exc:
        return {"job": "app-canyons", "aborted": exc.reason, "detail": exc.detail}
    if state.get("appCanyonsDigest") == app_canyons.digest(added):
        return {"job": "app-canyons", "unchanged": True, "appCanyons": len(added["canyons"])}
    report = run(settings, ids=[])
    report["job"] = "app-canyons"
    return report
