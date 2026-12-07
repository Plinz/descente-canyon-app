from __future__ import annotations

from dcserver.predictions import rain_limits as RL

# Six gauges on a line, about 11 km apart: the last one is not among the 5 closest of the first.
STATIONS = {f"G{i}": {"latitude": 44.0 + 0.1 * i, "longitude": 8.5} for i in range(7)}


def _read(days: dict[str, dict[int, float]]):
    return lambda code: days.get(code, {})


def test_an_extreme_day_is_kept_when_a_neighbour_confirms_it():
    values = {10: 880.0, 20: 450.0, 30: 90.0}
    # 260 mm next door the same day; for day 20, the day after (the day boundary differs).
    # 139 mm is enough: a wet spot of its own (Grazalema, 2026-02-04).
    around = _read({"G2": {10: 260.0}, "G5": {21: 139.0}})
    assert RL.confirmed(STATIONS, "G0", values, around) == values


def test_an_extreme_day_alone_is_a_fault():
    values = {10: 880.0, 30: 90.0}
    # 89 mm next door; the storm of a gauge too far away does not count.
    around = _read({"G1": {10: 89.0}, "G6": {10: 500.0}})
    assert RL.confirmed(STATIONS, "G0", values, around) == {30: 90.0}


def test_neighbours_are_only_read_for_an_extreme_day():
    def read(code):
        raise AssertionError(code)

    assert RL.confirmed(STATIONS, "G0", {10: 399.0}, read) == {10: 399.0}
