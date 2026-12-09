"""Health of the data sources: gauges, zones and sources judged, the file the job writes and the
"Sources" page of the admin tool."""
from __future__ import annotations

import json
from datetime import date, datetime, timedelta, timezone

from dcserver.admin import sources as admin_sources
from dcserver.predictions import health as H
from dcserver.predictions import job as J
from dcserver.predictions.days import epoch_day
from dcserver.predictions.river_gauges import RiverGauges

from .test_admin import PAGE, admin_settings, login, no_failure_delay, tunnel  # noqa: F401
from .test_predictions_job import CANYONS, NOW, FakeHubEau, FakeOpenMeteo, job_settings, sources  # noqa: F401

TODAY = date(2026, 12, 8)
DAY = epoch_day(TODAY)
AT = datetime(2026, 12, 8, 12, 50, tzinfo=timezone.utc).timestamp()
REUNION = (-21.0, 55.6)
ALPS = (45.0, 6.0)


def gauge(code: str, last_ago: int | None, position=ALPS, canyons=()) -> H.Gauge:
    found = H.Gauge(code, f"Station {code}", position=position, canyons=set(canyons))
    if last_ago is not None:
        for ago in range(last_ago, 40):
            found.seen(DAY - ago)
    return found


def source(*gauges: H.Gauge, source_id: str = "river:hubeau") -> H.Source:
    return H.Source(source_id, "Hub'Eau", "river", {g.code: g for g in gauges})


def alps(count: int) -> list[H.Gauge]:
    return [gauge(f"A{i}", 1, canyons=[i]) for i in range(count)]


def test_gauges_of_one_area_stopped_together_make_one_alert_without_any_error():
    reunion = [gauge(f"R{i}", 8, (REUNION[0] + i / 20, REUNION[1]), canyons=[100 + i, 100]) for i in range(3)]
    regions = {c: "La Réunion" for c in range(100, 103)}
    summary, gauges, alerts = H.judge(source(*alps(20), *reunion), DAY, regions, [])
    assert (summary["level"], summary["state"], summary["fresh"], summary["late"]) == ("warn", "ZONE", 20, 3)
    assert alerts == [{"source": "river:hubeau", "label": "Hub'Eau", "kind": "river", "level": "warn", "type": "ZONE",
                       "gauges": 3, "canyons": 3, "zone": "La Réunion", "since": "2026-11-30", "relayed": 0, "relay": None}]
    # The late ones come first in the detail.
    assert [g["state"] for g in gauges[:4]] == ["late", "late", "late", "ok"]
    assert gauges[0]["zone"] == "La Réunion" and gauges[0]["last"] == "2026-11-30"
    assert gauges[0]["days"].endswith("1" + "0" * 7)


def test_a_few_gauges_late_on_their_own_raise_nothing_and_long_stopped_ones_are_set_apart():
    scattered = [gauge("L1", 6, (43.0, 1.0)), gauge("L2", 9, (48.0, 7.0)), gauge("CLOSED", 200), gauge("NEVER", None)]
    summary, gauges, alerts = H.judge(source(*alps(30), *scattered), DAY, {}, [])
    assert (summary["state"], summary["late"], summary["none"], alerts) == ("OK", 2, 2, [])
    assert {g["code"]: g["state"] for g in gauges if g["state"] != "ok"} == {"L1": "late", "L2": "late", "CLOSED": "none", "NEVER": "none"}


def test_a_source_without_any_up_to_date_gauge_is_down_with_its_error():
    stopped = [gauge(f"S{i}", 5, canyons=[i]) for i in range(4)]
    summary, _, alerts = H.judge(source(*stopped), DAY, {}, ["HTTPError 503"])
    assert (summary["level"], summary["state"]) == ("bad", "DOWN")
    assert alerts[0]["type"] == "DOWN" and alerts[0]["canyons"] == 4 and alerts[0]["error"] == "HTTPError 503"
    # The two last days are not expected yet, the ones before are missing.
    assert summary["strip"].endswith("fnnww")
    never, _, alerts = H.judge(source(gauge("N", None)), DAY, {}, [])
    assert never["state"] == "NO_DATA" and alerts[0]["since"] is None


def test_a_feed_of_the_last_24_hours_is_starting_not_down_until_its_first_day_is_built():
    waiting = [gauge(f"P{i}", None, canyons=[i]) for i in range(3)]
    for g in waiting:
        g.collecting = True
    summary, _, alerts = H.judge(source(*waiting, source_id="rain:IPMA_"), DAY, {}, [])
    assert (summary["level"], summary["state"], alerts) == ("ok", "STARTING", [])
    # Without any hour kept it is still the failure it was.
    silent, _, alerts = H.judge(source(gauge("Q", None), source_id="rain:IPMA_"), DAY, {}, [])
    assert silent["state"] == "NO_DATA" and alerts


def test_the_rain_store_tells_which_gauges_keep_hours(tmp_path):
    from dcserver.predictions import rain_store as RS

    store = RS.RainStore(tmp_path, tmp_path / "rain.sqlite3", {})
    store.db.execute("INSERT INTO sample VALUES ('IPMA_1', 1000, 0.2)")
    store.stations = {"IPMA_": {"IPMA_1": {"label": "A"}, "IPMA_2": {"label": "B"}}}
    found = H.rain_sources({}, store, None, tmp_path)
    assert [(g.code, g.collecting) for g in found[0].gauges.values()] == [("IPMA_1", True), ("IPMA_2", False)]
    assert H.judge(found[0], DAY, {}, [])[0]["state"] == "STARTING"
    store.close()


def test_many_late_gauges_apart_from_each_other_are_a_delay_and_the_usual_delay_depends_on_the_network():
    late = [gauge(f"L{i}", 6, (40.0 + i * 2, 3.0)) for i in range(5)]
    summary, _, alerts = H.judge(source(*alps(5), *late), DAY, {}, [])
    assert summary["state"] == "PARTIAL" and alerts[0]["type"] == "PARTIAL" and alerts[0]["gauges"] == 5
    four_days = [gauge(f"E{i}", 4) for i in range(5)]
    assert H.judge(source(*four_days, source_id="rain:AEMET_"), DAY, {}, [])[0]["state"] == "OK"
    assert H.judge(source(*four_days, source_id="rain:ARPAL_"), DAY, {}, [])[0]["state"] == "DOWN"


def test_errors_of_the_run_are_given_to_their_source():
    report = {
        "riverGauges": {"gauges": 2, "errors": ["obs_elab: timeout"], "bafu": {"error": "boom"}, "arso": {"errors": []}},
        "saihRain": {"errors": ["no DC_SAIH_API_KEY"]},
        "catchUp": {"rainNetworks": {"arpal": {"errors": ["503"]}}},
        "gauges": {"errors": ["FR_06: timeout", "CHS_ABC: 404"]},
    }
    assert H.errors_of(report) == {
        "river:hubeau": ["obs_elab: timeout"], "river:bafu": ["boom"], "river:arso": [], "rain:SAIH_": ["no DC_SAIH_API_KEY"],
        "rain:ARPAL_": ["503"], "meteofrance": ["FR_06: timeout"], "meteoswiss": ["CHS_ABC: 404"],
    }


def test_the_last_day_seen_is_carried_and_the_weather_kept_between_full_runs(tmp_path):
    weather = ({"id": "openmeteo", "label": "Open-Meteo", "kind": "weather", "level": "bad", "state": "DOWN", "errors": []}, "n")
    H.write(tmp_path, AT, [source(*alps(9), gauge("OLD", 10), source_id="rain:ARPAL_")], {}, {}, weather)
    # The rain stores forget: the gauge comes back without any day.
    H.write(tmp_path, AT + 3600, [source(*alps(9), gauge("OLD", None), source_id="rain:ARPAL_")], {}, {})
    data = H.load(tmp_path)
    assert next(g for g in data["gauges"]["rain:ARPAL_"] if g["code"] == "OLD")["last"] == "2026-11-28"
    kept = next(s for s in data["sources"] if s["id"] == "openmeteo")
    assert kept["state"] == "DOWN" and kept["strip"].endswith("n") and len(kept["strip"]) == 30
    assert [a["source"] for a in data["alerts"]] == ["openmeteo"]


def french(code: str, last: date, hourly: bool = False) -> H.Gauge:
    found = H.Gauge(code, code, area="05", hourly=hourly)
    for ago in range(40):
        found.seen(epoch_day(last) - ago)
    return found


def automatic() -> list[H.Gauge]:
    return [french(f"F{i}", TODAY - timedelta(days=1), hourly=True) for i in range(20)]


def judged(*gauges: H.Gauge, today: int = DAY):
    summary, _, alerts = H.judge(source(*gauges, source_id="meteofrance"), today, {}, [])
    return summary, alerts


def test_meteo_france_gauges_sent_once_a_month_are_not_late():
    posts = [french(f"M{i}", date(2026, 11, 30)) for i in range(3)]
    summary, alerts = judged(*automatic(), *posts)
    assert (summary["state"], summary["late"], alerts) == ("OK", 0, [])
    # An automatic gauge, and a gauge stopped within a month, are late as before.
    assert judged(*automatic(), *(french(f"H{i}", date(2026, 11, 30), hourly=True) for i in range(3)))[0]["late"] == 3
    assert judged(*automatic(), *(french(f"W{i}", date(2026, 11, 29)) for i in range(3)))[0]["late"] == 3
    # 31 October is 38 days before 8 December: late three days later.
    october = [french(f"O{i}", date(2026, 10, 31)) for i in range(3)]
    assert judged(*automatic(), *october)[0]["late"] == 0
    assert judged(*automatic(), *october, today=DAY + 3)[0]["late"] >= 3
    # The monthly gauges alone do not show that the source still publishes.
    summary, alerts = judged(*posts)
    assert (summary["state"], alerts[0]["type"]) == ("DOWN", "DOWN")


def test_a_gauge_once_seen_in_an_hourly_file_stays_automatic(tmp_path):
    last = date(2026, 11, 30)
    for hourly in (True, False):
        H.write(tmp_path, AT, [source(*automatic(), french("A", last, hourly), source_id="meteofrance")], {}, {})
    found = next(g for g in H.load(tmp_path)["gauges"]["meteofrance"] if g["code"] == "A")
    assert found["state"] == "late" and found["hourly"] is True


def test_meteo_france_and_meteoswiss_are_read_from_their_files(tmp_path):
    yesterday = str(DAY - 1)
    (tmp_path / "FR_06_2026-12-08.json").write_text(json.dumps({"table": {"06001": {str(DAY - 2): 1.0}}}))
    (tmp_path / "FRH_06_2026-12-08.json").write_text(json.dumps({"table": {"06002": 3.5}}))
    (tmp_path / "CHS_ABC_2026-12-08.json").write_text(json.dumps({"table": {yesterday: 0.0}}))
    found = H.rain_sources({1: ["06001", "06002", "06003", "CHS_ABC"], 2: ["06001"]}, None, None, tmp_path)
    french, swiss = found
    assert [(g.code, g.last, sorted(g.canyons)) for g in french.gauges.values()] == [
        ("06001", DAY - 2, [1, 2]), ("06002", DAY - 1, [1]), ("06003", None, [1])]
    assert [g.hourly for g in french.gauges.values()] == [False, True, False]
    assert swiss.gauges["CHS_ABC"].last == DAY - 1 and swiss.gauges["CHS_ABC"].hourly is None


def test_river_gauges_are_read_from_the_store_and_the_asset(tmp_path):
    repo = tmp_path / "repo"
    (repo / "modele_statistique").mkdir(parents=True)
    (repo / "modele_statistique" / "river_gauges.json").write_text(json.dumps({
        "stations": {"40120001": {"label": "Marsouins", "latitude": -21.0, "longitude": 55.6, "recentStart": DAY - 20, "recent": [0.1, None]}},
        "canyons": {"7": {"code": "40120001"}},
        "display": {"8": [{"code": "40120001"}]},
    }))
    rivers = RiverGauges(repo, tmp_path / "rivers.sqlite3")
    rivers.put_daily("40120001", DAY - 8, 1.0, "QmnJ")
    found = next(s for s in H.river_sources(rivers, DAY) if s.id == "river:hubeau")
    marsouins = found.gauges["40120001"]
    assert (marsouins.last, sorted(marsouins.days), sorted(marsouins.canyons)) == (DAY - 8, [DAY - 20, DAY - 8], [7, 8])
    # Late, with the stand-in of La Réunion measuring: shown by the app, for the same canyons.
    rivers.put_latest("VCR_40120001", int(AT), 2.0, None)
    by_id = {s.id: s for s in H.river_sources(rivers, DAY)}
    assert by_id["river:hubeau"].gauges["40120001"].relay == "Vigicrues Réunion"
    assert sorted(by_id["river:vigicrues_reunion"].gauges["VCR_40120001"].canyons) == [7, 8]
    rivers.put_latest("40120001", int(AT), 2.0, None)
    assert next(s for s in H.river_sources(rivers, DAY) if s.id == "river:hubeau").gauges["40120001"].last == DAY
    rivers.close()


def test_the_full_run_writes_the_file_the_page_reads(job_settings):
    now = datetime.fromtimestamp(NOW, timezone.utc)
    report = J.run(job_settings, sources=sources(FakeOpenMeteo(), [], hubeau=FakeHubEau(1500.0)))
    assert "error" not in report["health"], report["health"]
    page = admin_sources.summary(job_settings, now + timedelta(hours=1))
    by_id = {s["id"]: s for s in page["sources"]}
    assert not page["stale"] and {"river:hubeau", "meteofrance", "openmeteo", "site"} <= by_id.keys()
    assert by_id["openmeteo"]["state"] == "OK" and by_id["openmeteo"]["total"] <= len(CANYONS)
    assert by_id["site"]["state"] == "OK"
    # Hub'Eau answered every gauge; the Météo-France files are not there in this test.
    assert by_id["river:hubeau"]["state"] == "OK"
    assert by_id["meteofrance"]["state"] == "NO_DATA"
    detail = admin_sources.detail(job_settings, "river:hubeau")
    assert detail["gauges"] and detail["source"]["id"] == "river:hubeau"
    assert admin_sources.detail(job_settings, "river:nowhere") is None
    late = admin_sources.summary(job_settings, now + timedelta(hours=9))
    assert late["stale"] and late["alerts"][0]["type"] == "STALE"


def test_a_partial_run_leaves_the_file_alone(job_settings):
    report = J.run(job_settings, ids=[2268], sources=sources(FakeOpenMeteo(), []))
    assert "health" not in report and H.load(job_settings.data_dir / "predictions") == {}


def test_the_admin_serves_the_sources_to_a_signed_in_operator(tunnel, admin_settings):  # noqa: F811
    assert tunnel.get("/admin/api/sources", headers=PAGE).status_code == 401
    assert login(tunnel).status_code == 200
    assert tunnel.get("/admin/api/sources", headers=PAGE).json()["computedAt"] is None
    H.write(admin_settings.data_dir / "predictions", datetime.now(timezone.utc).timestamp(), [source(gauge("N", None))], {}, {})
    assert tunnel.get("/admin/api/sources", headers=PAGE).json()["alerts"][0]["type"] == "NO_DATA"
    assert tunnel.get("/admin/api/status", headers=PAGE).json()["sourceAlerts"] == 1
    assert tunnel.get("/admin/api/sources/river:hubeau", headers=PAGE).json()["gauges"][0]["code"] == "N"
    assert tunnel.get("/admin/api/sources/nothing", headers=PAGE).status_code == 404
