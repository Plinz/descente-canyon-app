from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import xema as XE

NOW = datetime(2026, 12, 8, 9, 0, tzinfo=XE.ZONE).timestamp()


def _store(tmp_path):
    path = tmp_path / "modele_statistique" / "xema_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {f"XEMA_{c}": {"seriesEnd": "2026-12-02"} for c in ("C6", "C7")}}))
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {XE.PREFIX: XE})


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_json(self, url, params=None):
        self.calls += 1
        return self.answer(url, params)


def test_validated_days_then_the_half_hours(tmp_path):
    def fake(url, params):
        assert "codi_estacio in('C6','C7')" in params["$where"]
        if url == XE.DAILY_API:
            assert "data_lectura >= '2026-12-03T00:00:00'" in params["$where"]
            row = lambda day, mm, **more: {"codi_estacio": "C6", "data_lectura": f"{day}T00:00:00.000", "valor": mm, **more}
            return [row("2026-12-03", "4.2", estat="V"), row("2026-12-03", "9.0"),  # the one with a state stays
                    row("2026-12-04", "8.0", estat="No representatiu"), row("2026-12-05", "1.5")]
        half = lambda day, mm, n: {"codi_estacio": "C6", "dia": f"{day}T00:00:00.000", "mm": mm, "n": str(n)}
        return [half("2026-12-05", "7.0", 48), half("2026-12-06", "3.1", 44), half("2026-12-07", "2.0", 43)]

    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(fake), NOW)["xema"]
    assert report["calls"] == 2 and not report["errors"]
    values = rain.daily(["XEMA_C6"])["XEMA_C6"]
    # The published day stays over the sum of the half-hours; 43 half-hours are not a day.
    assert values == {epoch_day(date(2026, 12, 3)): 4.2, epoch_day(date(2026, 12, 5)): 1.5, epoch_day(date(2026, 12, 6)): 3.1}
    rain.close()


def test_a_failing_query_leaves_the_other(tmp_path):
    def fake(url, params):
        if url == XE.DAILY_API:
            raise OSError("down")
        return [{"codi_estacio": "C7", "dia": "2026-12-07T00:00:00.000", "mm": "0", "n": "48"}]

    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(fake), NOW)["xema"]
    assert len(report["errors"]) == 1 and report["withYesterday"] == 1
    rain.close()
