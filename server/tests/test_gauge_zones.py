"""Flow zones of a canyon at its river gauge (scripts/debit_model/gauge_zones.py)."""
from __future__ import annotations

import sys
from pathlib import Path

sys.path.append(str(Path(__file__).resolve().parents[2] / "scripts" / "debit_model"))

import gauge_zones as Z  # noqa: E402

LEVELS = ["SEC", "FILET", "CORRECT", "GROS", "TRES_GROS", "CRUE"]


def reports(**by_rank: list[float]) -> list[tuple[int, float]]:
    """``r2=[...]``: flows of the reports of rank 2, interleaved in time so every third holds each."""
    rows = [(int(name[1:]), position, flow) for name, flows in by_rank.items() for position, flow in
            ((i / len(flows), q) for i, q in enumerate(flows))]
    return [(rank, flow) for rank, _, flow in sorted(rows, key=lambda row: row[1])]


def spread(centre: float, count: int = 12) -> list[float]:
    return [centre * (0.8 + 0.4 * i / (count - 1)) for i in range(count)]


def test_levels_the_gauge_tells_apart_get_contiguous_zones_open_only_where_something_ends():
    zones = Z.zones(reports(r1=spread(0.2), r2=spread(2.0), r3=spread(20.0)), LEVELS)

    assert [(z["low"], z["high"]) for z in zones] == [("FILET", "FILET"), ("CORRECT", "CORRECT"), ("GROS", "GROS")]
    assert all(low["to"] == high["from"] for low, high in zip(zones, zones[1:]))
    # Nothing reported below the trickle nor above the high flows: both ends stay blank.
    assert 0.15 < zones[0]["from"] < 0.2 and 20.0 < zones[-1]["to"] < 25.0


def test_dry_starts_at_zero_and_the_flood_has_no_end():
    zones = Z.zones(reports(r0=spread(0.05), r5=spread(30.0)), LEVELS)

    assert zones[0]["from"] == 0.0 and "to" not in zones[-1]


def test_levels_the_gauge_confuses_are_one_zone():
    # Very high flows measured like the high ones.
    zones = Z.zones(reports(r2=spread(2.0), r3=spread(20.0), r4=spread(19.0)), LEVELS)

    assert [(z["low"], z["high"]) for z in zones] == [("CORRECT", "CORRECT"), ("GROS", "TRES_GROS")]


def test_a_level_with_few_reports_makes_no_zone():
    zones = Z.zones(reports(r1=spread(0.2), r2=spread(2.0), r4=[0.1, 0.1, 0.1]), LEVELS)

    assert [z["low"] for z in zones] == ["FILET", "CORRECT"]


def test_no_zone_when_the_gauge_does_not_follow_the_reports():
    assert Z.zones(reports(r1=spread(2.0), r2=spread(2.0)), LEVELS) == []
    assert Z.zones(reports(r2=spread(2.0)), LEVELS) == []


def test_no_zone_when_the_latest_reports_stopped_following():
    old = reports(r1=spread(0.2, 20), r2=spread(2.0, 20))
    recent = reports(r1=spread(2.0, 10), r2=spread(0.2, 10))

    assert Z.zones(old, LEVELS)
    assert Z.zones(old + recent, LEVELS) == []


def test_four_reports_make_a_zone_only_where_five_give_none():
    zones = Z.zones(reports(r1=spread(0.2, 4), r2=spread(2.0, 4)), LEVELS)

    assert [z["low"] for z in zones] == ["FILET", "CORRECT"]
