"""The flow zones of a canyon at its river gauge: which reported levels the gauge tells apart, and
between which flows (``export_river_gauges.py``, drawn behind the measured curve by the app).

Checked canyon by canyon on its reports, because a gauge outside the canyon does not always
follow them:

* a level counts with at least ``MIN_ZONE_REPORTS`` reports, or ``FEW_ZONE_REPORTS`` when that gives
  no zone;
* two neighbouring levels the gauge does not tell apart (medians out of order, a higher report
  with a higher flow less than ``MIN_SEPARATION`` of the time, or a difference that chance
  explains) are one zone;
* no zone at all when fewer than two remain, when they agree too little with the reports
  (``MIN_CONCORDANCE``), or no longer do on the latest third of the reports.
"""
from __future__ import annotations

import math

import numpy as np

MIN_ZONE_REPORTS = 5
FEW_ZONE_REPORTS = 4
MIN_SEPARATION = 0.65
# Mann-Whitney z of the separation of two neighbouring levels: below, chance explains it.
MIN_SEPARATION_Z = 2.0
MIN_CONCORDANCE = 0.70
MIN_RECENT_CONCORDANCE = 0.65
MIN_RECENT_REPORTS = 8
# Beyond these percentiles of the lowest and highest zone, nothing was reported: left blank.
EDGE_PERCENTILES = (10, 90)
SEC_RANK, FLOOD_RANK = 0, 5


def _above(low: np.ndarray, high: np.ndarray) -> float:
    """Share of the pairs of one report of each where the second has the higher flow."""
    difference = high[:, None] - low[None, :]
    return float(((difference > 0) + 0.5 * (difference == 0)).mean())


def _separation(low: np.ndarray, high: np.ndarray) -> float:
    """[_above] of two neighbouring zones, 0 when their order or chance does not allow it."""
    share = _above(low, high)
    z = (share - 0.5) / math.sqrt((len(low) + len(high) + 1) / (12 * len(low) * len(high)))
    return share if np.median(low) < np.median(high) and z >= MIN_SEPARATION_Z else 0.0


def _flows_of(reports: list[tuple[int, float]], group: list[int]) -> np.ndarray:
    return np.array([flow for rank, flow in reports if rank in group], dtype=float)


def _concordance(reports: list[tuple[int, float]], groups: list[list[int]]) -> float:
    """[_above] over every pair of reports of two different zones, nan without such a pair."""
    flows = [_flows_of(reports, group) for group in groups]
    total = pairs = 0.0
    for index, low in enumerate(flows):
        for high in flows[index + 1:]:
            if len(low) and len(high):
                total += _above(low, high) * len(low) * len(high)
                pairs += len(low) * len(high)
    return total / pairs if pairs else math.nan


def level_groups(reports: list[tuple[int, float]]) -> list[list[int]]:
    """Ranks of the zones, lowest first, of [reports] ``(rank, flow m³/s)`` oldest first; empty
    when the gauge does not follow them."""
    return _groups(reports, MIN_ZONE_REPORTS) or _groups(reports, FEW_ZONE_REPORTS)


def _groups(reports: list[tuple[int, float]], minimum: int) -> list[list[int]]:
    groups = [[rank] for rank in range(SEC_RANK, FLOOD_RANK + 1)
              if sum(r == rank for r, _ in reports) >= minimum]
    while len(groups) >= 2:
        flows = [_flows_of(reports, group) for group in groups]
        scores = [_separation(low, high) for low, high in zip(flows, flows[1:])]
        worst = int(np.argmin(scores))
        if scores[worst] >= MIN_SEPARATION:
            break
        groups[worst:worst + 2] = [groups[worst] + groups[worst + 1]]
    if len(groups) < 2 or _concordance(reports, groups) < MIN_CONCORDANCE:
        return []
    recent = reports[len(reports) * 2 // 3:]
    if len(recent) >= MIN_RECENT_REPORTS and _concordance(recent, groups) < MIN_RECENT_CONCORDANCE:
        return []
    return groups


def zones(reports: list[tuple[int, float]], levels: list[str]) -> list[dict]:
    """The zones as published: ``{"low", "high", "from", "to"}`` in m³/s, ``to`` absent for a
    zone reaching the flood, [levels] naming the ranks. Neighbours meet halfway (in log) between
    their medians."""
    groups = level_groups(reports)
    if not groups:
        return []
    flows = [_flows_of(reports, group) for group in groups]
    medians = [float(np.median(values)) for values in flows]
    cuts = [math.sqrt(low * high) for low, high in zip(medians, medians[1:])]
    bottom = 0.0 if SEC_RANK in groups[0] else float(np.percentile(flows[0], EDGE_PERCENTILES[0]))
    top = None if FLOOD_RANK in groups[-1] else float(np.percentile(flows[-1], EDGE_PERCENTILES[1]))
    starts = [bottom, *cuts]
    ends = [*cuts, top]
    out = []
    for group, start, end in zip(groups, starts, ends):
        zone = {"low": levels[group[0]], "high": levels[group[-1]], "from": round(start, 4)}
        if end is not None:
            zone["to"] = round(max(end, start), 4)
        out.append(zone)
    return out
