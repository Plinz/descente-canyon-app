from __future__ import annotations

import json
from datetime import date, datetime

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import arpalom as AL

CODE = "ARPALOM_14121"
NOW = datetime(2026, 12, 20, 9, 0, tzinfo=AL.ZONE).timestamp()


def _store(tmp_path):
    path = tmp_path / "modele_statistique" / "arpalom_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {CODE: {"label": "X", "latitude": 46.0, "longitude": 10.0, "seriesEnd": "2026-12-06"}}}))
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {AL.PREFIX: AL})


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_json(self, url, params=None):
        self.calls += 1
        return self.answer(url, params)


def _row(day: str, mm: str, n: str, sensor: str = "14121") -> dict:
    return {"idsensore": sensor, "day": f"{day}T00:00:00.000", "mm": mm, "n": n}


def test_days_summed_by_the_api_in_chunks_with_enough_slots(tmp_path):
    asked = []

    def fake(url, params):
        asked.append(params["$where"])
        assert url == AL.API and "idsensore in ('14121')" in params["$where"] and "stato = 'VA'" in params["$where"]
        if "data < '2026-12-20T" in params["$where"]:
            return [_row("2026-12-19", "12.34", "144"), _row("2026-12-18", "3", "131"), _row("2026-12-17", "5", "132")]
        return [_row("2026-12-07", "1.0", "144"), _row("2026-12-07", "9", "144", sensor="1")]

    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(fake), NOW)["arpalom"]
    # 2026-12-04 (seriesEnd + 1 - 3 days) to 2026-12-20, latest first.
    assert len(asked) == 2 and "data >= '2026-12-10T" in asked[0] and "data >= '2026-12-04T" in asked[1]
    assert report["calls"] == 2 and not report["errors"] and report["withYesterday"] == 1
    values = rain.daily([CODE])[CODE]
    assert values == {epoch_day(date(2026, 12, 19)): 12.3, epoch_day(date(2026, 12, 17)): 5.0, epoch_day(date(2026, 12, 7)): 1.0}
    rain.close()


def test_a_failing_chunk_does_not_stop_the_others(tmp_path):
    def fake(url, params):
        if "data < '2026-12-20T" in params["$where"]:
            raise OSError("timeout")
        return [_row("2026-12-07", "1.0", "144")]

    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(fake), NOW)["arpalom"]
    assert len(report["errors"]) == 1 and report["days"] == 1
    rain.close()
