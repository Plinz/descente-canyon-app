from __future__ import annotations

import json
from datetime import date, datetime, timedelta
from types import SimpleNamespace
from zoneinfo import ZoneInfo

from dcserver.predictions import rain_networks as NETWORKS
from dcserver.predictions import rain_store as RS
from dcserver.predictions import river_networks as RIVERS
from dcserver.predictions.days import epoch_day

ZONE = ZoneInfo("Europe/Madrid")
NOW = datetime(2026, 12, 7, 9, 0, tzinfo=ZONE).timestamp()
CODE = "TEST_1"


def _repo(tmp_path, **station):
    path = tmp_path / RS.asset_path("TEST_")
    path.parent.mkdir(parents=True)
    path.write_text(json.dumps({"stations": {CODE: {"latitude": 40.0, "longitude": 0.0, "seriesEnd": "2026-12-01", **station}}}))
    return tmp_path


def _reader(items, **options):
    def read(ctx):
        yield from items(ctx) if callable(items) else items

    return SimpleNamespace(PREFIX="TEST_", ZONE=ZONE, read=read, **options)


def _store(repo, reader):
    return RS.RainStore(repo, repo / "rain.sqlite3", {"TEST_": reader})


def test_every_network_declares_what_the_store_reads():
    for prefix, module in NETWORKS.readers().items():
        assert prefix.endswith("_") and not prefix[0].isdigit() and module.ZONE and callable(module.read)
    for provider, module in RIVERS.readers().items():
        assert provider and callable(module.refresh)


def test_the_days_are_read_from_the_earliest_series_end_of_the_gauges_still_running(tmp_path):
    repo = _repo(tmp_path)
    path = repo / RS.asset_path("TEST_")
    payload = json.loads(path.read_text())
    payload["stations"]["TEST_2"] = {**payload["stations"][CODE], "seriesEnd": "2026-11-20"}
    payload["stations"]["TEST_3"] = {**payload["stations"][CODE], "seriesEnd": "2023-12-31"}
    path.write_text(json.dumps(payload))
    seen = []
    rain = _store(repo, _reader(lambda ctx: seen.append(ctx.first_day) or []))
    rain.refresh(SimpleNamespace(calls=0), NOW)
    assert seen == [epoch_day(date(2026, 11, 21))]
    rain.close()


def test_ten_minute_samples_of_a_day_starting_at_six(tmp_path):
    first = datetime(2026, 12, 5, 6, 0, tzinfo=ZONE)
    samples = [NETWORKS.Sample(CODE, int((first + timedelta(minutes=10 * i)).timestamp()), 0.1) for i in range(1, 145)]
    # Half of the next day only: no value for it.
    samples += [NETWORKS.Sample(CODE, int((first + timedelta(days=1, minutes=10 * i)).timestamp()), 1.0) for i in range(1, 73)]
    rain = _store(_repo(tmp_path), _reader(samples, SAMPLES_PER_DAY=144, DAY_OFFSET_HOURS=6))
    rain.refresh(SimpleNamespace(calls=0), NOW)
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 12, 5)): 14.4}
    rain.close()


def test_a_failing_reader_keeps_what_it_gave_and_a_provisional_day_stays_below_a_final_one(tmp_path):
    day = epoch_day(date(2026, 12, 5))

    def half(ctx):
        assert (ctx.first_day, ctx.today) == (epoch_day(date(2026, 12, 2)), epoch_day(date(2026, 12, 7)))
        yield NETWORKS.Day(CODE, day, 8.0)
        yield NETWORKS.Day(CODE, day, 3.0, final=False)
        yield NETWORKS.Day(CODE, ctx.today, 1.0)   # not over yet
        yield NETWORKS.Day("TEST_9", day, 1.0)     # not a gauge of the asset
        raise OSError("down")

    rain = _store(_repo(tmp_path, recentStart=day - 5, recent=[2.0]), _reader(half))
    report = rain.refresh(SimpleNamespace(calls=0), NOW)["test"]
    assert report["errors"] and report["days"] == 2
    assert rain.daily([CODE, "OTHER_1"]) == {CODE: {day - 5: 2.0, day: 8.0}}
    rain.close()


def test_a_day_added_up_from_every_hour_does_not_lose_the_hours_dropped_later(tmp_path):
    day = date(2026, 12, 5)
    first = datetime(2026, 12, 5, 0, 0, tzinfo=ZONE)
    given = [NETWORKS.Sample(CODE, int((first + timedelta(hours=i)).timestamp()), 1.0) for i in range(1, 25)]
    rain = _store(_repo(tmp_path), _reader(lambda ctx: list(given)))
    rain.refresh(SimpleNamespace(calls=0), NOW)
    assert rain.daily([CODE])[CODE][epoch_day(day)] == 24.0
    # Six hours apart, the runs drop the samples of the day hour after hour, five days later.
    for hours in range(6, 24 * 6, 6):
        now = NOW + hours * 3600
        given[:] = [NETWORKS.Sample(CODE, int(now) // 3600 * 3600, 0.0)]
        rain.refresh(SimpleNamespace(calls=0), now)
        assert rain.daily([CODE])[CODE][epoch_day(day)] == 24.0
    assert rain.db.execute("SELECT COUNT(*) FROM sample WHERE end <= ?", (int(first.timestamp()) + 86400,)).fetchone() == (0,)
    rain.close()


def test_the_first_reading_adds_up_the_days_older_than_the_samples_kept(tmp_path):
    first = datetime(2026, 11, 28, 0, 0, tzinfo=ZONE)
    samples = [NETWORKS.Sample(CODE, int((first + timedelta(hours=i)).timestamp()), 0.5) for i in range(1, 25)]
    rain = _store(_repo(tmp_path), _reader(samples))
    rain.refresh(SimpleNamespace(calls=0), NOW)
    assert rain.daily([CODE])[CODE] == {epoch_day(date(2026, 11, 28)): 12.0}
    rain.close()
