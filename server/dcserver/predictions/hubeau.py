"""Hub'Eau hydrometry (France, open licence): the river gauges of ``river_gauges.json`` without a
``provider``.

Every run reads, in batches of [BATCH] gauges:

* the daily means (``QmnJ``) from the last day kept (``seriesEnd`` the first time) to yesterday;
* the real-time observations (every 5 to 15 minutes, about half an hour late) since yesterday 0 h UTC,
  or the last 25 hours when that is longer: the latest value, shown in the app with its change over
  24 hours, and yesterday's mean over the UTC day while its QmnJ is not published yet (QmnJ is that
  mean; often only the next morning).

A batch answering more rows than a page holds is read page after page (Hub'Eau's cursor).
"""
from __future__ import annotations

import urllib.parse
from collections import defaultdict
from datetime import datetime, timedelta, timezone
from typing import TYPE_CHECKING, Any, Callable

from .days import day_of, epoch_day

if TYPE_CHECKING:
    from .river_gauges import RiverGauges

PROVIDER = "hubeau"
API = "https://hubeau.eaufrance.fr/api/v2/hydrometrie"
BATCH = 20
PAGE_SIZE = 20000
# Pages read at most for one batch (a batch of real-time observations is about one page).
MAX_PAGES = 5
# The latest value and the one 24 hours before it (the latest being up to an hour late).
REALTIME_HOURS = 25
# The hourly reading of the latest values: gauges per call, and how far back the latest one is looked for.
LATEST_BATCH = 100
LATEST_HOURS = 3
# Yesterday's mean from the real-time observations needs most of the day (96 quarter-hours).
MIN_DAY_OBSERVATIONS = 72

FetchJson = Callable[[str, dict], Any]


def refresh(store: RiverGauges, fetch_json: FetchJson, now: float) -> dict[str, Any]:
    today = datetime.fromtimestamp(now, timezone.utc).date()
    yesterday = epoch_day(today) - 1
    stations = store.stations_of(PROVIDER)
    report: dict[str, Any] = {"gauges": len(stations), "calls": 0, "errors": [], "truncated": 0}
    starts = store.start_days(stations, "QmnJ")
    codes = sorted(stations, key=lambda c: (starts[c], c))
    for index in range(0, len(codes), BATCH):
        batch = codes[index:index + BATCH]
        first = min(starts[c] for c in batch)
        if first <= yesterday:
            _daily(store, fetch_json, batch, first, report)
        _realtime(store, fetch_json, batch, now, report)
    report["withYesterday"] = store.with_value(yesterday, "QmnJ", "TR")
    report["fromRealtime"] = store.with_value(yesterday, "TR")
    report["latest"] = store.db.execute("SELECT COUNT(*) FROM latest WHERE at >= ?", (int(now) - 6 * 3600,)).fetchone()[0]
    report["errors"] = report["errors"][:10]
    return report


def refresh_latest(store: RiverGauges, fetch_json: FetchJson, now: float) -> dict[str, Any]:
    """The latest value of every gauge and the one 24 hours before it, nothing else: two short windows
    for [LATEST_BATCH] gauges at a time (``live_rivers.py``)."""
    codes = sorted(store.stations_of(PROVIDER))
    report: dict[str, Any] = {"gauges": len(codes), "calls": 0, "errors": [], "truncated": 0, "latest": 0}
    for index in range(0, len(codes), LATEST_BATCH):
        batch = codes[index:index + LATEST_BATCH]
        recent = _observations(fetch_json, batch, now - LATEST_HOURS * 3600, None, report)
        before = _observations(fetch_json, batch, now - (LATEST_HOURS + 25) * 3600, now - 24 * 3600, report)
        for code, values in recent.items():
            at, q = values[-1]
            earlier = [v for t, v in before.get(code, []) if t <= at - timedelta(hours=24)]
            store.put_latest(code, int(at.timestamp()), q, earlier[-1] if earlier else None)
            report["latest"] += 1
    report["errors"] = report["errors"][:10]
    return report


def _get(fetch_json: FetchJson, path: str, params: dict, report: dict) -> list[dict] | None:
    """Every row of the query, page after page; None when its first page fails (the rows already
    read when a later page fails, counted as truncated)."""
    rows: list[dict] = []
    cursor = None
    for _ in range(MAX_PAGES):
        report["calls"] += 1
        try:
            payload = fetch_json(f"{API}/{path}", params if cursor is None else {**params, "cursor": cursor})
        except Exception as error:  # noqa: BLE001 - one batch never stops the others
            report["errors"].append(f"{path}: {error!r}"[:200])
            if not rows:
                return None
            break
        page = payload.get("data") or []
        rows += page
        cursor = _cursor_of(payload.get("next"))
        if not page or cursor is None or len(rows) >= (payload.get("count") or 0):
            return rows
    report["truncated"] += 1
    return rows


def _daily(store: RiverGauges, fetch_json: FetchJson, codes: list[str], first_day: int, report: dict) -> None:
    rows = _get(fetch_json, "obs_elab", {
        "code_entite": ",".join(codes), "grandeur_hydro_elab": "QmnJ", "date_debut_obs_elab": day_of(first_day).isoformat(),
        "fields": "code_site,code_station,date_obs_elab,resultat_obs_elab", "size": PAGE_SIZE,
    }, report)
    for code, day, litres in _site_values(rows or [], "date_obs_elab", "resultat_obs_elab"):
        store.put_daily(code, epoch_day(day.date()), litres / 1000.0, "QmnJ")


def _realtime(store: RiverGauges, fetch_json: FetchJson, codes: list[str], now: float, report: dict) -> None:
    today = datetime.fromtimestamp(now, timezone.utc).date()
    since = min(
        datetime.combine(today - timedelta(days=1), datetime.min.time(), timezone.utc),
        datetime.fromtimestamp(now - REALTIME_HOURS * 3600, timezone.utc).replace(minute=0, second=0, microsecond=0),
    )
    yesterday = today - timedelta(days=1)
    for code, values in _observations(fetch_json, codes, since.timestamp(), None, report).items():
        at, q = values[-1]
        before = [v for t, v in values if t <= at - timedelta(hours=24)]
        store.put_latest(code, int(at.timestamp()), q, before[-1] if before else None)
        day_values = [v for t, v in values if t.date() == yesterday]
        if len(day_values) >= MIN_DAY_OBSERVATIONS:
            store.put_provisional_daily(code, epoch_day(yesterday), sum(day_values) / len(day_values), "TR")


def _observations(fetch_json: FetchJson, codes: list[str], since: float, until: float | None, report: dict) -> dict[str, list[tuple[datetime, float]]]:
    """(time, m³/s) of each gauge between two moments, in time order."""
    def stamp(moment: float) -> str:
        return datetime.fromtimestamp(moment, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    rows = _get(fetch_json, "observations_tr", {
        "code_entite": ",".join(codes), "grandeur_hydro": "Q", "date_debut_obs": stamp(since),
        **({} if until is None else {"date_fin_obs": stamp(until)}),
        "fields": "code_site,code_station,date_obs,resultat_obs", "size": PAGE_SIZE,
    }, report)
    by_code: dict[str, list[tuple[datetime, float]]] = defaultdict(list)
    for code, moment, litres in _site_values(rows or [], "date_obs", "resultat_obs"):
        by_code[code].append((moment, litres / 1000.0))
    for values in by_code.values():
        values.sort()
    return by_code


def _cursor_of(next_url: str | None) -> str | None:
    """The cursor of Hub'Eau's next page link (None on the last page)."""
    if not next_url:
        return None
    values = urllib.parse.parse_qs(urllib.parse.urlsplit(next_url).query).get("cursor")
    return values[0] if values else None


def _site_values(rows: list[dict], date_key: str, value_key: str):
    """(site code, datetime, litres per second) of the site rows, else of one station per site
    (Hub'Eau repeats a site's values under each of its stations)."""
    by_site: dict[str, dict[str | None, list[tuple[datetime, float]]]] = defaultdict(lambda: defaultdict(list))
    for row in rows:
        value = row.get(value_key)
        stamp = row.get(date_key)
        if value is None or stamp is None or row.get("code_site") is None:
            continue
        moment = datetime.fromisoformat(stamp.replace("Z", "+00:00"))
        if moment.tzinfo is None:
            moment = moment.replace(tzinfo=timezone.utc)
        by_site[row["code_site"]][row.get("code_station")].append((moment, float(value)))
    for site, stations in by_site.items():
        chosen = stations.get(None) or stations[sorted(k for k in stations if k is not None)[0]]
        for moment, value in chosen:
            yield site, moment, value
