"""Rain of the ARPA Piemonte rain gauges near the Italian canyons (open data, no key).

The model reads them with the other gauges (``ARPAP_PIE-<istat>-<progr>`` codes of the runtime
lookups, Italian canyons only): the rain of each local day (Rome time). ``modele_statistique/arpap_rain.json``
(``scripts/debit_model/export_saih_rain.py``) lists the gauges, their real-time ``stationCode`` and
their last days up to ``seriesEnd``. Each run reads:

* the real-time feed (``/api_realtime/data_pie``: hourly values of the last 3 days, [REALTIME_PAGE]
  rows a page, 3 pages): the sum of ``cum_rain_1h`` of the hours of each local day (an hour stamped
  01:00 holds the rain of 00:00-01:00), kept when [MIN_HOURS] hours at least are there;
* the validated daily rain (``/meteoidro/dati_giornalieri_meteo``, ``ptot``, about 4 days late) of
  every point since the day after the asset's series, at most [KEPT_DAYS] days back: it replaces
  the real-time sums.

The values are kept in ``predictions/arpap-rain.sqlite3``, over the days the features read; extreme
days are read under the rule of ``rain_limits.py``.
"""
from __future__ import annotations

import json
import sqlite3
import urllib.parse
from collections import defaultdict
from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Any, Callable
from zoneinfo import ZoneInfo

from .days import day_of, epoch_day
from .rain_limits import MAX_DAY_MM, confirmed

ASSET = Path("modele_statistique/arpap_rain.json")
PREFIX = "ARPAP_"
REALTIME_API = "https://utility.arpa.piemonte.it/api_realtime/data_pie"
DAILY_API = "https://utility.arpa.piemonte.it/meteoidro/dati_giornalieri_meteo/"
ZONE = ZoneInfo("Europe/Rome")
REALTIME_PAGE = 10000
DAILY_PAGE = 5000
MAX_PAGES = 10
# The features read the 30 days before J-2 (meteofrance.features_v2): kept with a margin.
KEPT_DAYS = 40
MIN_HOURS = 22
REALTIME = "RT"
VALIDATED = "PTOT"

FetchJson = Callable[[str, dict], Any]


def is_arpap(code: str) -> bool:
    return code.startswith(PREFIX)


class ArpapRain:
    def __init__(self, repo: Path, path: Path) -> None:
        asset = repo / ASSET
        payload = json.loads(asset.read_text(encoding="utf-8")) if asset.exists() else {"stations": {}}
        self.stations: dict[str, dict] = payload["stations"]
        path.parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(path)
        self.db.execute(
            "CREATE TABLE IF NOT EXISTS rain (code TEXT NOT NULL, day INTEGER NOT NULL, mm REAL NOT NULL, source TEXT NOT NULL,"
            " PRIMARY KEY (code, day))")

    def close(self) -> None:
        self.db.close()

    def refresh(self, fetch_json: FetchJson, now: float) -> dict[str, Any]:
        report: dict[str, Any] = {"gauges": len(self.stations), "calls": 0, "errors": []}
        if not self.stations:
            return report
        today = epoch_day(datetime.fromtimestamp(now, ZONE).date())
        self._realtime(fetch_json, today, report)
        self._validated(fetch_json, today, report)
        self.db.execute("DELETE FROM rain WHERE day < ?", (today - 1 - KEPT_DAYS,))
        self.db.commit()
        report["withYesterday"] = self.db.execute("SELECT COUNT(*) FROM rain WHERE day = ?", (today - 1,)).fetchone()[0]
        report["errors"] = report["errors"][:5]
        return report

    def _pages(self, fetch_json: FetchJson, url: str, params: dict, report: dict) -> list[dict] | None:
        """Every row of a paged answer (``data``/``total_pages`` of the real-time API, ``results``/
        ``next`` of the historic one); None when the first page fails."""
        rows: list[dict] = []
        for page in range(1, MAX_PAGES + 1):
            report["calls"] += 1
            try:
                payload = fetch_json(url, {**params, "page": page})
            except Exception as error:  # noqa: BLE001 - the rain gauges are an input among others
                report["errors"].append(f"{url.rsplit('/', 2)[-2]}: {error!r}"[:200])
                return rows or None
            rows += payload.get("data") or payload.get("results") or []
            last = payload.get("total_pages")
            if (page >= last) if last is not None else not payload.get("next"):
                break
        return rows

    def _realtime(self, fetch_json: FetchJson, today: int, report: dict) -> None:
        code_of = {s["stationCode"]: code for code, s in self.stations.items() if s.get("stationCode")}
        rows = self._pages(fetch_json, REALTIME_API, {"page_size": REALTIME_PAGE}, report)
        hours: dict[tuple[str, int], list[float]] = defaultdict(list)
        for row in rows or []:
            code, mm, stamp = code_of.get(row.get("station_code")), row.get("cum_rain_1h"), row.get("date")
            if code is None or mm is None or not stamp:
                continue
            # The hour ending at the stamp belongs to the local day it started in.
            start = datetime.fromisoformat(stamp).astimezone(ZONE) - timedelta(hours=1)
            hours[(code, epoch_day(start.date()))].append(float(mm))
        kept = 0
        for (code, day), values in hours.items():
            if day < today and len(values) >= MIN_HOURS and sum(values) <= MAX_DAY_MM:
                self.db.execute(
                    "INSERT INTO rain VALUES (?, ?, ?, ?) ON CONFLICT(code, day) DO UPDATE SET mm = excluded.mm WHERE rain.source = excluded.source",
                    (code, day, round(sum(values), 1), REALTIME))
                kept += 1
        report["realtimeDays"] = kept

    def _validated(self, fetch_json: FetchJson, today: int, report: dict) -> None:
        series_end = max(epoch_day(date.fromisoformat(s["seriesEnd"])) for s in self.stations.values())
        first = max(series_end + 1, today - 1 - KEPT_DAYS)
        rows = self._pages(fetch_json, DAILY_API, {"data_min": day_of(first).isoformat(), "page_size": DAILY_PAGE}, report)
        kept = 0
        for row in rows or []:
            point = urllib.parse.urlsplit(row.get("fk_id_punto_misura_meteo") or "").path.rstrip("/").rsplit("/", 1)[-1]
            code, mm = PREFIX + point, row.get("ptot")
            if code not in self.stations or mm is None or not row.get("data") or float(mm) > MAX_DAY_MM:
                continue
            self.db.execute("INSERT OR REPLACE INTO rain VALUES (?, ?, ?, ?)",
                            (code, epoch_day(date.fromisoformat(row["data"])), float(mm), VALIDATED))
            kept += 1
        report["validatedDays"] = kept

    def daily(self, codes: list[str]) -> dict[str, dict[int, float]]:
        """Rain by local epoch day of the gauges [codes]: the asset's last days, then the days read here."""
        out: dict[str, dict[int, float]] = {}
        for code in codes:
            if code not in self.stations:
                continue
            values = confirmed(self.stations, code, self._values(code), self._values)
            if values:
                out[code] = values
        return out

    def _values(self, code: str) -> dict[int, float]:
        station = self.stations[code]
        values: dict[int, float] = {}
        start = station.get("recentStart")
        for offset, mm in enumerate(station.get("recent") or []):
            if start is not None and mm is not None:
                values[int(start) + offset] = float(mm)
        for day, mm in self.db.execute("SELECT day, mm FROM rain WHERE code = ?", (code,)):
            values[int(day)] = float(mm)
        return values
