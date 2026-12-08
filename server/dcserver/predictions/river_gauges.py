"""Discharge of the river gauges linked to canyons: the store and the refresh of every network.

``modele_statistique/river_gauges.json`` (``scripts/debit_model/export_river_gauges.py``) lists the
gauges, their climatology and last months of flow and, per canyon, the link and the gauge flow on
its report days, up to the gauge's ``seriesEnd``. A gauge's ``provider`` (``hubeau`` when not given)
says which module reads it at each full run:

* ``hubeau.py``: Hub'Eau hydrometry (France, open licence);
* ``saih.py``: SAIH Ebro (Spain, Open Data API with ``DC_SAIH_API_KEY``);
* ``bafu.py``: Swiss federal gauges (BAFU, open data);
* ``aca.py``: Catalan internal basins (ACA, open data);
* the modules of ``river_networks`` (found by themselves).

Each module's ``refresh(store, client, now)`` writes through the store's ``put_*`` methods and
returns its part of the run's report. A new network = one module in ``river_networks`` + the
provider in the app's ``RiverGaugeSource``.

The values are kept in ``predictions/river-gauges.sqlite3``: ``daily`` (m³/s of an epoch day, with
its ``source``; a provisional mean computed here is replaced by the published one), ``latest`` (the
latest value and the one 24 hours before) and ``read_days`` (days a provider has read for all its
gauges). A gauge that does not answer simply has no recent value: its features are missing, as when
the model learned without them.
"""
from __future__ import annotations

import json
import math
import sqlite3
from dataclasses import dataclass
from datetime import date
from pathlib import Path
from typing import Any, Callable

from . import aca as ACA
from . import bafu as BAFU
from . import hubeau as HUBEAU
from . import river_networks as NETWORKS
from . import saih as SAIH
from .days import epoch_day
from .net import Net

ASSET = Path("modele_statistique/river_gauges.json")
# Daily means already kept are read again over this many days (provisional values get corrected).
REREAD_DAYS = 7
# Daily means published before today, for the curve of the app.
HISTORY_DAYS = 13
MIN_FLOW_M3S = 0.001

__all__ = ["RiverGauges", "Latest", "epoch_day", "log_flow"]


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
                sleep: Callable[[float], None] = lambda _: None, saih: SAIH.SaihClient | None = None,
                bafu: BAFU.BafuClient | None = None, net: Net | None = None, only: set[str] | None = None) -> dict[str, Any]:
        """Reads every network for its gauges of the asset: Hub'Eau and ACA through [fetch_json], SAIH
        Ebro with its key or through [saih] (the client the run shares with the rain gauges), BAFU
        through [bafu], the others with [net]; only the providers of [only] when given. Returns the
        report of the run (Hub'Eau's at the top level)."""
        def wanted(provider: str) -> bool:
            return only is None or provider in only

        report = HUBEAU.refresh(self, fetch_json, now) if wanted(HUBEAU.PROVIDER) else {}
        self.db.commit()
        if wanted(SAIH.PROVIDER):
            report["saih"] = SAIH.refresh_gauges(self, saih or SAIH.SaihClient(fetch_json, saih_key, sleep), now)
        if wanted(BAFU.PROVIDER):
            report["bafu"] = BAFU.refresh(self, bafu or BAFU.BafuClient(None), now)
        if wanted(ACA.PROVIDER):
            report["aca"] = ACA.refresh(self, fetch_json, now)
        self.db.commit()
        if net is not None:
            for provider, module in sorted(NETWORKS.readers().items()):
                if not wanted(provider) or not self.stations_of(provider):
                    continue
                try:
                    report[provider] = module.refresh(self, net, now)
                except Exception as error:  # noqa: BLE001 - one network never stops the others
                    report[provider] = {"error": repr(error)[:300]}
                self.db.commit()
        return report

    # For the network modules

    def stations_of(self, provider: str) -> dict[str, dict]:
        return {code: s for code, s in self.stations.items() if s.get("provider", HUBEAU.PROVIDER) == provider}

    def start_days(self, stations: dict[str, dict], source: str) -> dict[str, int]:
        """First day to read per gauge: [REREAD_DAYS] before its last day of [source] kept here, or
        before its ``seriesEnd`` when none is kept yet."""
        kept = dict(self.db.execute("SELECT code, MAX(day) FROM daily WHERE source = ? GROUP BY code", (source,)))
        return {code: (kept.get(code) or epoch_day(date.fromisoformat(s["seriesEnd"]))) - REREAD_DAYS
                for code, s in stations.items()}

    def put_daily(self, code: str, day: int, q_m3s: float, source: str) -> None:
        self.db.execute("INSERT OR REPLACE INTO daily VALUES (?, ?, ?, ?)", (code, day, q_m3s, source))

    def put_provisional_daily(self, code: str, day: int, q_m3s: float, source: str) -> None:
        """A mean computed here: kept until the published one replaces it, updated by a later run
        that sees more of the day, never written over a published value."""
        self.db.execute(
            "INSERT INTO daily VALUES (?, ?, ?, ?) ON CONFLICT(code, day) DO UPDATE SET q = excluded.q WHERE daily.source = excluded.source",
            (code, day, q_m3s, source),
        )

    def put_latest(self, code: str, at: int, q_m3s: float, q_24h_before: float | None) -> None:
        self.db.execute("INSERT OR REPLACE INTO latest VALUES (?, ?, ?, ?)", (code, at, q_m3s, q_24h_before))

    def by_provider(self) -> dict[str, set[str]]:
        found: dict[str, set[str]] = {}
        for code, station in self.stations.items():
            found.setdefault(station.get("provider", HUBEAU.PROVIDER), set()).add(code)
        return found

    def with_day(self, day: int) -> dict[str, set[str]]:
        """Provider -> its gauges with a daily value on [day]."""
        read = {code for (code,) in self.db.execute("SELECT code FROM daily WHERE day = ?", (day,))}
        return {provider: codes & read for provider, codes in self.by_provider().items()}

    def with_value(self, day: int, *sources: str) -> int:
        """Gauges with a daily value of one of [sources] on [day]."""
        marks = ",".join("?" * len(sources))
        return self.db.execute(f"SELECT COUNT(DISTINCT code) FROM daily WHERE day = ? AND source IN ({marks})", (day, *sources)).fetchone()[0]

    def read_days(self, provider: str) -> set[int]:
        return {day for (day,) in self.db.execute("SELECT day FROM read_days WHERE provider = ?", (provider,))}

    def mark_read(self, provider: str, day: int) -> None:
        self.db.execute("INSERT OR IGNORE INTO read_days VALUES (?, ?)", (provider, day))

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

    def history(self, code: str, first_day: int, count: int) -> list[float | None]:
        """Daily means from [first_day]: those measured here, else those shipped with the asset."""
        station = self.stations.get(code, {})
        start, recent = station.get("recentStart"), station.get("recent") or []
        values: list[float | None] = []
        for day in range(first_day, first_day + count):
            q = self.daily_m3s(code, day)
            if q is None and start is not None and 0 <= day - start < len(recent) and recent[day - start] is not None:
                q = math.exp(recent[day - start])
            values.append(None if q is None else round(q, 3))
        return values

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
            "zones": link.get("zones") or [],
            "historyFrom": epoch_day(today_utc) - HISTORY_DAYS,
            "history": self.history(code, epoch_day(today_utc) - HISTORY_DAYS, HISTORY_DAYS),
        }
