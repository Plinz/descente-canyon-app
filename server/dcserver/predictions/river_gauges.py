"""Discharge of the river gauges linked to canyons: Hub'Eau hydrometry (France, open licence) and
SAIH Ebro (Confederación Hidrográfica del Ebro, Spain, Open Data API with a key).

``modele_statistique/river_gauges.json`` (``scripts/debit_model/export_river_gauges.py``) lists the
gauges, their climatology and last months of flow and, per canyon, the link and the gauge flow on
its report days, up to the gauge's ``seriesEnd``. A gauge's ``provider`` is ``hubeau`` when not
given. Every full run reads from Hub'Eau, in batches of [BATCH] gauges:

* the daily means (``QmnJ``) from the last day kept (``seriesEnd`` the first time) to yesterday;
* the real-time observations (every 5 to 15 minutes, about half an hour late) since yesterday 0 h UTC,
  or the last 25 hours when that is longer: the latest value, shown in the app with its change over
  24 hours, and yesterday's mean over the UTC day while its QmnJ is not published yet (QmnJ is that
  mean; often only the next morning).

A batch answering more rows than a page holds is read page after page (Hub'Eau's cursor).

and, with ``DC_SAIH_API_KEY``, from SAIH Ebro (quarter-hour values of the gauges' ``signal``, at most
5 calls a minute, the last 365 days, times in Spanish local time):

* the latest values (one call), and the 24 hours before the run (one call) for the change over 24 hours;
* the daily mean of each local day missing since the latest ``seriesEnd`` (one call a day, the latest days first,
  at most [SAIH_DAYS_PER_RUN] a run): what the site's daily statistics give, the mean of the day's
  quarter hours.

The values are kept in ``predictions/river-gauges.sqlite3``. A gauge Hub'Eau does not answer for
simply has no recent value: its features are missing, as when the model learned without them.
"""
from __future__ import annotations

import json
import math
import sqlite3
import urllib.parse
from collections import defaultdict
from dataclasses import dataclass
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Callable
from zoneinfo import ZoneInfo

API = "https://hubeau.eaufrance.fr/api/v2/hydrometrie"
SAIH_API = "https://www.saihebro.com/datos/apiopendata"
SAIH_ZONE = ZoneInfo("Europe/Madrid")
# The Open Data API answers 5 calls a minute and up to 100 signals a call; it keeps 365 days.
SAIH_CALL_GAP_S = 13.0
SAIH_SIGNALS_PER_CALL = 100
SAIH_KEPT_DAYS = 364
SAIH_DAYS_PER_RUN = 6
ASSET = Path("modele_statistique/river_gauges.json")
BATCH = 20
PAGE_SIZE = 20000
# Pages read at most for one batch (a batch of real-time observations is about one page).
MAX_PAGES = 5
# The latest value and the one 24 hours before it (the latest being up to an hour late).
REALTIME_HOURS = 25
# Yesterday's mean from the real-time observations needs most of the day (96 quarter-hours).
MIN_DAY_OBSERVATIONS = 72
# Daily means already kept are read again over this many days (provisional values get corrected).
REREAD_DAYS = 7
MIN_FLOW_M3S = 0.001


def epoch_day(day: date) -> int:
    return (day - date(1970, 1, 1)).days


def log_flow(q_m3s: float) -> float:
    return math.log(max(q_m3s, MIN_FLOW_M3S))


@dataclass
class Latest:
    at: int  # epoch second of the observation
    q_m3s: float
    q_24h_before: float | None


class RiverGauges:
    """The asset and the measured values (sqlite), read and written by the predictions job."""

    def __init__(self, repo: Path, path: Path) -> None:
        asset = repo / ASSET
        payload = json.loads(asset.read_text(encoding="utf-8")) if asset.exists() else {"stations": {}, "canyons": {}}
        self.stations: dict[str, dict] = payload["stations"]
        self.canyons: dict[str, dict] = payload["canyons"]
        path.parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(path)
        self.db.executescript(
            """
            CREATE TABLE IF NOT EXISTS daily (code TEXT NOT NULL, day INTEGER NOT NULL, q REAL NOT NULL, source TEXT NOT NULL,
                                              PRIMARY KEY (code, day));
            CREATE TABLE IF NOT EXISTS latest (code TEXT PRIMARY KEY, at INTEGER NOT NULL, q REAL NOT NULL, q_before REAL);
            CREATE TABLE IF NOT EXISTS read_days (provider TEXT NOT NULL, day INTEGER NOT NULL, PRIMARY KEY (provider, day));
            """
        )

    def close(self) -> None:
        self.db.close()

    def link(self, canyon_id: int) -> dict | None:
        return self.canyons.get(str(canyon_id))

    # Refresh

    def refresh(self, fetch_json: Callable[[str, dict], Any], now: float, saih_key: str | None = None,
                sleep: Callable[[float], None] = lambda _: None) -> dict[str, Any]:
        """Reads Hub'Eau for every Hub'Eau gauge of the asset, SAIH Ebro for the others (with its key).
        Returns the report of the run."""
        today = datetime.fromtimestamp(now, timezone.utc).date()
        yesterday = epoch_day(today) - 1
        hubeau = {code: station for code, station in self.stations.items() if station.get("provider", "hubeau") == "hubeau"}
        report: dict[str, Any] = {"gauges": len(hubeau), "calls": 0, "errors": [], "truncated": 0}
        last_kept = dict(self.db.execute("SELECT code, MAX(day) FROM daily WHERE source = 'QmnJ' GROUP BY code"))
        starts: dict[str, int] = {}
        for code, station in hubeau.items():
            kept = last_kept.get(code)
            series_end = epoch_day(date.fromisoformat(station["seriesEnd"]))
            starts[code] = (kept - REREAD_DAYS) if kept is not None else series_end - REREAD_DAYS
        codes = sorted(hubeau, key=lambda c: (starts[c], c))
        for index in range(0, len(codes), BATCH):
            batch = codes[index:index + BATCH]
            first = min(starts[c] for c in batch)
            if first <= yesterday:
                self._daily(fetch_json, batch, first, report)
            self._realtime(fetch_json, batch, now, report)
        self.db.commit()
        report["withYesterday"] = self.db.execute(
            "SELECT COUNT(DISTINCT code) FROM daily WHERE day = ? AND source IN ('QmnJ', 'TR')", (yesterday,)).fetchone()[0]
        report["fromRealtime"] = self.db.execute("SELECT COUNT(*) FROM daily WHERE day = ? AND source = 'TR'", (yesterday,)).fetchone()[0]
        report["latest"] = self.db.execute("SELECT COUNT(*) FROM latest WHERE at >= ?", (int(now) - 6 * 3600,)).fetchone()[0]
        report["errors"] = report["errors"][:10]
        report["saih"] = self._saih(fetch_json, saih_key, now, sleep)
        self.db.commit()
        return report

    def _get(self, fetch_json, path: str, params: dict, report: dict) -> list[dict] | None:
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

    def _daily(self, fetch_json, codes: list[str], first_day: int, report: dict) -> None:
        start = date(1970, 1, 1) + timedelta(days=first_day)
        rows = self._get(fetch_json, "obs_elab", {
            "code_entite": ",".join(codes), "grandeur_hydro_elab": "QmnJ", "date_debut_obs_elab": start.isoformat(),
            "fields": "code_site,code_station,date_obs_elab,resultat_obs_elab", "size": PAGE_SIZE,
        }, report)
        for code, day, litres in _site_values(rows or [], "date_obs_elab", "resultat_obs_elab"):
            self.db.execute("INSERT OR REPLACE INTO daily VALUES (?, ?, ?, 'QmnJ')", (code, epoch_day(day.date()), litres / 1000.0))

    def _realtime(self, fetch_json, codes: list[str], now: float, report: dict) -> None:
        today = datetime.fromtimestamp(now, timezone.utc).date()
        since = min(
            datetime.combine(today - timedelta(days=1), datetime.min.time(), timezone.utc),
            datetime.fromtimestamp(now - REALTIME_HOURS * 3600, timezone.utc).replace(minute=0, second=0, microsecond=0),
        )
        rows = self._get(fetch_json, "observations_tr", {
            "code_entite": ",".join(codes), "grandeur_hydro": "Q", "date_debut_obs": since.strftime("%Y-%m-%dT%H:%M:%SZ"),
            "fields": "code_site,code_station,date_obs,resultat_obs", "size": PAGE_SIZE,
        }, report)
        by_code: dict[str, list[tuple[datetime, float]]] = defaultdict(list)
        for code, moment, litres in _site_values(rows or [], "date_obs", "resultat_obs"):
            by_code[code].append((moment, litres / 1000.0))
        yesterday = today - timedelta(days=1)
        for code, values in by_code.items():
            values.sort()
            at, q = values[-1]
            before = [v for t, v in values if t <= at - timedelta(hours=24)]
            self.db.execute("INSERT OR REPLACE INTO latest VALUES (?, ?, ?, ?)", (code, int(at.timestamp()), q, before[-1] if before else None))
            day_values = [v for t, v in values if t.date() == yesterday]
            if len(day_values) >= MIN_DAY_OBSERVATIONS:
                # Kept until the published QmnJ replaces it; a later run with more of the day updates it.
                self.db.execute(
                    "INSERT INTO daily VALUES (?, ?, ?, 'TR') ON CONFLICT(code, day) DO UPDATE SET q = excluded.q WHERE daily.source = 'TR'",
                    (code, epoch_day(yesterday), sum(day_values) / len(day_values)),
                )

    # SAIH Ebro

    def _saih(self, fetch_json, key: str | None, now: float, sleep: Callable[[float], None]) -> dict[str, Any]:
        """Latest values, values 24 hours before and missing daily means of the SAIH Ebro gauges."""
        stations = {code: s for code, s in self.stations.items() if s.get("provider") == "saih" and s.get("signal")}
        report: dict[str, Any] = {"gauges": len(stations), "calls": 0, "errors": []}
        if not stations:
            return report
        if not key:
            report["errors"].append("no DC_SAIH_API_KEY")
            return report
        code_of = {s["signal"]: code for code, s in stations.items()}
        signals = sorted(code_of)
        calls = 0

        def get(params: dict) -> list[dict] | None:
            """The values answered for every signal (in batches of 100), None when a call fails."""
            nonlocal calls
            rows: list[dict] = []
            for index in range(0, len(signals), SAIH_SIGNALS_PER_CALL):
                if calls:
                    sleep(SAIH_CALL_GAP_S)
                calls += 1
                try:
                    payload = fetch_json(SAIH_API, {"senal": ",".join(signals[index:index + SAIH_SIGNALS_PER_CALL]), **params, "apikey": key})
                except Exception as error:  # noqa: BLE001 - one call never stops the others
                    report["errors"].append(repr(error).replace(key, "<key>")[:200])
                    return None
                # A list for the latest values, {"info", "senales"} for a period.
                rows += (payload.get("senales") or []) if isinstance(payload, dict) else (payload or [])
            return rows

        local_now = datetime.fromtimestamp(now, SAIH_ZONE)
        latest = get({})
        if latest is not None:
            values = _saih_values(latest, code_of)
            # The 24 hours before the run, for the value 24 hours before the latest one.
            start = (local_now - timedelta(hours=25)).replace(minute=0, second=0, microsecond=0)
            window = get({"inicio": start.strftime("%Y-%m-%dT%H:%M:%S")})
            before = _saih_values(window or [], code_of)
            for code, series in values.items():
                at, q = series[-1]
                earlier = [v for t, v in before.get(code, []) if t <= at - 24 * 3600]
                self.db.execute("INSERT OR REPLACE INTO latest VALUES (?, ?, ?, ?)", (code, at, q, earlier[-1] if earlier else None))
            report["latest"] = len(values)
        # Daily means of the local days not read yet, the latest first, after the asset's series (the
        # latest seriesEnd: a gauge whose series stops earlier had no values to give for those days).
        yesterday = epoch_day(local_now.date()) - 1
        series_end = max(epoch_day(date.fromisoformat(s["seriesEnd"])) for s in stations.values())
        read = {day for (day,) in self.db.execute("SELECT day FROM read_days WHERE provider = 'saih'")}
        missing = [d for d in range(yesterday, max(series_end, yesterday - SAIH_KEPT_DAYS), -1) if d not in read]
        for day in missing[:SAIH_DAYS_PER_RUN]:
            first = datetime.combine(date(1970, 1, 1) + timedelta(days=day), datetime.min.time())
            rows = get({"inicio": first.strftime("%Y-%m-%dT%H:%M:%S")})
            if rows is None:
                break
            for code, series in _saih_values(rows, code_of).items():
                day_values = [v for t, v in series if epoch_day(datetime.fromtimestamp(t, SAIH_ZONE).date()) == day]
                if len(day_values) >= MIN_DAY_OBSERVATIONS:
                    self.db.execute("INSERT OR REPLACE INTO daily VALUES (?, ?, ?, 'SAIH')", (code, day, sum(day_values) / len(day_values)))
            self.db.execute("INSERT OR IGNORE INTO read_days VALUES ('saih', ?)", (day,))
            report.setdefault("days", []).append((date(1970, 1, 1) + timedelta(days=day)).isoformat())
        report["missingDays"] = max(0, len(missing) - len(report.get("days", [])))
        report["calls"] = calls
        report["errors"] = report["errors"][:5]
        return report

    # Reading

    def log_flows(self, canyon_id: int) -> dict[int, float]:
        """Log daily flow of the canyon's gauge: the shipped report days, then the days measured here."""
        link = self.link(canyon_id)
        if link is None:
            return {}
        values = {int(day): float(value) for day, value in link.get("flows", {}).items()}
        station = self.stations.get(link["code"], {})
        start = station.get("recentStart")
        for offset, value in enumerate(station.get("recent") or []):
            if start is not None and value is not None:
                values[int(start) + offset] = float(value)
        for day, q in self.db.execute("SELECT day, q FROM daily WHERE code = ?", (link["code"],)):
            values[int(day)] = log_flow(q)
        return values

    def latest(self, code: str) -> Latest | None:
        row = self.db.execute("SELECT at, q, q_before FROM latest WHERE code = ?", (code,)).fetchone()
        return Latest(int(row[0]), float(row[1]), None if row[2] is None else float(row[2])) if row else None

    def daily_m3s(self, code: str, day: int) -> float | None:
        row = self.db.execute("SELECT q FROM daily WHERE code = ? AND day = ?", (code, day)).fetchone()
        return float(row[0]) if row else None

    def published(self, canyon_id: int, today_utc: date, now: float) -> dict[str, Any] | None:
        """What the app shows for the canyon (``gauge`` of its entry), None when not shown."""
        link = self.link(canyon_id)
        if link is None or not link.get("show"):
            return None
        code = link["code"]
        station = self.stations[code]
        latest = self.latest(code)
        # A value older than a day is not "measured now".
        if latest is not None and latest.at < now - 24 * 3600:
            latest = None
        yesterday = self.daily_m3s(code, epoch_day(today_utc) - 1)
        if latest is None and yesterday is None:
            return None
        return {
            "code": code,
            "source": station.get("provider", "hubeau"),
            "name": station["label"],
            "river": station["river"],
            "kind": link["kind"],
            "km": link.get("pathKm") if link["kind"] == "downstream" else None,
            "areaRatio": round(link["gaugeAreaKm2"] / link["areaKm2"], 2),
            "q": None if latest is None else round(latest.q_m3s, 3),
            "at": None if latest is None else latest.at,
            "q24h": None if latest is None or latest.q_24h_before is None else round(latest.q_24h_before, 3),
            "qYesterday": None if yesterday is None else round(yesterday, 3),
            "ranges": link.get("ranges") or {},
        }


def _saih_values(rows: list[dict], code_of: dict[str, str]) -> dict[str, list[tuple[int, float]]]:
    """(epoch second, m³/s) of each gauge in time order, from SAIH rows (local times)."""
    out: dict[str, list[tuple[int, float]]] = defaultdict(list)
    for row in rows:
        code, value, stamp = code_of.get(row.get("senal")), row.get("valor"), row.get("fecha")
        if code is None or value is None or not stamp:
            continue
        try:
            moment = datetime.strptime(stamp, "%Y-%m-%d %H:%M:%S").replace(tzinfo=SAIH_ZONE)
            q = float(value)
        except ValueError:
            continue
        if math.isfinite(q) and q >= 0:
            out[code].append((int(moment.timestamp()), q))
    for series in out.values():
        series.sort()
    return out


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
