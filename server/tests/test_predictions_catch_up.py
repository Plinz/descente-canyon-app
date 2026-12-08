from __future__ import annotations

from datetime import date, datetime, timezone

from dcserver.predictions import catch_up as CU
from dcserver.predictions.days import epoch_day

TODAY = date(2026, 12, 9)


def test_what_each_source_has_of_yesterday():
    day = epoch_day(TODAY) - 1
    codes = ["06004002", "06004003", "CHS_ABC", "RIA_11-4", "RIA_11-7"]
    daily = {"06004002": {day - 1: 3.0}, "CHS_ABC": {day: 0.0}, "RIA_11-4": {day - 1: 0.0, day: 1.0}, "RIA_11-7": {day - 1: 0.0}}
    count, coverage = CU.measure(codes, daily, {"06004003": 2.0}, {"arso": {"a"}}, {"arso": {"a", "b"}}, TODAY)
    assert coverage == {"meteofrance": (1, 2), "meteoswiss": (1, 1), "rain:RIA_": (1, 2), "river:arso": (1, 2)}
    # Yesterday of 06004003, CHS_ABC and RIA_11-4, the day before of three gauges, one flow.
    assert count == 3 + 3 + 1
    assert CU.lacking(coverage) == {"meteofrance", "rain:RIA_", "river:arso"}


def test_checked_once_an_hour_in_the_morning(tmp_path):
    seven = datetime(2026, 12, 9, 7, 0, tzinfo=timezone.utc).timestamp()
    assert CU.due(tmp_path, seven) and not CU.due(tmp_path, seven + 7 * 3600) and not CU.due(tmp_path, seven - 3 * 3600)
    CU.checked(tmp_path, seven)
    assert not CU.due(tmp_path, seven + 900) and CU.due(tmp_path, seven + 3600)
    # New values: more than the published estimates read, or none published today.
    assert CU.has_new(tmp_path, TODAY, 0)
    CU.published(tmp_path, TODAY, 10)
    assert not CU.has_new(tmp_path, TODAY, 10) and CU.has_new(tmp_path, TODAY, 11)
    assert not CU.due(tmp_path, seven + 900)  # publishing keeps the time of the check
