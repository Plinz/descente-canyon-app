"""Which river gauges the app may show for a canyon (scripts/debit_model/display_gauges.py)."""
from __future__ import annotations

import math
import sys
from datetime import date, timedelta
from pathlib import Path

sys.path.append(str(Path(__file__).resolve().parents[2] / "scripts" / "debit_model"))

import display_gauges as D  # noqa: E402

START = (date(2022, 1, 1) - date(1970, 1, 1)).days
DAYS = [START + (date(2022 + year, month, day) - date(2022, 1, 1)).days
        for year in range(3) for month in (5, 6) for day in (3, 9, 15, 21)]
# Levels alternate within every month.
REPORTS = [(day, 1 + index % 3) for index, day in enumerate(DAYS)]


class Series:
    def __init__(self, flows: dict[int, float]):
        self.flows = flows

    def at(self, day: int) -> float:
        return math.log(self.flows[day]) if day in self.flows else math.nan


def gauge(code: str, flow_of_rank, latitude: float = 45.1, influence: int | None = None) -> D.Gauge:
    flows = {day: flow_of_rank(rank) * (1 + 0.001 * index) for index, (day, rank) in enumerate(REPORTS)}
    return D.Gauge(code, "hubeau", code, code, latitude, 6.0, 80.0, influence, Series(flows))


FOLLOWS = lambda rank: 10.0 ** rank  # noqa: E731
CONTRADICTS = lambda rank: 10.0 ** -rank  # noqa: E731


def test_a_neighbour_river_follows_the_reports_within_the_distance_and_without_dam():
    good = gauge("GOOD", FOLLOWS)
    refused = [gauge("FAR", FOLLOWS, latitude=45.45), gauge("DAM", FOLLOWS, influence=3), gauge("OTHER", CONTRADICTS)]

    found = D.neighbours((45.0, 6.0), 12.0, [*refused, good], REPORTS)

    assert [entry["code"] for entry in found] == ["GOOD"]
    assert found[0]["kind"] == "neighbour" and found[0]["distKm"] == 11.12 and found[0]["zones"]
    # Too few reports to check the river against: no neighbour.
    assert D.neighbours((45.0, 6.0), 12.0, [good], REPORTS[: D.MIN_NEIGHBOUR_REPORTS - 1]) == []


def test_a_canyon_with_too_few_reports_gets_the_nearest_rivers_as_a_trend():
    few = REPORTS[: D.MIN_NEIGHBOUR_REPORTS - 1]
    near, middle = gauge("NEAR", FOLLOWS, latitude=45.05), gauge("MIDDLE", CONTRADICTS, latitude=45.2)
    dam, far = gauge("DAM", FOLLOWS, latitude=45.01, influence=3), gauge("FAR", FOLLOWS, latitude=45.45)

    found = D.regional((45.0, 6.0), 12.0, [far, middle, dam, near], few)

    # Nearest first, no dam, none beyond the distance; no zones (a trend), the reports at the gauge kept.
    assert [entry["code"] for entry in found] == ["NEAR", "MIDDLE"]
    assert all(entry["kind"] == "neighbour" and entry["zones"] == [] and entry["reports"] for entry in found)
    assert found[0]["distKm"] == 5.56 and found[0]["areaKm2"] == 12.0
    # A canyon whose reports can be checked keeps the verdict of [neighbours]: no trend added to it.
    assert D.regional((45.0, 6.0), 12.0, [near], REPORTS) == []


def test_the_trend_needs_a_river_within_15_km_or_three_within_30_km():
    few = REPORTS[:5]
    two_far = [gauge("A", FOLLOWS, latitude=45.2), gauge("B", FOLLOWS, latitude=45.21)]

    assert D.regional((45.0, 6.0), 12.0, two_far, few) == []
    assert len(D.regional((45.0, 6.0), 12.0, [*two_far, gauge("C", FOLLOWS, latitude=45.22)], few)) == 3
    assert [e["code"] for e in D.regional((45.0, 6.0), 12.0, [*two_far, gauge("N", FOLLOWS, latitude=45.1)], few)] == ["N", "A", "B"]


def test_a_river_that_only_follows_the_season_is_no_neighbour():
    # Low in May, high in June, whatever the level within the month.
    reports = [(day, 1 if (date(1970, 1, 1) + timedelta(day)).month == 5 else 3) for day, _ in REPORTS]
    season = D.Gauge("SEASON", "hubeau", "S", "S", 45.1, 6.0, 80.0, None,
                     Series({day: 1.0 if rank == 1 else 100.0 for day, rank in reports}))

    assert D.concordance(D.reports_at(season, reports)) == 1.0
    assert D.month_concordance(D.reports_at(season, reports)) is None
    assert D.neighbours((45.0, 6.0), 12.0, [season], reports) == []


def test_the_own_stream_drops_a_contradicted_gauge_and_puts_zones_first():
    gauges = {g.code: g for g in (gauge("SHORT", FOLLOWS), gauge("OTHER", CONTRADICTS), gauge("GOOD", FOLLOWS))}
    gauges["SHORT"].series = Series({DAYS[0]: 5.0})
    candidates = [{"code": code, "kind": "downstream", "areaC": 12.0, "pathKm": 4.0, "distKm": 3.0}
                  for code in ("SHORT", "OTHER", "GOOD")]

    found = D.own_stream(candidates, gauges, REPORTS)

    assert [entry["code"] for entry in found] == ["GOOD", "SHORT"]
    # Without zones: the latest reports the gauge knows, to show beside its flow.
    assert found[1]["reports"] == [[DAYS[0], 1, 5.0]]
    assert "reports" not in found[0]


# Follows the reports but for one level out of two at the top: concordant, less than FOLLOWS.
ROUGHLY = lambda rank: 10.0 ** min(rank, 2)  # noqa: E731


def _takeover(own: D.Gauge, near: D.Gauge, own_zones: bool) -> dict | None:
    gauges = {own.code: own, near.code: near}
    found = D.neighbours((45.0, 6.0), 12.0, [near], REPORTS)
    own_entry = {"code": own.code, "zones": [{"low": "CORRECT"}] if own_zones else []}
    return D.takeover(own_entry, found, gauges, REPORTS)


def test_a_neighbour_that_follows_the_reports_clearly_better_takes_over_from_the_own_gauge():
    near = gauge("NEAR", FOLLOWS)

    assert _takeover(gauge("OWN", ROUGHLY), near, own_zones=False)["code"] == "NEAR"
    assert _takeover(gauge("OWN", ROUGHLY), near, own_zones=True)["code"] == "NEAR"
    # As good as the neighbour: only the zones the own gauge lacks make a difference.
    assert _takeover(gauge("OWN", FOLLOWS), near, own_zones=False)["code"] == "NEAR"
    assert _takeover(gauge("OWN", FOLLOWS), near, own_zones=True) is None


def test_a_neighbour_that_follows_the_reports_less_well_never_takes_over():
    assert _takeover(gauge("OWN", FOLLOWS), gauge("NEAR", ROUGHLY), own_zones=False) is None
