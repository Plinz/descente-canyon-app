"""Which river gauge the app shows for a canyon, apart from the one the model reads.

The model's link (``river_gauges.load``) is what it learned from and does not change here. The
card may show another gauge, in order of preference (the server takes the first one that measures):

* the model's gauge when it is shown, then the other gauges of the canyon's own stream
  (``link_river_gauges.py``) that are not regulated all year and that its reports do not contradict,
  those that tell its levels apart first (``gauge_zones.py``);
* without any, for a canyon with enough reports, a **neighbour**: another river within
  ``NEIGHBOUR_KM`` whose flow ranks the canyon's reports well, over all seasons and between reports of
  the same month (a gauge that only says "it is spring" does not pass the second). Checked in
  December 2026 on reports the choice had not seen: 0.80 against 0.82 for the canyon's own stream
  and 0.69 for a gauge 100 to 200 km away (same month concordance, median). Canyons below a dam are
  taken like the others (their page already warns of the releases); a regulated river is no
  neighbour of anyone.

The neighbours of a canyon with gauges on its own stream follow them in the list ([stand_ins]): one
is shown while all of those are silent (a flow no longer published, a station out of order).

Such a neighbour also **takes over** from the canyon's own gauge when it follows the reports better
([takeover]): by ``TAKEOVER_MARGIN``, or no worse when it brings the zones the own gauge lacks, and by
``TAKEOVER_ZONES_MARGIN`` to replace zones. Checked in December 2026 on reports the choice had not
seen: better on 53 canyons, worse on 36 (+0.027 of concordance), its zones as often right as those of
the canyons' own gauges (0.64 against 0.66). Any lower margin changed more canyons for no gain.

``export_river_gauges.py`` writes the own stream or the neighbours in the ``display`` section of the
asset and the takeovers in ``preferred``, apart so that a server built before keeps showing the own
gauge, from links of its own that also hold the networks only shown (``fetch_ehyd.py``, ``fetch_bzq.py``)::

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_hubeau.py --realtime
    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/link_river_gauges.py \\
        --max-ratio 2000 --display --output build/debit-model/river-gauges/links-display.json
    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/export_river_gauges.py \\
        --dataset-dir <dataset of the model> --display-links build/debit-model/river-gauges/links-display.json
"""
from __future__ import annotations

import math
from dataclasses import dataclass

import numpy as np

import features as F
import gauge_zones as Z

# Gauges kept per canyon: the later ones stand in when the first ones are silent.
MAX_ENTRIES = 3
# Neighbours added after the own stream, for when all its gauges are silent.
MAX_STAND_INS = 2
# A series to show: shorter than what the model needs, long enough to say what is usual.
MIN_SERIES_DAYS = 365
REGULATED = (3, 4)
MIN_AGREEMENT_REPORTS = 10
HIDDEN_RHO = 0.15
ZONES_RHO = 0.3
MIN_RANGE_REPORTS = 3
NEIGHBOUR_KM = 30.0
# [regional]: a trend from the nearest rivers when the reports are too few to check one.
REGIONAL_NEAR_KM = 15.0
REGIONAL_MIN_FAR = 3
# Hub'Eau sites without real time there that the server reads from Vigicrues Réunion
# (server/dcserver/predictions/river_networks/vigicrues_reunion.py): fit to be shown all the same.
LIVE_ELSEWHERE = frozenset({
    "40010002", "40120001", "40120002", "40130002", "40130004", "40130005", "40300001", "40300002", "40300003", "40300004",
    "40300005", "40300009", "40310001", "40320001", "40320002", "40320004", "40400001", "40410001", "40500002", "40510001",
    "40620003", "40620005", "40620007",
})
TAKEOVER_MARGIN = 0.05
TAKEOVER_ZONES_MARGIN = 0.10
MIN_NEIGHBOUR_REPORTS = 15
MIN_CONCORDANCE = 0.75
MIN_MONTH_CONCORDANCE = 0.70
# Pairs of reports of different levels needed to speak of a concordance.
MIN_PAIRS = 10
# Last reports shown, with the flow of their day, on a card without zones.
SHOWN_REPORTS = 3
NEIGHBOUR = "neighbour"


@dataclass
class Gauge:
    """A gauge and its daily series (``river_gauges.Series``)."""

    code: str
    provider: str
    label: str
    river: str | None
    latitude: float
    longitude: float
    area_km2: float
    influence: int | None
    series: object

    @property
    def regulated(self) -> bool:
        return self.influence in REGULATED


def reports_at(gauge: Gauge, reports: list[tuple[int, int]]) -> list[tuple[int, int, float]]:
    """(day, rank, m³/s) of the [reports] ``(day, rank)`` whose day the gauge knows, oldest first."""
    out = []
    for day, rank in sorted(reports):
        value = gauge.series.at(int(day))
        if not math.isnan(value):
            out.append((int(day), int(rank), math.exp(value)))
    return out


def _pairs(rows: list[tuple[int, int, float]]) -> tuple[float, float]:
    """(concordant, comparable) pairs of reports of different levels."""
    if len(rows) < 2:
        return 0.0, 0.0
    rank = np.array([r for _, r, _ in rows])
    flow = np.array([q for _, _, q in rows])
    higher = rank[:, None] > rank[None, :]
    above = flow[:, None] > flow[None, :]
    equal = flow[:, None] == flow[None, :]
    return float((above & higher).sum() + 0.5 * (equal & higher).sum()), float(higher.sum())


def concordance(rows: list[tuple[int, int, float]]) -> float | None:
    """Share of the pairs of reports of different levels the flow puts in the right order."""
    good, total = _pairs(rows)
    return good / total if total >= MIN_PAIRS else None


def month_concordance(rows: list[tuple[int, int, float]]) -> float | None:
    """[concordance] between reports of the same calendar month only: the season taken out."""
    months: dict[int, list] = {}
    for row in rows:
        months.setdefault(F.from_epoch_day(row[0]).month, []).append(row)
    counts = [_pairs(group) for group in months.values()]
    total = sum(t for _, t in counts)
    return sum(g for g, _ in counts) / total if total >= MIN_PAIRS else None


def spearman(rows: list[tuple[int, int, float]]) -> float | None:
    """As ``link_river_gauges.agreement``: ties of level broken by the order of the reports."""
    if len(rows) < 5:
        return None
    x = np.array([math.log(max(q, 1e-3)) for _, _, q in rows])
    y = np.array([r for _, r, _ in rows])
    rx = np.argsort(np.argsort(x)).astype(float)
    ry = np.argsort(np.argsort(y + np.arange(len(y)) * 1e-9)).astype(float)
    return float(np.corrcoef(rx, ry)[0, 1]) if rx.std() > 0 and ry.std() > 0 else None


def zones_and_ranges(rows: list[tuple[int, int, float]]) -> tuple[list[dict], dict]:
    """The flow zones of the canyon at the gauge (empty when its reports do not allow them) and,
    with them, the quartiles per level read by apps up to 3.5.x."""
    rho = spearman(rows)
    if len(rows) < MIN_AGREEMENT_REPORTS or rho is None or rho < ZONES_RHO:
        return [], {}
    zones = Z.zones([(rank, flow) for _, rank, flow in rows], F.LEVELS)
    if not zones:
        return [], {}
    ranges = {}
    for rank in range(len(F.LEVELS)):
        values = [q for _, r, q in rows if r == rank]
        if len(values) >= MIN_RANGE_REPORTS:
            q25, q50, q75 = np.percentile(values, [25, 50, 75])
            ranges[F.LEVELS[rank]] = [round(float(q25), 3), round(float(q50), 3), round(float(q75), 3), len(values)]
    return zones, ranges


def entry(link: dict, code: str, gauge_area_km2: float, rows: list[tuple[int, int, float]], zones: list[dict],
          ranges: dict) -> dict:
    """One gauge of a canyon's ``display``: [link] is its kind, the canyon's area and the distances."""
    out = {**link, "code": code, "gaugeAreaKm2": gauge_area_km2, "zones": zones, "ranges": ranges}
    if not zones:
        out["reports"] = [[day, rank, round(flow, 3)] for day, rank, flow in rows[-SHOWN_REPORTS:]]
    return out


def _link(candidate: dict) -> dict:
    return {"kind": candidate["kind"], "areaKm2": candidate["areaC"], "pathKm": candidate.get("pathKm"),
            "distKm": candidate.get("distKm")}


def own_stream(candidates: list[dict], gauges: dict[str, Gauge], reports: list[tuple[int, int]],
               first: dict | None = None, skip: str | None = None) -> list[dict]:
    """The gauges of the canyon's stream to show, those with zones first, else in order: [first] (the
    model's gauge, when shown), then those of [candidates] (``link_river_gauges.py``) but [skip]."""
    out = [first] if first else []
    for candidate in candidates:
        gauge = gauges.get(candidate["code"])
        if gauge is None or gauge.regulated or candidate["code"] == skip or any(e["code"] == candidate["code"] for e in out):
            continue
        rows = reports_at(gauge, reports)
        rho = spearman(rows)
        if len(rows) >= MIN_AGREEMENT_REPORTS and rho is not None and rho < HIDDEN_RHO:
            continue
        zones, ranges = zones_and_ranges(rows)
        out.append(entry(_link(candidate), gauge.code, gauge.area_km2, rows, zones, ranges))
    out.sort(key=lambda found: not found["zones"])
    return out[:MAX_ENTRIES]


def haversine_km(a: float, b: float, c: float, d: float) -> float:
    p1, p2 = math.radians(a), math.radians(c)
    x = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(d - b) / 2) ** 2
    return 12742 * math.asin(math.sqrt(x))


def neighbours(position: tuple[float, float], area_km2: float, gauges: list[Gauge], reports: list[tuple[int, int]]) -> list[dict]:
    """The rivers around [position] (latitude, longitude) whose flow follows the [reports], best
    first, those with zones before the others."""
    if len(reports) < MIN_NEIGHBOUR_REPORTS:
        return []
    found = []
    for gauge in gauges:
        if gauge.regulated or abs(gauge.latitude - position[0]) > 0.5 or abs(gauge.longitude - position[1]) > 0.8:
            continue
        distance = haversine_km(position[0], position[1], gauge.latitude, gauge.longitude)
        if distance > NEIGHBOUR_KM:
            continue
        rows = reports_at(gauge, reports)
        if len(rows) < MIN_NEIGHBOUR_REPORTS:
            continue
        overall = concordance(rows)
        if overall is None or overall < MIN_CONCORDANCE:
            continue
        same_month = month_concordance(rows)
        if same_month is None or same_month < MIN_MONTH_CONCORDANCE:
            continue
        zones, ranges = zones_and_ranges(rows)
        link = {"kind": NEIGHBOUR, "areaKm2": area_km2, "pathKm": None, "distKm": round(distance, 2)}
        found.append((not zones, -same_month, distance, entry(link, gauge.code, gauge.area_km2, rows, zones, ranges)))
    found.sort(key=lambda item: item[:3])
    return [item[3] for item in found[:MAX_ENTRIES]]


def regional(position: tuple[float, float], area_km2: float, gauges: list[Gauge], reports: list[tuple[int, int]]) -> list[dict]:
    """The rivers around [position] for a canyon whose reports are too few to check any of them
    ([neighbours]): the nearest ones, unregulated, within ``NEIGHBOUR_KM``, when at least one is within
    ``REGIONAL_NEAR_KM`` or ``REGIONAL_MIN_FAR`` are within ``NEIGHBOUR_KM``. They tell a trend (what is
    usual at the gauge), never a flow of the canyon: the app words them so (no zones, "elle donne
    seulement une tendance"). Checked in December 2026 on canyons with 30 reports or more, which this
    rule does not look at: the nearest gauge ranks their reports between the same month at 0.77
    (median; 0.79 for their own stream's gauge, 0.62 for a gauge 100 to 200 km away); 0.73 beyond 20 km.
    A canyon with enough reports to be checked keeps what [neighbours] found, even nothing."""
    if len(reports) >= MIN_NEIGHBOUR_REPORTS:
        return []
    found = []
    for gauge in gauges:
        if gauge.regulated or abs(gauge.latitude - position[0]) > 0.5 or abs(gauge.longitude - position[1]) > 0.8:
            continue
        distance = haversine_km(position[0], position[1], gauge.latitude, gauge.longitude)
        if distance <= NEIGHBOUR_KM:
            found.append((distance, gauge))
    if not (any(d <= REGIONAL_NEAR_KM for d, _ in found) or len(found) >= REGIONAL_MIN_FAR):
        return []
    found.sort(key=lambda item: (item[0], item[1].code))
    out = []
    for distance, gauge in found[:MAX_ENTRIES]:
        link = {"kind": NEIGHBOUR, "areaKm2": area_km2, "pathKm": None, "distKm": round(distance, 2)}
        out.append(entry(link, gauge.code, gauge.area_km2, reports_at(gauge, reports), [], {}))
    return out


def stand_ins(entries: list[dict], around: list[dict], near: dict | None) -> list[dict]:
    """The best of the [around] neighbours not already shown (in [entries], or as [near], which takes
    over), to add after the own stream's gauges."""
    shown = {entry["code"] for entry in entries} | ({near["code"]} if near else set())
    return [entry for entry in around if entry["code"] not in shown][:MAX_STAND_INS]


def fit(rows: list[tuple[int, int, float]]) -> float | None:
    """How well the flow follows the reports: [concordance] over all seasons and within months."""
    overall, same_month = concordance(rows), month_concordance(rows)
    return None if overall is None or same_month is None else (overall + same_month) / 2


def takeover(own_entry: dict, found: list[dict], gauges: dict[str, Gauge], reports: list[tuple[int, int]]) -> dict | None:
    """The one of the [found] neighbours to show instead of the own gauge of [own_entry], None to keep
    it. Both are judged on the report days they both measured."""
    own = gauges.get(own_entry["code"])
    if own is None:
        return None
    best = None
    for entry in found:
        near = gauges[entry["code"]]
        shared = [(day, rank) for day, rank in reports
                  if not math.isnan(own.series.at(int(day))) and not math.isnan(near.series.at(int(day)))]
        mine, theirs = fit(reports_at(own, shared)), fit(reports_at(near, shared))
        if mine is None or theirs is None:
            continue
        gain, zones = theirs - mine, bool(entry["zones"])
        if own_entry["zones"]:
            wanted = zones and gain >= TAKEOVER_ZONES_MARGIN
        else:
            wanted = gain >= TAKEOVER_MARGIN or (zones and gain >= 0)
        if wanted and (best is None or (zones, gain) > best[0]):
            best = ((zones, gain), entry)
    return None if best is None else best[1]
