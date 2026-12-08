from __future__ import annotations

import json
from datetime import date, datetime, timedelta

from dcserver.predictions import river_gauges as RG
from dcserver.predictions import river_networks as NETWORKS
from dcserver.predictions.days import epoch_day
from dcserver.predictions.river_networks import arso as ARSO

CODE = "ARSOQ_8080"
NOW = datetime(2026, 12, 8, 9, 0, tzinfo=ARSO.ZONE).timestamp()


def _store(tmp_path, series_end="2026-12-04"):
    path = tmp_path / RG.ASSET
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"canyons": {}, "stations": {CODE: {"provider": "arso", "seriesEnd": series_end}}}))
    return RG.RiverGauges(tmp_path, tmp_path / "river.sqlite3")


class FakeNet:
    def __init__(self, pages, live=b"<arsopodatki/>"):
        self.pages, self.live, self.calls, self.asked = pages, live, 0, []

    def get_text(self, url):
        self.calls += 1
        self.asked.append(url)
        return self.pages[url]

    def get_bytes(self, url):
        self.calls += 1
        assert url == ARSO.LIVE
        return self.live


def _page(rows: list[tuple[datetime, str]]) -> str:
    body = "".join(f"<tr><td>{stamp:%d.%m.%Y %H:%M}</td><td>77.0</td><td>{q}</td></tr>" for stamp, q in rows)
    return ('<table class="podatki"><thead><tr><th>Datum</th><th>Vodostaj [cm]</th><th>Pretok [m³/s]</th></tr></thead>'
            f"<tbody>{body}</tbody></table>")


def _half_hours(day: int, q: float, hours: int = 24) -> list[tuple[datetime, str]]:
    """The values on the hour make the mean; the half hours are ignored."""
    start = datetime(2026, 12, day)
    return [(start + timedelta(minutes=30 * i), str(q if i % 2 == 0 else 99.0)) for i in range(2 * hours)]


def _live(q: float) -> bytes:
    return (f'<arsopodatki><postaja sifra="8080"><datum_cet>2026-12-08 08:00</datum_cet><pretok>{q}</pretok></postaja>'
            '<postaja sifra="1060"><datum_cet>2026-12-08 08:00</datum_cet><pretok></pretok></postaja></arsopodatki>').encode()


def test_daily_means_of_the_week_page_and_the_latest_value(tmp_path):
    store = _store(tmp_path)
    week = ARSO.PAGE.format(station="8080", days=7)
    rows = _half_hours(5, 10.0) + _half_hours(6, 12.0, hours=17) + _half_hours(7, 14.0, hours=18) + _half_hours(8, 20.0, hours=1)
    net = FakeNet({week: _page(rows)}, _live(15.5))
    report = ARSO.refresh(store, net, NOW)
    assert net.asked == [week] and report["calls"] == 2 and report["withYesterday"] == 1 and not report["errors"]
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 5))) == 10.0
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 6))) is None  # 17 hours
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 7))) == 14.0
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 8))) is None
    latest = store.latest(CODE)
    assert latest.q_m3s == 15.5 and latest.at == int(datetime(2026, 12, 8, 8, 0, tzinfo=ARSO.CET).timestamp())
    assert latest.q_24h_before == 14.0
    assert NETWORKS.readers()["arso"] is ARSO
    store.close()


def test_the_month_page_after_a_gap_and_a_missing_page(tmp_path):
    store = _store(tmp_path, series_end="2026-11-20")
    week, month = ARSO.PAGE.format(station="8080", days=7), ARSO.PAGE.format(station="8080", days=30)
    net = FakeNet({week: _page(_half_hours(7, 14.0)), month: _page(_half_hours(1, 8.0))})
    ARSO.refresh(store, net, NOW)
    assert net.asked == [week, month]
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 1))) == 8.0
    assert store.daily_m3s(CODE, epoch_day(date(2026, 12, 7))) == 14.0 and store.latest(CODE) is None
    report = ARSO.refresh(store, FakeNet({}), NOW)
    assert len(report["errors"]) == 1 and report["latest"] == 0
    store.close()
