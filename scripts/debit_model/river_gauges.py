"""Discharge measured on the canyon's own stream (Hub'Eau gauges) as model features.

Links (``link_river_gauges.py``): a canyon is linked to one gauge of the French hydrometric network
(Hub'Eau, open licence) that is either downstream on the same stream (walk down the OpenStreetMap
waterways from the canyon's exit, basin area of the gauge 0.7 to ``MAX_AREA_RATIO`` times the
canyon's, at most ``MAX_PATH_KM`` along the rivers) or inside the canyon's catchment (0.25 to 1.05
times its area).

Values: daily mean discharge (Hub'Eau ``QmnJ``) in m³/s, as natural logs. What is known on the
morning of today = J - h for target day J at horizon h: the gauge up to today - 1 = J - h - 1 (the
server averages the real-time observations of yesterday when QmnJ is not published yet) and the
canyon's reports before J - h.

Gauge state (kept in cold-canyon copies):
* ``rgZ``: anomaly of yesterday's flow against the gauge's mean and spread for the month;
* ``rgTrend``: change of log flow over the last 2 days, ``rgMaxZ3``: highest anomaly of the last 3;
* ``rgLogCanyonQ``: flow scaled to the canyon's basin, ``rgLogSpecQ``: flow per km² at the gauge;
* ``rgLogAreaRatio``: log of gauge area / canyon area, ``rgUpstream``: 1 when the gauge is inside
  the catchment.
With the canyon's history (blanked in cold-canyon copies):
* ``rgDeltaLast``: change of log flow since the day of the canyon's last report;
* ``rgKnnRank5`` / ``rgKnnDist5``: mean level of the 5 past reports whose day had the closest flow
  (a learned rating curve of the canyon) and their mean log-flow distance, ``rgKnnCount``: number of
  past reports with a known flow.
"""
from __future__ import annotations

import bisect
import json
import math
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

import numpy as np

import features as F

GAUGE_FEATURES = F.RIVER_GAUGE_FEATURES
HISTORY_FEATURES = F.RIVER_GAUGE_HISTORY_FEATURES
ALL_FEATURES = GAUGE_FEATURES + HISTORY_FEATURES
MAX_AREA_RATIO = 20.0
# SAIH Ebro gauges are on the larger rivers: the reports of Spanish canyons agree with gauges up to
# about a thousand times their basin as well as with closer ones (December 2026 check).
MAX_SAIH_AREA_RATIO = 2000.0
# BAFU (Switzerland): same rule as SAIH Ebro, the federal gauges are on the larger rivers too.
MAX_BAFU_AREA_RATIO = 2000.0
MAX_PATH_KM = 80.0
# A gauge on the other side of a lake or reservoir does not measure the canyon's stream: no downstream
# link across this much of it (December 2026: AUC of the flow against the reports 0.72-0.75 across a
# lake, 0.87 without).
MAX_LAKE_KM = 0.5
# The other networks, linked like SAIH Ebro (gauge basin up to MAX_SAIH_AREA_RATIO times the canyon's):
# provider -> (directory under build/debit-model of ``sites.json`` and ``series/``, prefix that keeps
# their station codes apart from the other networks', ``pays`` of the canyons they serve, waterways).
EXTRA_NETWORKS = {
    "lombardia": ("lomq", "LOMQ_", "Italie", "italie"),
    "piemonte": ("pieq", "PIEQ_", "Italie", "italie"),
    "arso": ("arsoq", "ARSOQ_", "Slovénie", "slovenie"),
    "guadalquivir": ("saih-guadalquivir", "SAIHGQ_", "Espagne", "espagne"),
    "hidrosur": ("hidrosur", "HSURQ_", "Espagne", "espagne"),
}
# Networks the app shows and the model has never read, same tuples: the linker takes them with
# ``--display`` only, so a new training does not pick them up untested.
DISPLAY_NETWORKS = {
    "ehyd": ("ehyd", "EHYD_", "Autriche", "autriche"),
    "bolzano": ("bzq", "BZQ_", "Italie", "italie"),
}
ALL_NETWORKS = {**EXTRA_NETWORKS, **DISPLAY_NETWORKS}
# Networks whose history stops at the yearbooks while their gauges still measure (``realtime`` in
# their ``sites.json``).
HISTORY_ONLY = ("ehyd",)


def series_file(provider: str, code: str) -> str:
    """Name of the series file of a gauge [code] as the links give it (without the network's prefix)."""
    network = ALL_NETWORKS.get(provider)
    return f"{code.removeprefix(network[1]) if network else code}.json"


def extra_series_dirs(root: Path = Path("build/debit-model")) -> dict[str, Path]:
    return {provider: root / network[0] / "series" for provider, network in ALL_NETWORKS.items()}
MIN_SERIES_DAYS = 3 * 365
ACTIVE_SINCE = "2025-10-01"  # last published day of a gauge still in service (series end in October 2026)
MIN_MONTH_DAYS = 60
MIN_MONTH_STD = 0.05
MIN_FLOW_M3S = 0.001
KNN_REPORTS = 400
KNN_K = 5


def usable(payload: dict) -> bool:
    """A QmnJ file (``fetch_hubeau.py``) long enough to learn from, of a gauge still in service."""
    return len(payload["dates"]) >= MIN_SERIES_DAYS and payload["dates"][-1] >= ACTIVE_SINCE


def log_flow(q_m3s: float | None) -> float:
    if q_m3s is None or not math.isfinite(q_m3s):
        return math.nan
    return math.log(max(q_m3s, MIN_FLOW_M3S))


@dataclass
class Station:
    """A gauge and its climatology of log daily flow per calendar month (index 1..12)."""

    code: str
    area_km2: float
    month_mean: list[float]
    month_std: list[float]

    @staticmethod
    def from_series(code: str, area_km2: float, days: np.ndarray, log_q: np.ndarray) -> "Station":
        months = np.array([F.from_epoch_day(int(d)).month for d in days])
        mean, std = [math.nan] * 13, [math.nan] * 13
        valid = np.isfinite(log_q)
        for month in range(1, 13):
            part = log_q[valid & (months == month)]
            if len(part) > MIN_MONTH_DAYS:
                mean[month], std[month] = float(part.mean()), float(max(part.std(), MIN_MONTH_STD))
        return Station(code, float(area_km2), mean, std)

    def to_json(self) -> dict:
        return {"areaKm2": self.area_km2, "monthMean": [None if math.isnan(v) else round(v, 5) for v in self.month_mean[1:]],
                "monthStd": [None if math.isnan(v) else round(v, 5) for v in self.month_std[1:]]}

    @staticmethod
    def from_json(code: str, payload: dict) -> "Station":
        def values(key):
            return [math.nan] + [math.nan if v is None else float(v) for v in payload[key]]
        return Station(code, float(payload["areaKm2"]), values("monthMean"), values("monthStd"))


def features_for(
    link: dict | None,
    station: Station | None,
    log_q_at: Callable[[int], float],
    target_day: int,
    horizon: int,
    history: list[tuple[int, int]],
) -> dict[str, float]:
    """River gauge features of one canyon for ``target_day`` at ``horizon`` (NaN when unknown).

    ``link``: {"areaC", "areaG", "kind"}; ``log_q_at(day)``: log daily mean flow (NaN if unknown);
    ``history``: the canyon's (day, rank) reports, any order."""
    out = {name: math.nan for name in ALL_FEATURES}
    if link is None or station is None:
        return out
    day = target_day - horizon - 1
    q = log_q_at(day)
    month = F.from_epoch_day(day).month
    mean, std = station.month_mean[month], station.month_std[month]
    if math.isnan(q) or math.isnan(mean):
        return out
    z = [(log_q_at(day - k) - mean) / std for k in range(3)]
    out["rgZ"] = z[0]
    out["rgTrend"] = q - log_q_at(day - 2)
    finite = [v for v in z if not math.isnan(v)]
    out["rgMaxZ3"] = max(finite)
    ratio = link["areaC"] / link["areaG"]
    out["rgLogCanyonQ"] = q + math.log(ratio)
    out["rgLogSpecQ"] = q - math.log(link["areaG"])
    out["rgLogAreaRatio"] = -math.log(ratio)
    out["rgUpstream"] = 1.0 if link["kind"] == "upstream" else 0.0
    past = sorted((d, r) for d, r in history if d < target_day - horizon)
    if past:
        q_last = log_q_at(past[-1][0])
        if not math.isnan(q_last):
            out["rgDeltaLast"] = q - q_last
        known = []
        for d, r in past[-KNN_REPORTS:]:
            value = log_q_at(d)
            if not math.isnan(value):
                known.append((abs(value - q), r))
        if known:
            known.sort()
            near = known[:KNN_K]
            out["rgKnnRank5"] = float(np.mean([r for _, r in near]))
            out["rgKnnDist5"] = float(np.mean([dq for dq, _ in near]))
            out["rgKnnCount"] = float(len(known))
    return out


class Series:
    """Log daily mean flow of one gauge by epoch day (Hub'Eau QmnJ file of ``fetch_hubeau.py``)."""

    def __init__(self, dates: list[str], q_litres: list[float]):
        from datetime import date

        days = np.array([F.to_epoch_day(date.fromisoformat(d)) for d in dates], dtype=np.int64)
        self.start = int(days.min())
        self.log_q = np.full(int(days.max()) - self.start + 1, np.nan)
        flows = np.array(q_litres, dtype=float) / 1000.0
        self.log_q[days - self.start] = np.log(np.maximum(flows, MIN_FLOW_M3S))
        self.days = self.start + np.arange(len(self.log_q))

    @staticmethod
    def read(path: Path) -> "Series":
        payload = json.loads(path.read_text())
        return Series(payload["dates"], payload["q"])

    def at(self, day: int) -> float:
        i = day - self.start
        return float(self.log_q[i]) if 0 <= i < len(self.log_q) else math.nan


def load(links_path: Path, series_dirs: Path | dict[str, Path]) -> tuple[dict[int, dict], dict[str, Station], dict[str, Series]]:
    """Chosen link per canyon (the first one with a usable series), stations and their series.

    ``series_dirs``: the series directory of each link ``provider`` (``hubeau`` when a link names
    none); a single directory is Hub'Eau's."""
    if not isinstance(series_dirs, dict):
        series_dirs = {"hubeau": Path(series_dirs)}
    links = json.loads(links_path.read_text())
    chosen: dict[int, dict] = {}
    stations: dict[str, Station] = {}
    series: dict[str, Series] = {}
    for key, candidates in links.items():
        for link in candidates:
            code = link["code"]
            provider = link.get("provider", "hubeau")
            folder = series_dirs.get(provider)
            path = None if folder is None else folder / series_file(provider, code)
            if code not in series:
                if path is None or not path.exists():
                    continue
                payload = json.loads(path.read_text())
                if not usable(payload):
                    continue
                series[code] = Series(payload["dates"], payload["q"])
                stations[code] = Station.from_series(code, link["areaG"], series[code].days, series[code].log_q)
            chosen[int(key)] = link
            break
    return chosen, stations, series


def dataset_frame(rows, links: dict[int, dict], stations: dict[str, Station], series: dict[str, Series],
                  histories: dict[int, list[tuple[int, int]]], lag: int) -> dict[str, np.ndarray]:
    """Features of (canyonId, day) rows known ``lag`` days earlier (J0 model: lag 0)."""
    out = {name: np.full(len(rows), np.nan) for name in ALL_FEATURES}
    for i, (canyon_id, day) in enumerate(rows):
        link = links.get(int(canyon_id))
        if link is None:
            continue
        code = link["code"]
        history = histories.get(int(canyon_id), [])
        cut = bisect.bisect_left(history, (int(day) - lag, -1))
        values = features_for(link, stations[code], series[code].at, int(day), lag, history[:cut])
        for name, value in values.items():
            out[name][i] = value
    return out
