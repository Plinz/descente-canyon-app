"""SAIH Ebro rain gauges: the local days missing after the asset, from the Open Data API."""
from __future__ import annotations

import json
from datetime import date, datetime, timedelta, timezone

from dcserver.predictions import gauges as G
from dcserver.predictions import saih as SAIH
from dcserver.predictions import saih_rain as SR

NOW = datetime(2026, 12, 2, 7, 0, tzinfo=timezone.utc).timestamp()
SIGNALS = {"SAIH_A005": "A005E84PACUM", "SAIH_A014": "A014Z84PACUM", "SAIH_A015": "A015Z84PACUM"}
# Rain of each local day at A005 (mm); A014 answers only part of the day, A015 a sensor fault.
TOTALS = {date(2026, 11, 28): 9.0, date(2026, 11, 29): 1.5, date(2026, 11, 30): 0.0, date(2026, 12, 1): 12.4}


def day(value: date) -> int:
    return SAIH.epoch_day(value)


def write_asset(repo):
    asset = repo / "modele_statistique" / "saih_rain.json"
    asset.parent.mkdir(parents=True)
    station = {"label": "x", "latitude": 42.3, "longitude": -1.6, "seriesEnd": "2026-11-28", "recentStart": day(date(2026, 11, 27)), "recent": [3.5, 9.0]}
    asset.write_text(json.dumps({"stations": {code: {**station, "signal": signal} for code, signal in SIGNALS.items()}}))


class FakeApi:
    """Quarter hours after ``inicio``: the day's cumulative rain (all of it from noon), back to 0
    after midnight, the 00:00 value being the whole of the day before."""

    def __init__(self, fail=False, until=None, quarters=None):
        self.calls = []
        # signal -> quarter hours answered: the first ones of the day, or the last ones when negative.
        self.quarters = {"A014Z84PACUM": 40, **(quarters or {})}
        self.fail = fail
        # The last local time answered (the API late), None: all 24 hours.
        self.until = until

    def __call__(self, url, params):
        assert url == SAIH.API and params["apikey"] == "secret-key"
        self.calls.append(dict(params))
        if self.fail:
            raise OSError("refused for secret-key")
        start = datetime.strptime(params["inicio"], "%Y-%m-%dT%H:%M:%S")
        rows = []

        def answered(signal, quarter):
            count = self.quarters.get(signal, 96)
            return quarter < count if count >= 0 else quarter >= 96 + count

        for quarter in range(96):
            moment = start + timedelta(minutes=15 * quarter)
            if self.until is not None and moment > self.until:
                break
            if moment.hour == 0 and moment.minute == 0:
                value = TOTALS.get(moment.date() - timedelta(days=1), 0.0)
            else:
                value = TOTALS.get(moment.date(), 0.0) if moment.hour >= 12 else 0.0
            stamp = moment.strftime("%Y-%m-%d %H:%M:%S")
            for signal, mm in (("A005E84PACUM", value), ("A015Z84PACUM", 450.0), ("A014Z84PACUM", value)):
                if signal in params["senal"].split(",") and answered(signal, quarter):
                    rows.append({"senal": signal, "fecha": stamp, "valor": mm})
        return {"info": "", "senales": rows}


def test_days_after_the_asset_are_read_latest_first_with_the_whole_day(tmp_path):
    write_asset(tmp_path)
    rain = SR.SaihRain(tmp_path, tmp_path / "rain.sqlite3")
    api, pauses = FakeApi(), []
    report = rain.refresh(SAIH.SaihClient(api, "secret-key", pauses.append), NOW)
    assert report["days"] == ["2026-12-01", "2026-11-30", "2026-11-29"] and report["missingDays"] == 0
    assert report["calls"] == 3 and pauses == [SAIH.CALL_GAP_S] * 2 and not report["errors"]
    # One call per day for every gauge, from 00:15 local so that the answer ends at 00:00 the next day.
    assert api.calls[0]["inicio"] == "2026-12-01T00:15:00" and api.calls[0]["senal"] == ",".join(sorted(SIGNALS.values()))
    values = rain.daily(["SAIH_A005", "SAIH_A014", "SAIH_A015", "SAIH_NONE"])
    assert values["SAIH_A005"] == {day(date(2026, 11, 27)): 3.5, day(date(2026, 11, 28)): 9.0, day(date(2026, 11, 29)): 1.5,
                                   day(date(2026, 11, 30)): 0.0, day(date(2026, 12, 1)): 12.4}
    # A gauge answering a part of the day, or an extreme day no neighbour confirms, gets no value for it.
    assert values["SAIH_A014"] == values["SAIH_A015"] == {day(date(2026, 11, 27)): 3.5, day(date(2026, 11, 28)): 9.0}
    # The extreme day is stored (a neighbour read later could confirm it), left out when read.
    assert "SAIH_NONE" not in values and report["withYesterday"] == 2
    # Then only the gauge without its totals is asked again.
    api = FakeApi()
    report = rain.refresh(SAIH.SaihClient(api, "secret-key"), NOW)
    assert report["askedAgain"] == ["2026-12-01", "2026-11-30", "2026-11-29"] and "days" not in report
    assert [call["senal"] for call in api.calls] == ["A014Z84PACUM"] * 3


def test_a_long_gap_is_caught_up_a_few_days_per_run_and_old_days_are_dropped(tmp_path):
    write_asset(tmp_path)
    rain = SR.SaihRain(tmp_path, tmp_path / "rain.sqlite3")
    rain.refresh(SAIH.SaihClient(FakeApi(), "secret-key"), NOW)
    later = datetime(2027, 1, 30, 7, 0, tzinfo=timezone.utc).timestamp()
    report = rain.refresh(SAIH.SaihClient(FakeApi(), "secret-key"), later)
    assert len(report["days"]) == SR.DAYS_PER_RUN and report["days"][0] == "2027-01-29"
    assert report["missingDays"] == SR.KEPT_DAYS - SR.DAYS_PER_RUN
    # The days read before are older than the features read: dropped.
    assert day(date(2026, 12, 1)) not in rain.daily(["SAIH_A005"])["SAIH_A005"]


def test_failures_hide_the_key_and_no_key_makes_no_call(tmp_path):
    write_asset(tmp_path)
    rain = SR.SaihRain(tmp_path, tmp_path / "rain.sqlite3")
    report = rain.refresh(SAIH.SaihClient(FakeApi(fail=True), "secret-key"), NOW)
    assert report["calls"] == 1 and "days" not in report and report["missingDays"] == 3
    assert all("secret-key" not in error and "<key>" in error for error in report["errors"])
    api = FakeApi()
    report = rain.refresh(SAIH.SaihClient(api, None), NOW)
    assert not api.calls and report["errors"] == ["no DC_SAIH_API_KEY"]


def test_one_client_keeps_the_pace_across_river_and_rain_gauges(tmp_path):
    write_asset(tmp_path)
    rain = SR.SaihRain(tmp_path, tmp_path / "rain.sqlite3")
    pauses = []
    client = SAIH.SaihClient(FakeApi(), "secret-key", pauses.append)
    client.rows(["A091G65QRIO1"], {"inicio": "2026-12-01T00:00:00"}, [])
    report = rain.refresh(client, NOW)
    assert report["calls"] == 3 and client.calls == 4 and pauses == [SAIH.CALL_GAP_S] * 3


def test_the_rain_tables_take_the_saih_gauges_from_the_rain_store(tmp_path):
    write_asset(tmp_path)
    rain = SR.SaihRain(tmp_path, tmp_path / "rain.sqlite3")
    rain.refresh(SAIH.SaihClient(FakeApi(), "secret-key"), NOW)

    def no_download(url, if_modified_since=None):
        raise AssertionError(f"no file to download for SAIH gauges: {url}")

    tables = G.GaugeTables(tmp_path / "tables", no_download, clock=lambda: NOW)
    daily, automatic = tables.rain_for(["SAIH_A005", "SAIH_A014"], date(2026, 12, 2), rain.daily)
    assert daily["SAIH_A005"][day(date(2026, 11, 29))] == 1.5 and automatic == {"SAIH_A005": 12.4}
    assert set(daily) == {"SAIH_A005", "SAIH_A014"}
    # Without the store (no asset, no database), the SAIH gauges are simply missing.
    assert tables.rain_for(["SAIH_A005"], date(2026, 12, 2)) == ({}, {})


def test_a_day_answered_before_its_end_is_read_again(tmp_path):
    write_asset(tmp_path)
    rain = SR.SaihRain(tmp_path, tmp_path / "rain.sqlite3")
    # 00:20 UTC on 2 December (01:20 local): the API stops at 23:45 on the 1st.
    early = datetime(2026, 12, 2, 0, 20, tzinfo=timezone.utc).timestamp()
    report = rain.refresh(SAIH.SaihClient(FakeApi(until=datetime(2026, 12, 1, 23, 45)), "secret-key"), early)
    assert report["days"] == ["2026-12-01", "2026-11-30", "2026-11-29"]
    assert rain.daily(["SAIH_A005"])["SAIH_A005"][day(date(2026, 12, 1))] == 12.4
    api = FakeApi()
    report = rain.refresh(SAIH.SaihClient(api, "secret-key"), NOW)
    assert report["days"] == ["2026-12-01"] and api.calls[0]["inicio"] == "2026-12-01T00:15:00"
    # From then on only A014, still without its totals, is asked.
    api = FakeApi()
    rain.refresh(SAIH.SaihClient(api, "secret-key"), NOW)
    assert {call["senal"] for call in api.calls} == {"A014Z84PACUM"}


def test_a_gauge_sending_late_gets_its_days_once_they_are_there(tmp_path):
    write_asset(tmp_path)
    rain = SR.SaihRain(tmp_path, tmp_path / "rain.sqlite3")
    # A014 has sent nothing when the days are first read; the others mark them read.
    rain.refresh(SAIH.SaihClient(FakeApi(quarters={"A014Z84PACUM": 0}), "secret-key"), NOW)
    assert day(date(2026, 12, 1)) not in rain.daily(["SAIH_A014"])["SAIH_A014"]
    rain.refresh(SAIH.SaihClient(FakeApi(quarters={"A014Z84PACUM": 96}), "secret-key"), NOW)
    assert rain.daily(["SAIH_A014"])["SAIH_A014"][day(date(2026, 12, 1))] == 12.4
    assert rain.refresh(SAIH.SaihClient(FakeApi(), "secret-key"), NOW)["calls"] == 0


def test_half_a_day_is_enough_with_the_total_of_midnight(tmp_path):
    write_asset(tmp_path)
    # The last quarter hours of the day, 00:00 included: 60 of them, then only 40.
    rain = SR.SaihRain(tmp_path, tmp_path / "rain.sqlite3")
    rain.refresh(SAIH.SaihClient(FakeApi(quarters={"A014Z84PACUM": -60}), "secret-key"), NOW)
    assert rain.daily(["SAIH_A014"])["SAIH_A014"][day(date(2026, 12, 1))] == 12.4
    other = SR.SaihRain(tmp_path, tmp_path / "other.sqlite3")
    other.refresh(SAIH.SaihClient(FakeApi(quarters={"A014Z84PACUM": -40}), "secret-key"), NOW)
    assert day(date(2026, 12, 1)) not in other.daily(["SAIH_A014"])["SAIH_A014"]


def test_old_days_are_no_longer_asked_again(tmp_path):
    write_asset(tmp_path)
    rain = SR.SaihRain(tmp_path, tmp_path / "rain.sqlite3")
    rain.refresh(SAIH.SaihClient(FakeApi(), "secret-key"), NOW)
    report = rain.refresh(SAIH.SaihClient(FakeApi(), "secret-key"), NOW + SR.RECHECK_DAYS * 86400)
    assert "2026-12-01" not in report.get("askedAgain", []) and "2026-12-01" not in report["days"]
