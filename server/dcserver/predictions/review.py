"""Monthly review of the high-flow estimates, from the journal kept for good (journal.py): high flows
missed, false alerts and calibration, with the counts and a 95 % interval, for each horizon and run
time. Written after each full run in ``predictions/estimate-review.json``; the admin shows it.

A high flow is a report of GROS or more (the lowest level of the day when several, as on the site's
grid); it is caught when the estimate was flagged (level HIGH: the level shown is GROS or more, or
its probability reaches the alert threshold). Published estimates only, not the shadow model's.

Intervals: Wilson's for the shares; for the calibration, the range within which the number of high
flows falls 95 times out of 100 if the announced probabilities are right. Both count the reports as
independent; those of one rain event are not, so the real uncertainty is wider.
"""
from __future__ import annotations

import json
import math
from collections.abc import Callable
from datetime import date
from pathlib import Path
from typing import Any

import numpy as np

from ..publish import atomic_write_bytes
from . import weather as W
from .journal import HIGH_RANK, Journal, rps, unpack_features, unpack_probabilities

FILE = "estimate-review.json"
MONTHS = 12
CASE_DAYS = 90
MAX_CASES = 60
Z95 = 1.96
CALIBRATION_EDGES = (0.0, 0.05, 0.1, 0.2, 0.3, 0.5, 0.7, 1.0)
THRESHOLDS = (0.30, 0.27, 0.25, 0.20, 0.15, 0.10)
MISSING = -9999.0
# What the estimate read, told with each missed high flow and false alert.
CASE_FEATURES = {
    "lastRank": "histLastRank", "lastDays": "histDaysSinceLast", "rain3d": "wPrecip3d", "rainDay": "wPrecipDay0",
    "gaugeRain3d": "mfRain3", "gaugeRainYesterday": "mfAutoRain1", "melt7d": "hMelt7d", "riverZ": "rgZ",
    "neighborReports": "nb7Count",
}


def wilson(part: int, whole: int) -> list[float] | None:
    """95 % interval of a share, None without a case."""
    if not whole:
        return None
    share, z2 = part / whole, Z95 * Z95
    centre = (share + z2 / (2 * whole)) / (1 + z2 / whole)
    half = Z95 * math.sqrt(share * (1 - share) / whole + z2 / (4 * whole * whole)) / (1 + z2 / whole)
    return [round(max(0.0, centre - half), 4), round(min(1.0, centre + half), 4)]


def expected_range(probabilities: np.ndarray) -> dict[str, Any]:
    """The high flows the probabilities announce, and the range chance alone explains."""
    expected = float(probabilities.sum())
    spread = Z95 * math.sqrt(float((probabilities * (1 - probabilities)).sum()))
    return {"expected": round(expected, 1), "range": [max(0, math.floor(expected - spread)), min(len(probabilities), math.ceil(expected + spread))]}


def _month_of(day: int) -> str:
    return W.from_epoch_day(day).isoformat()[:7]


def _first_month(today: date) -> date:
    index = today.year * 12 + today.month - 1 - (MONTHS - 1)
    return date(index // 12, index % 12 + 1, 1)


class _Row:
    __slots__ = ("canyon_id", "day", "horizon", "slot", "made_at", "rank", "flagged", "probabilities", "high", "truth", "threshold")

    def __init__(self, record: tuple) -> None:
        self.canyon_id, self.day, self.horizon, self.slot, self.made_at, self.rank, level, blob, self.threshold, self.truth = record
        self.flagged = level == "HIGH"
        self.probabilities = unpack_probabilities(blob)
        self.high = None if self.probabilities is None else float(self.probabilities[HIGH_RANK:].sum())


def _stats(rows: list[_Row]) -> dict[str, Any]:
    high = [r for r in rows if r.truth >= HIGH_RANK]
    flagged = [r for r in rows if r.flagged]
    caught = sum(r.flagged for r in high)
    scored = [r for r in rows if r.high is not None]
    out: dict[str, Any] = {
        "reports": len(rows),
        "highReports": len(high),
        "missed": len(high) - caught,
        "caughtRange": wilson(caught, len(high)),
        "flagged": len(flagged),
        "falseAlerts": len(flagged) - caught,
        "falseRange": wilson(len(flagged) - caught, len(flagged)),
        "exact": sum(r.rank == r.truth for r in rows),
        "exactRange": wilson(sum(r.rank == r.truth for r in rows), len(rows)),
        "calibration": None,
        "rps": None,
    }
    if scored:
        out["calibration"] = {**expected_range(np.array([r.high for r in scored])), "reports": len(scored), "observed": sum(r.truth >= HIGH_RANK for r in scored)}
        out["rps"] = round(float(np.mean([rps(r.probabilities, r.truth) for r in scored])), 5)
    return out


def _calibration(rows: list[_Row]) -> list[dict[str, Any]]:
    """The high flows announced and observed, by band of probability."""
    scored = [r for r in rows if r.high is not None]
    out = []
    for low, high in zip(CALIBRATION_EDGES, CALIBRATION_EDGES[1:]):
        band = [r for r in scored if low <= r.high < high or (high == 1.0 and r.high >= 1.0)]
        if band:
            observed = sum(r.truth >= HIGH_RANK for r in band)
            out.append({"from": low, "to": high, "reports": len(band), "observed": observed, "observedRange": wilson(observed, len(band)),
                        **expected_range(np.array([r.high for r in band]))})
    return out


def _by_threshold(rows: list[_Row]) -> list[dict[str, Any]]:
    """What an alert from another probability would have given on the same estimates (the level shown
    left as it is)."""
    scored = [r for r in rows if r.high is not None]
    total = sum(r.truth >= HIGH_RANK for r in scored)
    out = []
    for threshold in THRESHOLDS if scored else ():
        flagged = [r for r in scored if r.rank >= HIGH_RANK or r.high >= threshold]
        caught = sum(r.truth >= HIGH_RANK for r in flagged)
        out.append({"threshold": threshold, "highReports": total, "missed": total - caught, "caughtRange": wilson(caught, total),
                    "flagged": len(flagged), "falseAlerts": len(flagged) - caught, "falseRange": wilson(len(flagged) - caught, len(flagged))})
    return out


def _cases(journal: Journal, rows: list[_Row], today: date, name_of: Callable[[int], str]) -> dict[str, list[dict]]:
    """The missed high flows and the false alerts of the last CASE_DAYS for the day itself, by the
    first estimate of the day, with what it read and whether a later one saw it."""
    first_day = W.epoch_day(today) - CASE_DAYS
    of_day: dict[tuple[int, int], list[_Row]] = {}
    for row in rows:
        if row.horizon == 0 and row.day >= first_day:
            of_day.setdefault((row.canyon_id, row.day), []).append(row)
    names = {i: json.loads(text) for i, text in journal.connection.execute("SELECT id, names FROM main.feature_set")}
    missed, false_alerts = [], []
    for (canyon_id, day), found in sorted(of_day.items(), key=lambda item: (-item[0][1], item[0][0])):
        found.sort(key=lambda r: r.made_at)
        first = found[0]
        if first.flagged == (first.truth >= HIGH_RANK):
            continue
        target = false_alerts if first.flagged else missed
        if len(target) >= MAX_CASES:
            continue
        case = {
            "canyonId": canyon_id, "name": name_of(canyon_id), "day": W.from_epoch_day(day).isoformat(), "reported": first.truth,
            "threshold": first.threshold,
            "runs": [{"slot": r.slot, "rank": r.rank, "high": None if r.high is None else round(r.high, 3), "flagged": r.flagged} for r in found],
        }
        record = journal.connection.execute(
            "SELECT feature_set, vals FROM main.features WHERE canyon_id = ? AND day = ? AND horizon = 0 AND slot = ?", (canyon_id, day, first.slot)
        ).fetchone()
        if record is not None:
            values = dict(zip(names.get(record[0], ()), unpack_features(record[1])))
            read = {key: float(values[name]) for key, name in CASE_FEATURES.items() if name in values and values[name] != MISSING}
            case["read"] = {key: round(value, 2) for key, value in read.items() if math.isfinite(value)}
        target.append(case)
    return {"missed": missed, "falseAlerts": false_alerts}


def build(journal: Journal, today: date, name_of: Callable[[int], str] = str) -> dict[str, Any]:
    first = _first_month(today)
    rows = [
        _Row(record)
        for record in journal.connection.execute(
            """SELECT e.canyon_id, e.day, e.horizon, e.slot, e.made_at, e.rank, e.level, e.probabilities, e.high_threshold, r.rank
               FROM main.estimate e JOIN main.report r ON r.canyon_id = e.canyon_id AND r.day = e.day
               WHERE e.shadow = 0 AND e.day BETWEEN ? AND ? ORDER BY e.made_at""",
            (W.epoch_day(first), W.epoch_day(today)),
        )
    ]
    # A model changed between two runs of a slot leaves two estimates: the first one was shown.
    unique: dict[tuple, _Row] = {}
    for row in rows:
        unique.setdefault((row.canyon_id, row.day, row.horizon, row.slot), row)
    rows = list(unique.values())
    views: dict[tuple[int, int], list[_Row]] = {}
    for row in rows:
        views.setdefault((row.horizon, row.slot), []).append(row)
    out = []
    for (horizon, slot), found in sorted(views.items()):
        months: dict[str, list[_Row]] = {}
        for row in found:
            months.setdefault(_month_of(row.day), []).append(row)
        out.append({
            "horizon": horizon, "slot": slot, "total": _stats(found),
            "months": [{"month": month, **_stats(of_month)} for month, of_month in sorted(months.items(), reverse=True)],
            "calibration": _calibration(found), "thresholds": _by_threshold(found),
        })
    return {"today": today.isoformat(), "since": first.isoformat(), "caseDays": CASE_DAYS, "views": out, "cases": _cases(journal, rows, today, name_of)}


def write(directory: Path, review: dict[str, Any], computed_at: str, model: str) -> None:
    payload = {"computedAt": computed_at, "model": model, **review}
    atomic_write_bytes(directory / FILE, json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8"))


def load(directory: Path) -> dict[str, Any] | None:
    try:
        return json.loads((directory / FILE).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
