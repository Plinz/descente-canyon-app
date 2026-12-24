"""Journal of the estimates: what the server announced, kept to compare with the reports that come in.

Every full run records, for each canyon, day and horizon it estimates, the probabilities of the six
levels, the level and risk shown, the model version and the feature values the model read: the
inputs as known at that time (forecasts rather than the reanalysis the model learned on, only the
gauges and reports already published). A shadow model (modele_statistique/shadow/) is recorded next
to the published one on the same inputs, without being shown.

Two files under data/predictions/:

* journal-pending.sqlite3: every estimate of the last PENDING_DAYS days, waiting for a report. Not
  backed up: it only feeds the next matches.
* journal.sqlite3: the estimates of the canyon-days that received a report, with that report, kept
  for good (backed up). It gives the live check the app shows, the admin's figures and, in time, a
  data set of the conditions the model really works in (server/tools/journal_export.py).

The estimate of each run time is kept apart (slot = UTC hour // 6: 00:20, 06:40, 12:40, 18:40), so
the night estimate, made before the gauges of the day before are published, is not mixed with the
morning one. In a slot, the first estimate stays.
"""
from __future__ import annotations

import contextlib
import hashlib
import json
import sqlite3
import zlib
from collections.abc import Callable, Iterable
from dataclasses import dataclass
from datetime import date, datetime, timezone
from pathlib import Path
from typing import Any

import numpy as np

from . import weather as W

LIVE_CHECK_DAYS = 90
PENDING_DAYS = 30
"""How long an estimate waits for its report: the site's grid shows the reports of the last 16 days."""
HORIZONS = (0, 1, 2)
LATER_HORIZONS = (3, 4)
"""Published apart (``laterByHorizon``): apps up to 3.7.1 would show them as "the day after tomorrow"."""
LEVEL_COUNT = 6
HIGH_RANK = 3
JOURNAL = "journal.sqlite3"
PENDING = "journal-pending.sqlite3"
LEGACY = "live-check.sqlite3"

_ROW_TABLES = """
CREATE TABLE IF NOT EXISTS {db}.estimate (
    canyon_id INTEGER NOT NULL, day INTEGER NOT NULL, horizon INTEGER NOT NULL, slot INTEGER NOT NULL,
    model INTEGER NOT NULL, shadow INTEGER NOT NULL, made_at REAL NOT NULL,
    rank INTEGER NOT NULL, level TEXT NOT NULL, probabilities BLOB, high_threshold REAL,
    PRIMARY KEY (canyon_id, day, horizon, slot, model));
CREATE TABLE IF NOT EXISTS {db}.features (
    canyon_id INTEGER NOT NULL, day INTEGER NOT NULL, horizon INTEGER NOT NULL, slot INTEGER NOT NULL,
    feature_set INTEGER NOT NULL, made_at REAL NOT NULL, vals BLOB NOT NULL,
    PRIMARY KEY (canyon_id, day, horizon, slot));
"""
_JOURNAL_TABLES = """
CREATE TABLE IF NOT EXISTS main.model (id INTEGER PRIMARY KEY, version TEXT NOT NULL UNIQUE, first_used REAL NOT NULL);
CREATE TABLE IF NOT EXISTS main.feature_set (id INTEGER PRIMARY KEY, digest TEXT NOT NULL UNIQUE, names TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS main.report (
    canyon_id INTEGER NOT NULL, day INTEGER NOT NULL, rank INTEGER NOT NULL, first_seen REAL NOT NULL,
    PRIMARY KEY (canyon_id, day));
"""
_MATCHED = "EXISTS (SELECT 1 FROM main.report r WHERE r.canyon_id = {t}.canyon_id AND r.day = {t}.day)"


@dataclass
class Logged:
    """One estimate to record: its canyon, the estimate (DayEstimate) and, for the published model,
    the feature values it read (in [Journal.record]'s feature order)."""

    canyon_id: int
    estimate: Any
    features: np.ndarray | None = None


def slot_of(moment: float) -> int:
    return datetime.fromtimestamp(moment, timezone.utc).hour // 6


def pack_probabilities(probabilities: Iterable[float]) -> bytes:
    return np.asarray(list(probabilities), dtype="<f4").tobytes()


def unpack_probabilities(blob: bytes | None) -> np.ndarray | None:
    return None if blob is None else np.frombuffer(blob, dtype="<f4").astype(np.float64)


def pack_features(values: np.ndarray) -> bytes:
    return zlib.compress(np.asarray(values, dtype="<f4").tobytes(), 6)


def unpack_features(blob: bytes) -> np.ndarray:
    return np.frombuffer(zlib.decompress(blob), dtype="<f4")


class Journal:
    def __init__(self, directory: Path) -> None:
        directory.mkdir(parents=True, exist_ok=True)
        self.directory = directory
        self.connection = sqlite3.connect(directory / JOURNAL, isolation_level=None)
        self.connection.execute("ATTACH DATABASE ? AS pending", (str(directory / PENDING),))
        for db in ("main", "pending"):
            self.connection.execute(f"PRAGMA {db}.journal_mode=WAL")
        self.connection.executescript(_JOURNAL_TABLES + _ROW_TABLES.format(db="main") + _ROW_TABLES.format(db="pending"))
        self._models: dict[str, int] = {}
        self._feature_sets: dict[str, int] = {}
        self._import_legacy(directory / LEGACY)

    def close(self) -> None:
        self.connection.close()

    # Recording

    def model_id(self, version: str, now: float) -> int:
        if version not in self._models:
            self.connection.execute("INSERT OR IGNORE INTO main.model(version, first_used) VALUES (?, ?)", (version, now))
            self._models[version] = self.connection.execute("SELECT id FROM main.model WHERE version = ?", (version,)).fetchone()[0]
        return self._models[version]

    def feature_set_id(self, names: list[str]) -> int:
        text = json.dumps(names, separators=(",", ":"))
        digest = hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]
        if digest not in self._feature_sets:
            self.connection.execute("INSERT OR IGNORE INTO main.feature_set(digest, names) VALUES (?, ?)", (digest, text))
            self._feature_sets[digest] = self.connection.execute("SELECT id FROM main.feature_set WHERE digest = ?", (digest,)).fetchone()[0]
        return self._feature_sets[digest]

    def record(self, made_at: float, version: str, logged: list[Logged], *, shadow: bool = False, feature_names: list[str] | None = None) -> None:
        """Keeps [logged] (the first estimate of each canyon, day, horizon and slot stays)."""
        if not logged:
            return
        slot = slot_of(made_at)
        model = self.model_id(version, made_at)
        feature_set = self.feature_set_id(feature_names) if feature_names else None
        estimates, features = [], []
        for row in logged:
            e = row.estimate
            key = (row.canyon_id, W.epoch_day(e.date), e.horizon, slot)
            estimates.append((*key, model, int(shadow), made_at, e.rank, e.level, pack_probabilities(e.probabilities), e.high_threshold))
            if feature_set is not None and row.features is not None:
                features.append((*key, feature_set, made_at, pack_features(row.features)))
        with self._transaction():
            self.connection.executemany("INSERT OR IGNORE INTO pending.estimate VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", estimates)
            self.connection.executemany("INSERT OR IGNORE INTO pending.features VALUES (?, ?, ?, ?, ?, ?, ?)", features)

    # Matching

    def update(self, reports_of: Callable[[int], list[tuple[int, int]]], today: date, now: float) -> None:
        """Brings in the reports of the live-check window, keeps for good the estimates they match
        and forgets those no report came for within PENDING_DAYS."""
        first, last = W.epoch_day(today) - LIVE_CHECK_DAYS, W.epoch_day(today)
        canyons = [
            row[0]
            for row in self.connection.execute(
                "SELECT canyon_id FROM pending.estimate UNION SELECT canyon_id FROM main.estimate WHERE day >= ?", (first,)
            )
        ]
        seen = {(c, d): s for c, d, s in self.connection.execute("SELECT canyon_id, day, first_seen FROM main.report WHERE day BETWEEN ? AND ?", (first, last))}
        fresh = []
        for canyon_id in canyons:
            reported: dict[int, int] = {}
            for day, rank in reports_of(canyon_id):
                if first <= day <= last:
                    reported[day] = min(rank, reported.get(day, rank))
            fresh.extend((canyon_id, day, rank, seen.get((canyon_id, day), now)) for day, rank in reported.items())
        with self._transaction():
            self.connection.executemany("DELETE FROM main.report WHERE canyon_id = ? AND day BETWEEN ? AND ?", [(c, first, last) for c in canyons])
            self.connection.executemany("INSERT INTO main.report VALUES (?, ?, ?, ?)", fresh)
            for table in ("estimate", "features"):
                matched = _MATCHED.format(t=f"pending.{table}")
                self.connection.execute(f"INSERT OR IGNORE INTO main.{table} SELECT * FROM pending.{table} WHERE {matched}")
                self.connection.execute(f"DELETE FROM pending.{table} WHERE {matched}")
                self.connection.execute(f"DELETE FROM pending.{table} WHERE day < ?", (last - PENDING_DAYS,))

    def live_check(self, today: date) -> dict[str, Any]:
        """The published live check (LiveCheckDto in the app): the first estimate of each canyon,
        day and horizon of the published models, against the reports of the last LIVE_CHECK_DAYS."""
        first = W.epoch_day(today) - LIVE_CHECK_DAYS
        totals = {h: dict.fromkeys(("reports", "exact", "withinOne", "highReports", "highCaught", "highShown", "highShownRight"), 0) for h in HORIZONS + LATER_HORIZONS}
        for horizon, rank, level, truth in self.connection.execute(
            """SELECT e.horizon, e.rank, e.level, r.rank FROM main.estimate e
               JOIN main.report r ON r.canyon_id = e.canyon_id AND r.day = e.day
               WHERE e.shadow = 0 AND e.day BETWEEN ? AND ?
                 AND e.made_at = (SELECT MIN(f.made_at) FROM main.estimate f
                                  WHERE f.canyon_id = e.canyon_id AND f.day = e.day AND f.horizon = e.horizon AND f.shadow = 0)""",
            (first, W.epoch_day(today)),
        ):
            if horizon not in totals:
                continue
            stats = totals[horizon]
            stats["reports"] += 1
            stats["exact"] += int(rank == truth)
            stats["withinOne"] += int(abs(rank - truth) <= 1)
            stats["highReports"] += int(truth >= HIGH_RANK)
            stats["highCaught"] += int(truth >= HIGH_RANK and level == "HIGH")
            stats["highShown"] += int(level == "HIGH")
            stats["highShownRight"] += int(level == "HIGH" and truth >= HIGH_RANK)
        return {"days": LIVE_CHECK_DAYS, "since": W.from_epoch_day(first).isoformat(), "byHorizon": [{"horizon": h, **totals[h]} for h in HORIZONS],
                "laterByHorizon": [{"horizon": h, **totals[h]} for h in LATER_HORIZONS]}

    def score(self, reports_of: Callable[[int], list[tuple[int, int]]], today: date, now: float) -> dict[str, Any]:
        self.update(reports_of, today, now)
        return self.live_check(today)

    # What the admin shows

    def summary(self, today: date) -> dict[str, Any]:
        """Figures of the last LIVE_CHECK_DAYS by model, horizon and slot (RPS = ranked probability
        score, the walk-forward's measure), the shadow model against the published one on the same
        estimates, and the size of the journal."""
        first = W.epoch_day(today) - LIVE_CHECK_DAYS
        versions = {i: v for i, v in self.connection.execute("SELECT id, version FROM main.model")}
        groups: dict[tuple, dict[str, Any]] = {}
        pairs: dict[tuple, dict] = {}
        for canyon_id, day, horizon, slot, model, shadow, rank, level, blob, truth in self.connection.execute(
            """SELECT e.canyon_id, e.day, e.horizon, e.slot, e.model, e.shadow, e.rank, e.level, e.probabilities, r.rank
               FROM main.estimate e JOIN main.report r ON r.canyon_id = e.canyon_id AND r.day = e.day
               WHERE e.day BETWEEN ? AND ?""",
            (first, W.epoch_day(today)),
        ):
            key = (versions.get(model, "?"), shadow, horizon, slot)
            stats = groups.setdefault(key, {"reports": 0, "exact": 0, "withinOne": 0, "highReports": 0, "highCaught": 0, "rps": []})
            stats["reports"] += 1
            stats["exact"] += int(rank == truth)
            stats["withinOne"] += int(abs(rank - truth) <= 1)
            stats["highReports"] += int(truth >= HIGH_RANK)
            stats["highCaught"] += int(truth >= HIGH_RANK and level == "HIGH")
            probabilities = unpack_probabilities(blob)
            if probabilities is not None:
                value = rps(probabilities, truth)
                stats["rps"].append(value)
                pairs.setdefault((canyon_id, day, horizon, slot), {})[shadow] = (value, int(rank == truth))
        rows = []
        for (version, shadow, horizon, slot), stats in sorted(groups.items(), key=lambda item: (item[0][1], item[0][0], item[0][2], item[0][3])):
            values = stats.pop("rps")
            rows.append({"model": version, "shadow": bool(shadow), "horizon": horizon, "slot": slot, **stats, "rps": round(float(np.mean(values)), 5) if values else None})
        paired: dict[tuple, dict[str, Any]] = {}
        for (_, _, horizon, slot), found in pairs.items():
            if 0 in found and 1 in found:
                stats = paired.setdefault((horizon, slot), {"pairs": 0, "rpsMain": 0.0, "rpsShadow": 0.0, "exactMain": 0, "exactShadow": 0})
                stats["pairs"] += 1
                stats["rpsMain"] += found[0][0]
                stats["rpsShadow"] += found[1][0]
                stats["exactMain"] += found[0][1]
                stats["exactShadow"] += found[1][1]
        shadow_rows = [
            {"horizon": h, "slot": s, "pairs": v["pairs"], "rpsMain": round(v["rpsMain"] / v["pairs"], 5), "rpsShadow": round(v["rpsShadow"] / v["pairs"], 5),
             "exactMain": v["exactMain"], "exactShadow": v["exactShadow"]}
            for (h, s), v in sorted(paired.items())
        ]
        count = lambda sql: self.connection.execute(sql).fetchone()[0]  # noqa: E731
        return {
            "days": LIVE_CHECK_DAYS,
            "rows": rows,
            "shadowVsMain": shadow_rows,
            "pending": count("SELECT COUNT(*) FROM pending.estimate"),
            "kept": count("SELECT COUNT(*) FROM main.estimate"),
            "keptWithFeatures": count("SELECT COUNT(*) FROM main.features"),
            "reports": count("SELECT COUNT(*) FROM main.report"),
            "bytes": sum(p.stat().st_size for p in self.directory.glob("journal*.sqlite3*")),
        }

    # Internals

    @contextlib.contextmanager
    def _transaction(self):
        self.connection.execute("BEGIN")
        try:
            yield
        except BaseException:
            self.connection.execute("ROLLBACK")
            raise
        self.connection.execute("COMMIT")

    def _import_legacy(self, path: Path) -> None:
        """The first estimates the live check kept before the journal (level only, no model): kept
        as estimates of an unknown model, so the published live check goes on."""
        if not path.exists():
            return
        legacy = sqlite3.connect(path)
        try:
            rows = legacy.execute("SELECT canyon_id, day, horizon, rank, level, made_at FROM estimate").fetchall()
        except sqlite3.Error:
            rows = []
        finally:
            legacy.close()
        if rows:
            model = self.model_id("legacy", min(r[5] for r in rows))
            with self._transaction():
                self.connection.executemany(
                    "INSERT OR IGNORE INTO pending.estimate VALUES (?, ?, ?, ?, ?, 0, ?, ?, ?, NULL, NULL)",
                    [(c, d, h, slot_of(m), model, m, rank, level) for c, d, h, rank, level, m in rows],
                )
        path.unlink()


def rps(probabilities: np.ndarray, truth: int) -> float:
    """Ranked probability score of one estimate (evaluation.ranked_probability_score of one row)."""
    predicted = np.cumsum(probabilities)[:-1]
    observed = (np.arange(LEVEL_COUNT - 1) >= truth).astype(float)
    return float(np.sum((predicted - observed) ** 2) / (LEVEL_COUNT - 1))
