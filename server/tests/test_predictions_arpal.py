from __future__ import annotations

import json
from datetime import date, datetime, timezone

from dcserver.predictions import rain_store as RS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.rain_networks import arpal as AR

CODE = "ARPAL_AGORR"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=timezone.utc).timestamp()


def _store(tmp_path, codes=(CODE,)):
    path = tmp_path / "modele_statistique" / "arpal_rain.json"
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {code: {"label": code, "latitude": 44.6, "longitude": 9.2, "seriesEnd": "2026-12-04"}
                                             for code in codes}}))
    return RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {AR.PREFIX: AR})


class FakeNet:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def get_bytes(self, url):
        self.calls += 1
        return self.answer(url)


def _series(name: str, values: dict[int, float | None]) -> str:
    points = ""
    for day, value in values.items():
        stamp = int(datetime(2026, 12, day, tzinfo=timezone.utc).timestamp() * 1000)
        item = '<item nil="true"/>' if value is None else f"<item>{value}</item>"
        points += f"<data><item>{stamp}</item>{item}</data>"
    return f"<dataSeries><name>{name}</name>{points}</dataSeries>"


def test_the_value_stamped_at_midnight_is_the_day_before(tmp_path):
    chart = f"<dataChart>{_series('Cumulata', {6: 99.0})}{_series('Pioggia 1g', {6: 3.2, 7: None, 8: 0.0})}</dataChart>"
    asked = []

    def fake(url):
        asked.append(url)
        return chart.encode()

    rain = _store(tmp_path)
    report = rain.refresh(FakeNet(fake), NOW)["arpal"]
    assert asked == [AR.CHART.format("AGORR")] and not report["errors"]
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 12, 5)): 3.2, epoch_day(date(2026, 12, 7)): 0.0}
    rain.close()


def test_a_site_down_is_given_up_after_a_few_gauges(tmp_path):
    def down(url):
        raise OSError("down")

    rain = _store(tmp_path, [f"ARPAL_{i}" for i in range(12)])
    net = FakeNet(down)
    report = rain.refresh(net, NOW)["arpal"]
    assert net.calls == AR.MAX_FAILURES and report["errors"][0].startswith("stopped")
    rain.close()
