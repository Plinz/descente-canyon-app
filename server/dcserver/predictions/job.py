"""Debit estimates job: every canyon, four times a day, published as one signed file.

Each run:
1. reads the site's "derniers débits" grid (one page) and the debit pages of the canyons with a new
   report, plus a slice of the pages never read (the reports since the lookups were built);
2. refreshes the forecasts (and the recent archive) of the grid cells already usable;
3. reads the rain gauges near the canyons (Météo-France daily and hourly files, MeteoSwiss), once a
   day for all of them;
4. estimates today and the four next days (J0 to J+4) of every canyon whose window is complete, with the app's model and
   feature path (and the shadow model of modele_statistique/shadow/ when there is one, recorded
   but not published), and records them in the journal (journal.py) to check them against the
   reports that come in (live check, published with the estimates);
5. publishes the estimates (gzipped JSON, referenced by the signed manifest);
6. then locates the new canyons and fills the windows of the new cells within the Open-Meteo budget
   (which can take an hour or two the first days), and estimates and publishes again when cells
   became usable.

Between these runs, [run_reports] (every quarter of an hour) reads the grid again and estimates once
more, with the weather already kept, the canyons with a new report and those that count them as
neighbours, then publishes the file with them.

The app only shows these estimates (lists, map, canyon page, outings): it computes none itself.
"""
from __future__ import annotations

import gzip
import json
import math
import os
import sqlite3
import sys
import tempfile
import time
import urllib.error
from collections import Counter
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any
from zoneinfo import ZoneInfo

from .. import manifest
from ..canyons.content import FIRST_APP_CANYON_ID
from ..config import Settings
from ..publish import atomic_write_bytes, prune_files, publication_lock, publish_file
from ..util import exclusive_file_lock, iso_utc
from . import bafu as BAFU
from . import catch_up as CU
from . import gauges as G
from . import health as H
from . import live_rivers as LR
from . import reports as RP
from . import river_gauges as RGS
from . import saih as SAIH
from . import rain_store as RS
from . import saih_rain as SR
from . import weather as W
from .journal import Journal, Logged
from .model import ASSETS_DIR, DEBIT_MODEL_DIR, NEAR_HORIZON, CanyonInputs, ModelRunner, weather_target
from .net import Net

SCHEMA = 1
PIPELINE_DIR = Path("scripts/debits")
SHADOW_DIR = ASSETS_DIR / "shadow"
ESTIMATE_BATCH = 256
FULL_RUN_LOCK_WAIT_S = 20 * 60
LOCK_POLL_S = 5.0
REPORTS_REPORT = "reports-latest.json"


class JobAborted(RuntimeError):
    def __init__(self, reason: str, detail: str) -> None:
        super().__init__(f"{reason}: {detail}")
        self.reason = reason
        self.detail = detail


@dataclass
class Sources:
    """Network access of the job (replaced by fakes in the tests)."""

    fetch_json: W.FetchJson
    # open_url(url, if_modified_since=None): the response, None (404) or gauges.NOT_MODIFIED (304).
    open_url: Callable[..., Any]
    fetch_text: Callable[[str], str]
    clock: Callable[[], float] = time.time
    sleep: Callable[[float], None] = time.sleep
    # post_json(url, body): JSON POST (BAFU GraphQL); None leaves the Swiss gauges unread.
    post_json: Callable[[str, dict], Any] | None = None
    # HTTP of the readers of rain_networks and river_networks; None leaves them unread.
    net: Net | None = None


def default_sources(settings: Settings) -> Sources:
    def fetch_json(url: str, params: dict) -> dict:
        return W.http_fetch_json(url, params, settings.user_agent)

    def open_url(url: str, if_modified_since: str | None = None):
        return G.http_stream(url, settings.user_agent, if_modified_since=if_modified_since)

    def fetch_text(url: str) -> str:
        return Net(settings.user_agent, {}, timeout=60).get_text(url)

    def post_json(url: str, body: dict) -> dict:
        return BAFU.http_post_json(url, body, settings.user_agent)

    return Sources(fetch_json, open_url, fetch_text, post_json=post_json, net=Net(settings.user_agent, os.environ))


@dataclass
class CatalogCanyon:
    canyon_id: int
    canyon: dict[str, Any]
    target: tuple[float, float, str] | None


def load_catalog(path: Path) -> dict[int, CatalogCanyon]:
    """The canyons of the last catalog the server built (data/catalog/current.db)."""
    if not path.exists():
        raise JobAborted("NO_CATALOG", f"{path} is missing: run the catalog job first")
    connection = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    try:
        watersheds = {
            row[0]: (row[1], row[2], row[3], row[4])
            for row in connection.execute(
                "SELECT canyonId, bboxMinLongitude, bboxMinLatitude, bboxMaxLongitude, bboxMaxLatitude FROM watersheds "
                "WHERE bboxMinLongitude IS NOT NULL AND bboxMaxLatitude IS NOT NULL"
            )
        }
        points: dict[int, list[tuple[str, float, float]]] = {}
        for canyon_id, kind, latitude, longitude in connection.execute("SELECT canyonId, type, latitude, longitude FROM geo_points"):
            if latitude is not None and longitude is not None:
                points.setdefault(canyon_id, []).append((kind, latitude, longitude))
        canyons = {}
        for canyon_id, region, massif, altitude, denivele, longueur, cascade in connection.execute(
            # The canyons added in the app have no reports (the site does not know them): no estimate yet.
            "SELECT id, region, massif, altitudeDepart, denivele, longueur, cascadeMax FROM canyons WHERE id < ?",
            (FIRST_APP_CANYON_ID,),
        ):
            canyons[canyon_id] = CatalogCanyon(
                canyon_id,
                {"region": region, "massif": massif, "altitudeDepart": altitude, "denivele": denivele, "longueur": longueur, "cascadeMax": cascade},
                weather_target(canyon_id, watersheds.get(canyon_id), points.get(canyon_id, [])),
            )
        return canyons
    finally:
        connection.close()


def _job_lock(path: Path, wait_s: float = 0.0, sleep: Callable[[float], None] = time.sleep):
    """The lock of the estimates jobs; [wait_s] seconds to wait for the other job to finish."""
    return exclusive_file_lock(
        path,
        lambda: JobAborted("ALREADY_RUNNING", "another predictions job holds the lock"),
        wait_s=wait_s,
        poll_s=LOCK_POLL_S,
        sleep=sleep,
    )


def run(settings: Settings, *, publish: bool = True, ids: list[int] | None = None, sources: Sources | None = None) -> dict[str, Any]:
    sources = sources or default_sources(settings)
    started = datetime.fromtimestamp(sources.clock(), timezone.utc)
    report: dict[str, Any] = {"job": "predictions", "startedAt": started.isoformat(), "published": False}
    try:
        # A reports run lasts a minute or two: the full run waits for it rather than being lost.
        with _job_lock(settings.data_dir / "predictions.lock", wait_s=FULL_RUN_LOCK_WAIT_S):
            report.update(_run_locked(settings, publish=publish, ids=ids, sources=sources))
    except JobAborted as exc:
        report.update({"aborted": exc.reason, "detail": exc.detail})
    report["finishedAt"] = datetime.fromtimestamp(sources.clock(), timezone.utc).isoformat()
    settings.reports_dir.mkdir(parents=True, exist_ok=True)
    path = settings.reports_dir / f"predictions-{started.strftime('%Y%m%dT%H%M%SZ')}.json"
    atomic_write_bytes(path, json.dumps(report, ensure_ascii=False, indent=2).encode("utf-8"))
    return report


@dataclass
class _Context:
    settings: Settings
    sources: Sources
    runner: ModelRunner
    catalog: dict[int, CatalogCanyon]
    store: W.WeatherStore
    meteo: W.OpenMeteo
    reports: RP.ReportStore
    report: dict[str, Any] = field(default_factory=dict)
    # Only some canyons of the catalog (--ids).
    partial: bool = False
    # Recorded in the journal next to the published model, never published.
    shadow: ModelRunner | None = None
    # Gauges on the canyons' streams (Hub'Eau, SAIH Ebro), None without the asset.
    gauges: RGS.RiverGauges | None = None
    # SAIH Ebro rain gauges, None when they cannot be opened.
    saih_rain: SR.SaihRain | None = None
    # Rain gauges of the other networks (rain_networks), None when they cannot be opened.
    network_rain: RS.RainStore | None = None
    # What the last estimate read of the gauges (catch_up.measure).
    arrived: tuple[int, CU.Coverage] | None = None


def _run_locked(settings: Settings, *, publish: bool, ids: list[int] | None, sources: Sources) -> dict[str, Any]:
    repo = settings.repo_dir
    for required in (DEBIT_MODEL_DIR / "runtime_reference.py", PIPELINE_DIR / "pipeline_lib.py", Path("modele_statistique/thresholds.json")):
        if not (repo / required).exists():
            raise JobAborted("REPO_INCOMPLETE", f"{required} is missing in {repo}")
    catalog = load_catalog(settings.data_dir / "catalog" / "current.db")
    if ids is not None:
        wanted = set(ids)
        catalog = {i: c for i, c in catalog.items() if i in wanted}
    runner = ModelRunner(repo)
    work_dir = settings.data_dir / "predictions"
    store = W.WeatherStore(work_dir / "weather.sqlite3")
    meteo = W.OpenMeteo(
        store, sources.fetch_json, settings.openmeteo_daily_calls, settings.openmeteo_seconds_per_call,
        settings.openmeteo_api_key, clock=sources.clock, sleep=sources.sleep,
    )
    context = _Context(settings, sources, runner, catalog, store, meteo, RP.ReportStore(settings.data_dir), partial=ids is not None)
    context.shadow = load_shadow(settings, runner, context.report)
    context.gauges = _open_gauges(settings, context.report)
    context.saih_rain = _open_saih_rain(settings, context.report)
    context.network_rain = _open_network_rain(settings, context.report)
    journal = _open_journal(work_dir, context.report)
    try:
        now = sources.clock()
        today_utc = datetime.fromtimestamp(now, timezone.utc).date()
        report = context.report
        report["modelVersion"] = runner.version
        _read_reports(context, today_utc)
        # One SAIH Ebro client for the river and the rain gauges: the API's pace holds across both.
        saih = SAIH.SaihClient(sources.fetch_json, settings.saih_api_key, sources.sleep)
        if context.gauges is not None:
            try:
                report["riverGauges"] = context.gauges.refresh(sources.fetch_json, now, saih=saih,
                                                               bafu=BAFU.BafuClient(sources.post_json), net=sources.net)
            except Exception as error:  # noqa: BLE001 - the gauges are an input among others
                report["riverGauges"] = {"error": repr(error)[:300]}
        if context.saih_rain is not None:
            try:
                report["saihRain"] = context.saih_rain.refresh(saih, now)
            except Exception as error:  # noqa: BLE001 - the rain gauges are an input among others
                report["saihRain"] = {"error": repr(error)[:300]}
        if context.network_rain is not None and sources.net is not None:
            try:
                report["rainNetworks"] = context.network_rain.refresh(sources.net, now)
            except Exception as error:  # noqa: BLE001 - the rain gauges are an input among others
                report["rainNetworks"] = {"error": repr(error)[:300]}
        weather = _WeatherUpdate(context, today_utc)
        weather.refresh()
        # The estimates of the canyons already usable go out first: filling the new cells can take
        # an hour or two of the Open-Meteo budget, and the morning estimates must not wait for it.
        entries = _estimate_and_publish(context, journal, today_utc, publish)
        if weather.fill():
            entries = _estimate_and_publish(context, journal, today_utc, publish)
        weather.write_report()
        # A run on some canyons only (--ids) would say nothing of the other gauges.
        if not context.partial:
            _write_health(context, catalog, today_utc, full=True)
        report["estimated"] = len(entries)
        if publish and context.gauges is not None and not context.partial:
            # The flows just read, so that the hourly file is never older than the estimates.
            try:
                LR.read(work_dir, now)
                _publish_rivers(settings, context.gauges, sources.clock(), {})
            except Exception as error:  # noqa: BLE001 - the estimates are out
                report["riversError"] = repr(error)[:300]
        store.prune(today_utc)
        if not entries:
            report["unpublished"] = "NO_ESTIMATE"
        elif not publish:
            report["dryRun"] = True
        return report
    finally:
        if journal is not None:
            journal.close()
        _close_gauges(context)
        store.close()


def _open_gauges(settings: Settings, report: dict[str, Any]) -> RGS.RiverGauges | None:
    """The river gauges (asset + measured values); None, reported, when they cannot be opened."""
    try:
        return RGS.RiverGauges(settings.repo_dir, settings.data_dir / "predictions" / "river-gauges.sqlite3")
    except Exception as error:  # noqa: BLE001 - the estimates go out without them
        report["riverGauges"] = {"error": repr(error)[:300]}
        return None


def _open_saih_rain(settings: Settings, report: dict[str, Any]) -> SR.SaihRain | None:
    """The SAIH Ebro rain gauges (asset + days read); None, reported, when they cannot be opened."""
    try:
        return SR.SaihRain(settings.repo_dir, settings.data_dir / "predictions" / "saih-rain.sqlite3")
    except Exception as error:  # noqa: BLE001 - the estimates go out without them
        report["saihRain"] = {"error": repr(error)[:300]}
        return None


def _open_network_rain(settings: Settings, report: dict[str, Any]) -> RS.RainStore | None:
    """The rain gauges of rain_networks (assets + days read); None, reported, when they cannot be opened."""
    try:
        return RS.RainStore(settings.repo_dir, settings.data_dir / "predictions" / "rain-networks.sqlite3")
    except Exception as error:  # noqa: BLE001 - the estimates go out without them
        report["rainNetworks"] = {"error": repr(error)[:300]}
        return None


def _local_day_rain(context: _Context) -> Callable[[list[str]], dict[str, dict[int, float]]]:
    """Daily rain of the networks read by their own module (SAIH Ebro, rain_networks)."""
    def read(codes: list[str]) -> dict[str, dict[int, float]]:
        out: dict[str, dict[int, float]] = {}
        if context.saih_rain is not None:
            out.update(context.saih_rain.daily([c for c in codes if G.is_saih(c)]))
        if context.network_rain is not None:
            out.update(context.network_rain.daily(codes))
        return out
    return read


def _close_gauges(context: _Context) -> None:
    if context.gauges is not None:
        context.gauges.close()
    if context.saih_rain is not None:
        context.saih_rain.close()
    if context.network_rain is not None:
        context.network_rain.close()


def _open_journal(work_dir: Path, report: dict[str, Any]) -> Journal | None:
    # The journal never stops the estimates (a full disk, a damaged file): they go out without it.
    try:
        return Journal(work_dir)
    except Exception as error:  # noqa: BLE001
        report["journalError"] = repr(error)[:300]
        return None


def load_shadow(settings: Settings, runner: ModelRunner, report: dict[str, Any]) -> ModelRunner | None:
    """The shadow model (modele_statistique/shadow/: model files and thresholds.json, optionally its
    feature_spec.json), or None when there is none, it fails to load or it is the published one."""
    directory = settings.shadow_model_dir or settings.repo_dir / SHADOW_DIR
    if not (directory / "thresholds.json").exists():
        return None
    try:
        shadow = ModelRunner(settings.repo_dir, models_dir=directory, share=runner)
    except Exception as error:  # noqa: BLE001 - the shadow never stops the published estimates
        report["shadow"] = {"error": repr(error)[:300]}
        return None
    if shadow.version == runner.version:
        report["shadow"] = {"model": shadow.version, "skipped": "SAME_AS_PUBLISHED"}
        return None
    report["shadow"] = {"model": shadow.version}
    return shadow


# 1. Reports


def _pipeline_modules(repo: Path):
    for directory in (repo / PIPELINE_DIR, repo / DEBIT_MODEL_DIR):
        if str(directory) not in sys.path:
            sys.path.insert(0, str(directory))
    import features
    import label_quality
    import pipeline_lib

    return pipeline_lib, label_quality, features


def _read_reports(context: _Context, today_utc: date) -> None:
    store = context.reports
    fresh = _read_grid(context.sources, store, context.catalog, context.report, today_utc)
    never_read = [
        canyon_id for canyon_id in _shipped_order(context) if store.page(canyon_id) is None and canyon_id not in fresh
    ]
    to_read = (fresh + never_read)[: context.settings.debit_pages_per_run]
    read, failures = _read_pages(context.settings, context.sources, store, to_read)
    context.report["debitPages"] = {
        "newReports": len(fresh), "read": read, "failures": failures[:20],
        "neverRead": max(len(never_read) - max(len(to_read) - len(fresh), 0), 0),
    }


def _read_grid(sources: Sources, store: RP.ReportStore, catalog: dict[int, CatalogCanyon], report: dict[str, Any], today_utc: date) -> list[int]:
    """Reads the "derniers débits" grid and keeps it; returns the canyons with a cell it did not have."""
    previous = set(store.latest_grid())
    try:
        cells = RP.parse_grid(sources.fetch_text(RP.GRID_URL))
    except (OSError, urllib.error.URLError, ValueError) as error:
        cells = []
        report["gridError"] = repr(error)[:300]
    if cells:
        store.save_grid(cells, today_utc)
    report["gridCells"] = len(cells)
    return sorted({canyon_id for canyon_id, day, rank in cells if (canyon_id, day, rank) not in previous and canyon_id in catalog})


def _read_pages(settings: Settings, sources: Sources, store: RP.ReportStore, to_read: list[int]) -> tuple[int, list[dict]]:
    modules = _pipeline_modules(settings.repo_dir)
    read, failures = 0, []
    for index, canyon_id in enumerate(to_read):
        if index:
            sources.sleep(settings.request_delay_s)
        try:
            html = sources.fetch_text(RP.DEBIT_PAGE_URL.format(id=canyon_id))
            read_at = datetime.fromtimestamp(sources.clock(), timezone.utc).isoformat()
            reports = RP.parse_debit_page(*modules, canyon_id, html)
            if not reports and store.page(canyon_id):
                # A maintenance page or a changed format also parses to nothing: keep what was read before.
                raise ValueError("no report on the page, the stored page is kept")
            store.save_page(canyon_id, reports, read_at)
            read += 1
        except Exception as error:  # noqa: BLE001 - one page never stops the run
            failures.append({"id": canyon_id, "error": repr(error)[:200]})
    return read, failures


# Between the full runs: the new reports


def run_reports(settings: Settings, *, sources: Sources | None = None) -> dict[str, Any]:
    """Every quarter of an hour: the canyons with a new report on the grid, and those that count
    them as neighbours, estimated again with the weather already kept (no Open-Meteo call) and
    published with the other canyons of the last file; in the morning, once an hour, every canyon
    when gauge values have arrived since (``catch_up.py``). Skipped while the full run works."""
    sources = sources or default_sources(settings)
    started = datetime.fromtimestamp(sources.clock(), timezone.utc)
    report: dict[str, Any] = {"job": "reports", "startedAt": started.isoformat(), "published": False}
    try:
        with _job_lock(settings.data_dir / "predictions.lock"):
            report.update(_reports_locked(settings, sources))
            report["rivers"] = _live_rivers(settings, sources)
    except JobAborted as exc:
        report.update({"aborted": exc.reason, "detail": exc.detail})
    report["finishedAt"] = datetime.fromtimestamp(sources.clock(), timezone.utc).isoformat()
    settings.reports_dir.mkdir(parents=True, exist_ok=True)
    # One file, written again each time: four an hour would pile up.
    atomic_write_bytes(settings.reports_dir / REPORTS_REPORT, json.dumps(report, ensure_ascii=False, indent=2).encode("utf-8"))
    return report


def _live_rivers(settings: Settings, sources: Sources) -> dict[str, Any] | None:
    """Once an hour, the latest flows of the gauges, published apart (``live_rivers.py``)."""
    now = sources.clock()
    work_dir = settings.data_dir / "predictions"
    if not LR.due(work_dir, now):
        return None
    report: dict[str, Any] = {}
    gauges = _open_gauges(settings, report)
    if gauges is None:
        return report
    try:
        LR.read(work_dir, now)
        report["read"] = LR.refresh(gauges, sources.fetch_json, now, saih=SAIH.SaihClient(sources.fetch_json, settings.saih_api_key, sources.sleep),
                                    bafu=BAFU.BafuClient(sources.post_json), net=sources.net)
        _publish_rivers(settings, gauges, now, report)
    except Exception as error:  # noqa: BLE001 - the flows of the estimates stay
        report["error"] = repr(error)[:300]
    finally:
        gauges.close()
    return report


def _publish_rivers(settings: Settings, gauges: RGS.RiverGauges, now: float, report: dict[str, Any]) -> None:
    payload = LR.payload(gauges, now)
    if payload["gauges"]:
        report["gauges"] = len(payload["gauges"])
        _publish_file(settings, "rivers", LR.SCHEMA, _gzipped(payload), now)


def _reports_locked(settings: Settings, sources: Sources) -> dict[str, Any]:
    entry = manifest.load_state(settings).get("predictions")
    if not entry:
        raise JobAborted("NO_ESTIMATES", "the predictions job has not published yet")
    published = json.loads(gzip.decompress((settings.v1_dir / entry["path"]).read_bytes()))
    catalog = load_catalog(settings.data_dir / "catalog" / "current.db")
    reports = RP.ReportStore(settings.data_dir)
    now = sources.clock()
    today_utc = datetime.fromtimestamp(now, timezone.utc).date()
    result: dict[str, Any] = {}
    work_dir = settings.data_dir / "predictions"
    fresh = _read_grid(sources, reports, catalog, result, today_utc)
    result["newReports"] = len(fresh)
    catch_up = CU.due(work_dir, now)
    if not fresh and not catch_up:
        return result
    if fresh:
        read, failures = _read_pages(settings, sources, reports, fresh[: settings.debit_pages_per_run])
        result["debitPages"] = {"read": read, "failures": failures[:20]}
    runner = ModelRunner(settings.repo_dir)
    if runner.version != published.get("modelVersion"):
        # A new model in the repository: the next full run publishes every canyon with it.
        result["skipped"] = "MODEL_CHANGED"
        return result
    affected = set(fresh) | _counting_as_neighbours(runner, fresh)
    store = W.WeatherStore(work_dir / "weather.sqlite3")
    meteo = W.OpenMeteo(store, sources.fetch_json, 0.0, 0.0, clock=sources.clock, sleep=sources.sleep)
    context = _Context(settings, sources, runner, {c: catalog[c] for c in sorted(affected) if c in catalog}, store, meteo, reports, result, partial=True)
    # The gauge values already read (read again only by the morning catch-up).
    context.gauges = _open_gauges(settings, result)
    context.saih_rain = _open_saih_rain(settings, result)
    context.network_rain = _open_network_rain(settings, result)
    try:
        values = _catch_up(context, catalog, today_utc, now) if catch_up else None
        if catch_up:
            # Also when nothing arrived: this reading is the latest.
            _write_health(context, catalog, today_utc, full=False)
        if values is None and not fresh:
            return result
        # Not recorded in the journal: it keeps the estimates of the full runs, at fixed times.
        entries = _estimate(context, None, today_utc, now, values)
        if values is not None:
            affected = set(catalog)
            CU.published(work_dir, today_utc, context.arrived[0])
    finally:
        _close_gauges(context)
        store.close()
    canyons = dict(published["canyons"])
    changed = sorted(int(k) for k, v in entries.items() if canyons.get(k) != v)
    result.update({"affected": len(affected), "estimated": len(entries), "changed": len(changed), "changedCanyons": changed[:50]})
    if not changed:
        return result
    canyons.update(entries)
    # The file keeps the time of the full run: its weather is that run's.
    data = _payload_bytes(published, canyons, now)
    _publish_bytes(settings, data, now, result)
    return result


def _catch_up(context: _Context, catalog: dict[int, CatalogCanyon], today_utc: date, now: float) -> _GaugeValues | None:
    """Asks again the sources lacking yesterday; the gauge values of every canyon when some arrived
    since the last publication, else None (the context is left as it was)."""
    settings, sources = context.settings, context.sources
    work_dir = settings.data_dir / "predictions"
    CU.checked(work_dir, now)
    wanted = context.catalog
    context.catalog = catalog
    values = _gauge_values(context, today_utc)
    lacking = CU.lacking(context.arrived[1])
    report: dict[str, Any] = {"lacking": sorted(lacking)}
    context.report["catchUp"] = report
    saih = SAIH.SaihClient(sources.fetch_json, settings.saih_api_key, sources.sleep)
    rivers = {source.removeprefix("river:") for source in lacking if source.startswith("river:")}
    networks = {source.removeprefix("rain:") for source in lacking if source.startswith("rain:")}
    refreshes = []
    if context.gauges is not None and rivers:
        refreshes.append(("riverGauges", lambda: context.gauges.refresh(
            sources.fetch_json, now, saih=saih, bafu=BAFU.BafuClient(sources.post_json), net=sources.net, only=rivers)))
    if context.saih_rain is not None and SR.PREFIX in networks:
        refreshes.append(("saihRain", lambda: context.saih_rain.refresh(saih, now)))
    if context.network_rain is not None and sources.net is not None and networks:
        refreshes.append(("rainNetworks", lambda: context.network_rain.refresh(sources.net, now, only=networks)))
    for name, refresh in refreshes:
        try:
            report[name] = refresh()
        except Exception as error:  # noqa: BLE001 - the gauges are an input among others
            report[name] = {"error": repr(error)[:300]}
    if refreshes:
        values = _gauge_values(context, today_utc)
    count, coverage = context.arrived
    CU.log(work_dir, now, "catchUp", coverage)
    report["new"] = CU.has_new(work_dir, today_utc, count)
    if not report["new"]:
        context.catalog = wanted
        return None
    return values


def _write_health(context: _Context, catalog: dict[int, CatalogCanyon], today_utc: date, *, full: bool) -> None:
    """The health of the sources for the admin tool (health.py); never stops the run. The weather and
    the site are only judged by the full run, which reads them."""
    report, settings = context.report, context.settings
    now = context.sources.clock()
    work_dir = settings.data_dir / "predictions"
    try:
        today = W.epoch_day(today_utc)
        codes = {canyon_id: [code for code, _ in context.runner.rain_stations(canyon_id)] for canyon_id in catalog}
        sources = H.rain_sources(codes, context.network_rain, context.saih_rain, work_dir / "gauges")
        if context.gauges is not None:
            sources += H.river_sources(context.gauges, today)
        regions = {canyon_id: c.canyon.get("region") or "" for canyon_id, c in catalog.items()}
        weather = H.weather_summary(context.store, report, settings.openmeteo_daily_calls, today_utc, now) if full else None
        report["health"] = H.write(work_dir, now, sources, regions, report, weather, H.site_summary(report) if full else None)
    except Exception as error:  # noqa: BLE001 - the health never stops the estimates
        report["health"] = {"error": repr(error)[:300]}


def _counting_as_neighbours(runner: ModelRunner, canyon_ids: list[int]) -> set[int]:
    """The canyons whose neighbour features read the grid cells of [canyon_ids]."""
    wanted = {str(c) for c in canyon_ids}
    found = set()
    for canyon_id, values in runner.lookups["canyons"].items():
        if any(key[0] == "n" and key[1:] in wanted for key in values):
            found.add(int(canyon_id))
    return found


def _shipped_order(context: _Context) -> list[int]:
    """Canyons with reports in the lookups, the most recent first (the pages worth reading first)."""
    last: dict[int, int] = {}
    for canyon_id, entry in context.runner.lookups["canyons"].items():
        days = [int(round(v)) // 10 for k, v in entry.items() if k.startswith("h") and k[1:].isdigit()]
        if days and int(canyon_id) in context.catalog:
            last[int(canyon_id)] = max(days)
    return sorted(last, key=lambda c: (-last[c], c))


# 2. Weather


def _priority(context: _Context, today_utc: date) -> list[int]:
    """Canyons by interest: recent reports on the grid first, then recent reports in the lookups."""
    recent = W.epoch_day(today_utc) - RP.RECENT_DAYS
    activity: dict[int, int] = {}
    for canyon_id, days in context.reports.grid_cells().items():
        activity[canyon_id] = sum(1 for day in days if day >= recent)
    shipped = {canyon_id: index for index, canyon_id in enumerate(_shipped_order(context))}
    return sorted(context.catalog, key=lambda c: (-activity.get(c, 0), shipped.get(c, len(shipped)), c))


class _WeatherUpdate:
    """The weather of the cells: [refresh] keeps the usable cells current (their forecasts first),
    [fill] then adds the new canyons and cells within what the later runs of the day keep."""

    def __init__(self, context: _Context, today_utc: date) -> None:
        self.context = context
        self.today_utc = today_utc
        self.stats: dict[str, Any] = {"locate": 0, "forecast": 0, "archiveRefresh": 0, "archiveFill": 0, "mismatches": [], "errors": []}
        self.order: list[int] = []
        self.to_locate: list[int] = []
        self.complete: list[str] = []

    def _attempt(self, step: str, action: Callable[[], None]) -> bool:
        """Runs one call; False when the budget of the day is spent (the caller stops)."""
        try:
            action()
            self.stats[step] += 1
        except W.BudgetExhausted:
            return False
        except W.CellMismatch as error:
            self.stats["mismatches"].append(str(error)[:200])
        except Exception as error:  # noqa: BLE001 - a cell never stops the run
            self.stats["errors"].append(f"{step}: {error!r}"[:200])
        return True

    def _save(self, cell: str, source: str, point: W.Located, fetch: Callable[[], dict]) -> None:
        self.context.store.save_daily(cell, source, fetch(), point.elevation, self.context.sources.clock())

    def refresh(self) -> None:
        context, store, meteo = self.context, self.context.store, self.context.meteo
        now = context.sources.clock()
        self.order = _priority(context, self.today_utc)
        for canyon_id in self.order:
            target = context.catalog[canyon_id].target
            if target is not None and store.set_target(canyon_id, target[0], target[1]):
                self.to_locate.append(canyon_id)
        # A run on some canyons only (--ids) keeps the weather of the others.
        if not context.partial:
            store.forget_canyons({c for c in context.catalog if context.catalog[c].target is not None})
            store.drop_unused_cells()
        max_age = context.settings.forecast_max_age_h * 3600
        self.complete = [cell for cell in _cells_in_order(store, self.order) if store.archive_complete(cell, self.today_utc)]
        # Forecasts of the cells already usable first: they keep every published estimate fresh.
        for cell in self.complete:
            age = store.forecast_age(cell, now)
            if age is None or age >= max_age:
                point = store.representative(cell)
                if point and not self._attempt("forecast", lambda c=cell, p=point: self._save(c, "F", p, lambda: meteo.forecast(p))):
                    return
        for cell in self.complete:
            span = store.archive_range(cell, self.today_utc, now)
            point = store.representative(cell)
            if span and point and not self._attempt("archiveRefresh", lambda c=cell, p=point, s=span: self._refresh_archive(c, p, s)):
                return

    def _refresh_archive(self, cell: str, point: W.Located, span: tuple[date, date]) -> None:
        store = self.context.store
        try:
            self._save(cell, "A", point, lambda: self.context.meteo.archive(point, *span, grid_point=store.archive_cell(cell)))
        except W.CellMismatch:
            # Another grid point than the window's (a new representative canyon, a change at
            # Open-Meteo): the next fill reads the whole window again from that point.
            store.drop_archive(cell)
            raise

    def fill(self) -> int:
        """Locates the new canyons and fills the cells not usable yet; returns how many became usable."""
        context, store, meteo = self.context, self.context.store, self.context.meteo
        now = context.sources.clock()
        reserve = context.settings.openmeteo_reserve
        max_age = context.settings.forecast_max_age_h * 3600
        for canyon_id in self.to_locate:
            located = store.located(canyon_id)
            if not self._attempt(
                "locate", lambda c=located: store.save_location(c.canyon_id, meteo.locate(c.latitude, c.longitude, reserve), context.sources.clock())
            ):
                break
        completed = 0
        # Read again: an archive dropped by the refresh is filled in the same run.
        for cell in [c for c in _cells_in_order(store, self.order) if not store.archive_complete(c, self.today_utc)]:
            point = store.representative(cell)
            if point is None:
                continue
            span = store.archive_range(cell, self.today_utc, now)
            if span and not self._attempt(
                "archiveFill", lambda c=cell, p=point, s=span: self._save(c, "A", p, lambda: meteo.archive(p, *s, reserve))
            ):
                break
            if not store.archive_complete(cell, self.today_utc):
                continue
            completed += 1
            age = store.forecast_age(cell, now)
            if (age is None or age >= max_age) and not self._attempt(
                "forecast", lambda c=cell, p=point: self._save(c, "F", p, lambda: meteo.forecast(p, reserve))
            ):
                break
        return completed

    def write_report(self) -> None:
        store, catalog = self.context.store, self.context.catalog
        cells = store.cells()
        self.context.report["weather"] = {
            **self.stats,
            "mismatches": self.stats["mismatches"][:20],
            "errors": self.stats["errors"][:20],
            "calls": round(self.context.meteo.calls, 1),
            "callsToday": round(store.calls_today(self.today_utc), 1),
            "cells": len(cells),
            "cellsComplete": sum(1 for cell in cells if store.archive_complete(cell, self.today_utc)),
            "canyonsLocated": sum(1 for c in catalog if (located := store.located(c)) is not None and located.cell),
        }


def _cells_in_order(store: W.WeatherStore, order: list[int]) -> list[str]:
    cells: list[str] = []
    seen: set[str] = set()
    for canyon_id in order:
        located = store.located(canyon_id)
        if located and located.cell and located.cell not in seen:
            seen.add(located.cell)
            cells.append(located.cell)
    return cells


# 3-4. Gauges and estimates


def _estimate_and_publish(context: _Context, journal: Journal | None, today_utc: date, publish: bool) -> dict[str, Any]:
    """Estimates every usable canyon and publishes the file (dated by the estimate time: its J0 is
    the day of that time in each canyon's zone). Returns the entries."""
    now = context.sources.clock()
    entries = _estimate(context, journal, today_utc, now)
    # Without the journal the file goes out without its live check (the app then hides it).
    live_check = None
    if journal is not None:
        try:
            live_check = journal.score(lambda canyon_id: context.reports.history(canyon_id, []), today_utc, now)
            context.report["journal"] = journal.summary(today_utc)
        except Exception as error:  # noqa: BLE001
            context.report["journalError"] = repr(error)[:300]
    context.report["liveCheck"] = live_check
    if entries and publish and not context.partial and context.arrived is not None:
        count, coverage = context.arrived
        work_dir = context.settings.data_dir / "predictions"
        CU.published(work_dir, today_utc, count)
        CU.log(work_dir, now, "full", coverage)
    if entries and publish:
        _publish(context.settings, context.runner, entries, live_check, now, context.report)
    return entries


@dataclass
class _GaugeValues:
    """The canyons whose weather is complete and what the rain gauges give for them."""

    ready: list[tuple[int, W.Located]]
    stations: dict[int, list]
    daily_rain: dict[str, dict[int, float]]
    automatic: dict[str, float]


def _gauge_values(context: _Context, today_utc: date) -> _GaugeValues:
    runner, store, report = context.runner, context.store, context.report
    ready: list[tuple[int, W.Located]] = []
    for canyon_id in sorted(context.catalog):
        located = store.located(canyon_id)
        if located and located.cell and located.elevation is not None and store.archive_complete(located.cell, today_utc):
            ready.append((canyon_id, located))
    stations = {canyon_id: runner.rain_stations(canyon_id) for canyon_id, _ in ready}
    codes = sorted({code for values in stations.values() for code, _ in values})
    tables = G.GaugeTables(context.settings.data_dir / "predictions" / "gauges", context.sources.open_url, clock=context.sources.clock)
    try:
        daily_rain, automatic = tables.rain_for(codes, today_utc, _local_day_rain(context))
    except Exception as error:  # noqa: BLE001 - the gauges are an input among others
        daily_rain, automatic = {}, {}
        report["gaugeError"] = repr(error)[:300]
    report["gauges"] = {
        "stations": len(codes), "withDailyRain": len(daily_rain),
        # The stations the features can read: with the daily file's last day (J-2).
        "withLastDay": sum(1 for days in daily_rain.values() if W.epoch_day(today_utc) - G.DAILY_LAST_DAY_LAG in days),
        "automatic": len(automatic),
        "saih": sum(1 for code in daily_rain if G.is_saih(code)),
        "networks": dict(Counter(code.split("_", 1)[0].lower() for code in daily_rain if "_" in code)),
        "downloads": tables.downloads, "notModified": tables.not_modified,
        # Files still without the day the features read (not published yet): checked again hourly.
        "incomplete": len(tables.incomplete), "incompleteFiles": tables.incomplete[:20], "errors": tables.errors[:20],
    }
    flow_gauges = context.gauges.by_provider() if context.gauges is not None else {}
    flows = context.gauges.with_day(W.epoch_day(today_utc) - 1) if context.gauges is not None else {}
    context.arrived = CU.measure(codes, daily_rain, automatic, flows, flow_gauges, today_utc)
    return _GaugeValues(ready, stations, daily_rain, automatic)


def _estimate(context: _Context, journal: Journal | None, today_utc: date, now: float,
              values: _GaugeValues | None = None) -> dict[str, Any]:
    runner, store, report = context.runner, context.store, context.report
    values = values or _gauge_values(context, today_utc)
    ready, stations, daily_rain, automatic = values.ready, values.stations, values.daily_rain, values.automatic
    grid = RP.recent_cells(context.reports.latest_grid(), today_utc + timedelta(days=1))
    entries: dict[str, Any] = {}
    failures = 0
    errors: list[dict[str, Any]] = []  # the first failures, for the report

    def failed(canyon_id: int, error: Exception) -> None:
        nonlocal failures
        failures += 1
        if len(errors) < 10:
            errors.append({"id": canyon_id, "error": repr(error)[:200]})

    for start in range(0, len(ready), ESTIMATE_BATCH):
        batch = []
        for canyon_id, located in ready[start:start + ESTIMATE_BATCH]:
            try:
                batch.append(_inputs(context, canyon_id, located, now, today_utc, grid, stations[canyon_id], daily_rain, automatic))
            except Exception as error:  # noqa: BLE001 - one canyon never stops the run
                failed(canyon_id, error)
        try:
            results = _run_models(context, [(inputs, today) for inputs, today, _ in batch])
        except Exception:  # noqa: BLE001
            results = []
            for inputs, today, _ in batch:
                try:
                    results.extend(_run_models(context, [(inputs, today)]))
                except Exception as error:  # noqa: BLE001
                    failed(inputs.canyon_id, error)
                    results.append(([], None, [], []))
        logged: list[Logged] = []
        shadow_logged: list[Logged] = []
        for (inputs, today, located), (estimates, basis, logged_of, shadow_of) in zip(batch, results):
            if estimates:
                entries[str(inputs.canyon_id)] = _entry(context, inputs, today, located, estimates, basis, now)
                logged.extend(logged_of)
                shadow_logged.extend(shadow_of)
        if journal is not None:
            try:
                journal.record(now, runner.version, logged, feature_names=runner.feature_names)
                if context.shadow is not None:
                    journal.record(now, context.shadow.version, shadow_logged, shadow=True)
            except Exception as error:  # noqa: BLE001 - the journal never stops the estimates
                report["journalError"] = repr(error)[:300]
    report["estimateFailures"] = failures
    report["estimateErrors"] = errors
    report["ready"] = len(ready)
    return entries


def _run_models(context: _Context, items: list[tuple[CanyonInputs, date]]) -> list[tuple[list, Any, list[Logged], list[Logged]]]:
    """For each canyon of [items]: its estimates and basis, the estimates to record with the feature
    values the published model read, and the shadow model's estimates on the same values."""
    runner, shadow = context.runner, context.shadow
    rows, bases = runner.feature_rows(items)
    matrix = runner.matrix(rows)
    decided = runner.decide_rows(rows, matrix)
    logged: list[list[Logged]] = [[] for _ in items]
    for index, (row, estimate) in enumerate(zip(rows, decided)):
        logged[row.item].append(Logged(items[row.item][0].canyon_id, estimate, matrix[index]))
    shadow_logged: list[list[Logged]] = [[] for _ in items]
    if shadow is not None and rows:
        state = context.report.setdefault("shadow", {"model": shadow.version})
        if "missingFeatures" not in state:
            state["missingFeatures"] = shadow.missing_features(rows)[:20]
        try:
            for row, estimate in zip(rows, shadow.decide_rows(rows)):
                shadow_logged[row.item].append(Logged(items[row.item][0].canyon_id, estimate))
        except Exception as error:  # noqa: BLE001 - the shadow never stops the published estimates
            state["error"] = repr(error)[:300]
    return list(zip(runner.group(rows, decided, len(items)), bases, logged, shadow_logged))


def _inputs(context: _Context, canyon_id: int, located: W.Located, now: float, today_utc: date, grid, rain_stations, daily_rain, automatic):
    runner = context.runner
    catalog_canyon = context.catalog[canyon_id]
    try:
        zone = ZoneInfo(located.timezone) if located.timezone else timezone.utc
    except Exception:  # noqa: BLE001
        zone = timezone.utc
    today = datetime.fromtimestamp(now, zone).date()
    lookup = runner.lookup_values(canyon_id, catalog_canyon.canyon)
    neighbors, aggregates = runner.neighbors(canyon_id)
    latitude, longitude = (float(part) for part in located.cell.split(","))
    inputs = CanyonInputs(
        canyon_id=canyon_id,
        canyon=catalog_canyon.canyon,
        weather=context.store.window(located, today),
        grid_latitude=latitude,
        grid_longitude=longitude,
        grid_elevation=located.elevation,
        static=runner.static_values(canyon_id),
        lookup=lookup,
        history=context.reports.history(canyon_id, runner.shipped_history(lookup)),
        neighbors=neighbors,
        cell_aggregates=aggregates,
        recent_cells=[c for c in grid if c[1] <= W.epoch_day(today)],
        rain_stations=rain_stations,
        rain_values={code: daily_rain[code] for code, _ in rain_stations if code in daily_rain},
        # Yesterday's automatic gauges are those of the UTC morning files.
        automatic_rain={code: automatic[code] for code, _ in rain_stations if code in automatic} if today == today_utc else {},
        river_gauge=_river_gauge(context, canyon_id),
    )
    return inputs, today, located


def _river_gauge(context: _Context, canyon_id: int) -> tuple | None:
    gauges = context.gauges
    link = gauges.link(canyon_id) if gauges is not None else None
    if link is None:
        return None
    station = context.runner.R.RG.Station.from_json(link["code"], gauges.stations[link["code"]])
    return link, station, gauges.log_flows(canyon_id)


def _entry(context: _Context, inputs: CanyonInputs, today: date, located: W.Located, estimates, basis, now: float) -> dict[str, Any]:
    forecast_age = context.store.forecast_age(located.cell, now)
    gauge = own_gauge = None
    if context.gauges is not None:
        today_utc = datetime.fromtimestamp(now, timezone.utc).date()
        gauge = context.gauges.published(inputs.canyon_id, today_utc, now, inputs.history)
        if gauge is not None and gauge["kind"] == RGS.NEIGHBOUR:
            own_gauge = context.gauges.published(inputs.canyon_id, today_utc, now, inputs.history, own_stream=True)
    return entry_of(
        target=context.catalog[inputs.canyon_id].target,
        timezone_name=located.timezone or "UTC",
        lookup_source=context.runner.lookup_source(inputs.canyon_id, inputs.canyon),
        forecast_at=now - forecast_age if forecast_age is not None else now,
        history=inputs.history,
        today=today,
        estimates=estimates,
        basis=basis,
        gauge=gauge,
        own_gauge=own_gauge,
    )


def entry_of(*, target, timezone_name: str, lookup_source: str, forecast_at: float, history, today: date, estimates, basis, gauge=None, own_gauge=None) -> dict[str, Any]:
    """One canyon of the published file (ServerCanyonPredictionDto in the app); ``gauge`` (the
    measured flow of its river, river_gauges.RiverGauges.published) only when there is one.
    ``own_gauge``: that of the canyon's stream when ``gauge`` is a neighbouring river, for the apps
    that do not show one."""
    past = [day for day, _ in history if day < W.epoch_day(today)]

    def published(e) -> list:
        return [e.date.isoformat(), e.horizon, [round(p, 4) for p in e.probabilities], e.rank, round(e.score, 4), round(e.high_threshold, 4)]

    entry = {
        "tz": timezone_name,
        "src": target[2],
        "lat": round(target[0], 6),
        "lon": round(target[1], 6),
        "lookup": lookup_source,
        "wx": int(forecast_at),
        "last": max(past) if past else None,
        "basis": {k: (round(v, 3) if isinstance(v, (int, float)) and math.isfinite(v) else None) for k, v in (basis or {}).items()},
        "days": [published(e) for e in estimates if e.horizon <= NEAR_HORIZON],
        # Apart: apps up to 3.7.1 would show these days as "the day after tomorrow".
        "later": [published(e) for e in estimates if e.horizon > NEAR_HORIZON],
    }
    if gauge is not None:
        entry[_gauge_field(gauge)] = gauge
    if own_gauge is not None:
        # In an old field, or again in "nearGauge" when no old app can credit its source: [gauge] stays.
        entry.setdefault(_gauge_field(own_gauge), own_gauge)
    return entry


# The sources app 3.6.0 can credit.
_SOURCES_OF_3_6 = {"hubeau", "saih", "bafu", "aca", "arpap", "lombardia", "arso", "guadalquivir", "hidrosur"}


def _gauge_field(gauge: dict[str, Any]) -> str:
    """The field of a canyon's gauge, by the apps able to show it rightly: apps up to 3.4.12 read
    "gauge" and credit Hub'Eau, apps up to 3.5.x also "riverGauge" and credit SAIH Ebro or Hub'Eau,
    3.6.0 also "flowGauge" and takes any gauge for one of the canyon's own river. A neighbouring
    river or a later source goes under "nearGauge", which they ignore."""
    source = gauge.get("source", "hubeau")
    if gauge.get("kind") == RGS.NEIGHBOUR or source not in _SOURCES_OF_3_6:
        return "nearGauge"
    return "gauge" if source == "hubeau" else "riverGauge" if source == "saih" else "flowGauge"


# 5. Publication


def _publish(settings: Settings, runner: ModelRunner, entries: dict[str, Any], live_check: dict | None, now: float, report: dict) -> None:
    _publish_bytes(settings, payload_bytes(runner, entries, live_check, now), now, report)


def _publish_bytes(settings: Settings, data: bytes, now: float, report: dict) -> None:
    published = _publish_file(settings, "predictions", SCHEMA, data, now)
    report.update({"published": True, "file": published["path"], "size": published["size"]})
    report["publications"] = report.get("publications", 0) + 1


def _publish_file(settings: Settings, name: str, schema: int, data: bytes, now: float) -> dict[str, Any]:
    """Publishes a gzipped JSON as the manifest's entry [name]."""
    with tempfile.TemporaryDirectory(prefix="dc-predictions-", dir=settings.data_dir) as tmp:
        source = Path(tmp) / f"{name}.json.gz"
        source.write_bytes(data)
        with publication_lock(settings.lock_path):
            published = publish_file(settings.v1_dir, source, ".json.gz")
            state = manifest.load_state(settings)
            state[name] = {
                "schemaVersion": schema,
                "dataVersion": iso_utc(now),
                "path": published["path"],
                "sha256": published["sha256"],
                "size": published["size"],
            }
            manifest.publish(settings, state)
            prune_files(settings.v1_dir, manifest.referenced_files(state))
    return published


def payload_bytes(runner: ModelRunner, entries: dict[str, Any], live_check: dict | None, now: float) -> bytes:
    """The published file (ServerPredictionsDto in the app), gzipped."""
    payload = {
        "schema": SCHEMA,
        "generatedAt": iso_utc(now),
        "computedAt": int(now),
        "modelVersion": runner.version,
        "policy": runner.policy.upper(),
        "ordinalCutpoints": runner.ordinal_cutpoints,
        "liveCheck": live_check,
        "canyons": entries,
    }
    return _gzipped(payload)


def _payload_bytes(published: dict[str, Any], canyons: dict[str, Any], now: float) -> bytes:
    """[published] with [canyons]: its computedAt, model and live check kept."""
    return _gzipped({**published, "generatedAt": iso_utc(now), "canyons": canyons})


def _gzipped(payload: dict[str, Any]) -> bytes:
    text = json.dumps(payload, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
    return gzip.compress(text.encode("utf-8"), compresslevel=9, mtime=0)
