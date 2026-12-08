"""Rain of the SAIH Ebro rain gauges near the canyons (Spain, Open Data API with ``DC_SAIH_API_KEY``).

The model reads them with the Météo-France and MeteoSwiss gauges (``SAIH_<station>`` codes of the
runtime lookups): the rain of each local day (Madrid time), as the site's daily statistics give it,
the quarter-hour cumulative value of the day (``PACUM``, back to 0 after midnight) stamped 00:00 the
next day. ``modele_statistique/saih_rain.json`` (``scripts/debit_model/export_rain_networks.py``) lists
the gauges, their Open Data ``signal`` and their last days up to ``seriesEnd``; each run reads the
local days missing after it, the latest first, at most [DAYS_PER_RUN] a run (one call per 100 gauges
and per day, ``inicio`` 00:15 so that the answer ends with 00:00 the next day). A day with fewer
than [MIN_QUARTERS] quarter hours of a gauge, or above [MAX_DAY_MM] (a sensor fault, left out of
the training too), leaves that gauge without a value that day. A day whose answer does not reach
00:00 the next day yet (the API a little late) is kept but read again at the next run.

The values are kept in ``predictions/saih-rain.sqlite3``, over the days the features read.
"""
from __future__ import annotations

import json
import sqlite3
from datetime import datetime, timedelta
from pathlib import Path
from typing import Any

from . import saih as SAIH
from .rain_limits import MAX_DAY_MM, confirmed

ASSET = Path("modele_statistique/saih_rain.json")
PREFIX = "SAIH_"
DAYS_PER_RUN = 8
# The features read the 30 days before J-2 (meteofrance.features_v2): kept with a margin.
KEPT_DAYS = 40
MIN_QUARTERS = 72
# With the 00:00 total, half a day of quarter hours is enough: the total counts from midnight.
MIN_QUARTERS_WITH_TOTAL = 48
# The last days are asked again for the gauges still without their total: some send hours late.
RECHECK_DAYS = 10


class SaihRain:
    def __init__(self, repo: Path, path: Path) -> None:
        asset = repo / ASSET
        payload = json.loads(asset.read_text(encoding="utf-8")) if asset.exists() else {"stations": {}}
        self.stations: dict[str, dict] = payload["stations"]
        path.parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(path)
        self.db.executescript(
            """
            CREATE TABLE IF NOT EXISTS rain (code TEXT NOT NULL, day INTEGER NOT NULL, mm REAL NOT NULL, PRIMARY KEY (code, day));
            CREATE TABLE IF NOT EXISTS read_days (day INTEGER PRIMARY KEY);
            CREATE TABLE IF NOT EXISTS totals (code TEXT NOT NULL, day INTEGER NOT NULL, PRIMARY KEY (code, day));
            """
        )

    def close(self) -> None:
        self.db.close()

    def refresh(self, client: SAIH.SaihClient, now: float) -> dict[str, Any]:
        """Reads the local days missing since the asset's series, the latest first, and asks the
        recent ones again for the gauges still without their total. Returns the report."""
        stations = {code: s for code, s in self.stations.items() if s.get("signal")}
        report: dict[str, Any] = {"gauges": len(stations), "calls": 0, "errors": []}
        if not stations:
            return report
        if not client.key:
            report["errors"].append("no DC_SAIH_API_KEY")
            return report
        code_of = {s["signal"]: code for code, s in stations.items()}
        calls_before = client.calls
        yesterday = SAIH.epoch_day(datetime.fromtimestamp(now, SAIH.ZONE).date()) - 1
        series_end = max(SAIH.epoch_day(datetime.fromisoformat(s["seriesEnd"]).date()) for s in stations.values())
        read = {day for (day,) in self.db.execute("SELECT day FROM read_days")}
        wanted = range(yesterday, max(series_end, yesterday - KEPT_DAYS), -1)
        missing = [d for d in wanted if d not in read]
        again = [d for d in wanted if d in read and d > yesterday - RECHECK_DAYS]
        for day in sorted(missing[:DAYS_PER_RUN] + again, reverse=True):
            first = day not in read
            signals = sorted(code_of) if first else self._without_total(code_of, day)
            if not signals:
                continue
            if not self._read_day(client, day, signals, code_of, report["errors"]):
                break
            report.setdefault("days" if first else "askedAgain", []).append((SAIH.EPOCH + timedelta(days=day)).isoformat())
        for table in ("rain", "read_days", "totals"):
            self.db.execute(f"DELETE FROM {table} WHERE day < ?", (yesterday - KEPT_DAYS,))
        self.db.commit()
        report["missingDays"] = max(0, len(missing) - len(report.get("days", [])))
        report["withYesterday"] = self.db.execute("SELECT COUNT(*) FROM rain WHERE day = ?", (yesterday,)).fetchone()[0]
        report["calls"] = client.calls - calls_before
        report["errors"] = report["errors"][:5]
        return report

    def _without_total(self, code_of: dict[str, str], day: int) -> list[str]:
        have = {code for (code,) in self.db.execute("SELECT code FROM totals WHERE day = ?", (day,))}
        return sorted(signal for signal, code in code_of.items() if code not in have)

    def _read_day(self, client: SAIH.SaihClient, day: int, signals: list[str], code_of: dict[str, str], errors: list[str]) -> bool:
        """Stores what the local day [day] gives for [signals]; False when a call fails."""
        midnight = SAIH.local_midnight(day)
        start = int(midnight.timestamp())
        end = int(SAIH.local_midnight(day + 1).timestamp())
        rows = client.rows(signals, {"inicio": (midnight + timedelta(minutes=15)).strftime("%Y-%m-%dT%H:%M:%S")}, errors)
        if rows is None:
            return False
        complete = False
        for code, series in SAIH.values(rows, code_of).items():
            in_day = [mm for at, mm in series if start < at <= end]
            total = any(at == end for at, _ in series)
            complete = complete or total
            if len(in_day) >= (MIN_QUARTERS_WITH_TOTAL if total else MIN_QUARTERS) and max(in_day) <= MAX_DAY_MM:
                # The cumulative value of the day: its largest one (the one at 00:00 the next day).
                self.db.execute("INSERT OR REPLACE INTO rain VALUES (?, ?, ?)", (code, day, max(in_day)))
                if total:
                    self.db.execute("INSERT OR IGNORE INTO totals VALUES (?, ?)", (code, day))
        if complete:
            self.db.execute("INSERT OR IGNORE INTO read_days VALUES (?)", (day,))
        return True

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

    def values(self, code: str) -> dict[int, float]:
        """Rain by epoch day of one gauge as kept, extreme days included (health.py)."""
        return self._values(code)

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
