"""River gauges of the predictions job (Hub'Eau daily means and real-time observations)."""
from __future__ import annotations

import json
import math
from datetime import date, datetime, timedelta, timezone

from dcserver.predictions import live_rivers as LR
from dcserver.predictions import river_gauges as RGS

NOW = datetime(2026, 12, 2, 7, 0, tzinfo=timezone.utc).timestamp()
CODE = "Y6424010"


def write_asset(repo, show=True):
    asset = repo / "modele_statistique" / "river_gauges.json"
    asset.parent.mkdir(parents=True)
    asset.write_text(json.dumps({
        "stations": {CODE: {"label": "L'Esteron à Sigale [Pont du Coude]", "river": "L'Esteron", "latitude": 43.86, "longitude": 6.96,
                            "influence": 1, "seriesEnd": "2026-11-27", "recentStart": 20540, "recent": [-0.2, None, -0.3], "areaKm2": 261.87, "monthMean": [0.0] * 12, "monthStd": [1.0] * 12}},
        "canyons": {"2223": {"code": CODE, "kind": "downstream", "areaKm2": 157.9, "gaugeAreaKm2": 261.87, "pathKm": 6.1, "distKm": 3.9,
                             "agreement": {"count": 510, "rho": 0.55, "auc": 0.8}, "show": show,
                             "ranges": {"CORRECT": [0.6, 0.9, 1.3, 120]}, "flows": {"20000": -0.5}}},
    }))


class FakeHubEau:
    def __init__(self):
        self.calls = []

    def __call__(self, url, params):
        self.calls.append((url.rsplit("/", 1)[-1], dict(params)))
        if url.endswith("/obs_elab"):
            # QmnJ published up to 30 November (1 December is not yet), under the site and its station.
            rows = []
            for day in ("2026-11-28", "2026-11-29", "2026-11-30"):
                for station in (None, "Y642401001"):
                    rows.append({"code_site": CODE, "code_station": station, "date_obs_elab": day, "resultat_obs_elab": 6656.0})
            return {"count": len(rows), "data": rows}
        rows = []
        start = datetime(2026, 11, 30, tzinfo=timezone.utc)
        for quarter in range(0, (2 * 24 + 6) * 4 + 1):
            moment = start + timedelta(minutes=15 * quarter)
            litres = 5000.0 if moment.date().day == 1 else 6000.0
            if moment.date().day == 2:
                litres = 5400.0
            rows.append({"code_site": CODE, "code_station": None, "date_obs": moment.strftime("%Y-%m-%dT%H:%M:%SZ"), "resultat_obs": litres})
        return {"count": len(rows), "data": rows}


class PagedHubEau:
    """FakeHubEau answering [size] rows per page, the next one behind a cursor (failing from [fail_from])."""

    def __init__(self, size, fail_from=None):
        self.calls = []
        self.size = size
        self.fail_from = fail_from
        self.full = FakeHubEau()

    def __call__(self, url, params):
        self.calls.append((url.rsplit("/", 1)[-1], dict(params)))
        start = int(params.get("cursor", 0))
        if self.fail_from is not None and start >= self.fail_from:
            raise OSError("timed out")
        everything = self.full(url, {k: v for k, v in params.items() if k != "cursor"})
        rows = everything["data"][start:start + self.size]
        more = start + self.size < len(everything["data"])
        following = f"{url}?code_entite=x&cursor={start + self.size}&size={self.size}" if more else None
        return {"count": everything["count"], "first": url, "next": following, "data": rows}


def test_refresh_keeps_daily_means_yesterday_from_real_time_and_the_latest_value(tmp_path):
    write_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "data" / "river-gauges.sqlite3")
    fake = FakeHubEau()
    report = gauges.refresh(fake, NOW)

    assert report["calls"] == 2 and not report["errors"]
    # QmnJ read from seriesEnd minus the days read again.
    assert fake.calls[0][1]["date_debut_obs_elab"] == "2026-11-20"
    assert fake.calls[0][1]["code_entite"] == CODE
    assert gauges.daily_m3s(CODE, RGS.epoch_day(datetime(2026, 11, 30).date())) == 6.656
    # 1 December has no QmnJ yet: the mean of its real-time observations (UTC day).
    assert gauges.daily_m3s(CODE, RGS.epoch_day(datetime(2026, 12, 1).date())) == 5.0
    assert report["fromRealtime"] == 1 and report["withYesterday"] == 1
    latest = gauges.latest(CODE)
    assert latest.q_m3s == 5.4 and latest.q_24h_before == 5.0
    assert latest.at == int(datetime(2026, 12, 2, 6, 0, tzinfo=timezone.utc).timestamp())

    flows = gauges.log_flows(2223)
    assert flows[20000] == -0.5
    assert flows[20540] == -0.2 and 20541 not in flows and flows[20542] == -0.3
    assert math.isclose(flows[RGS.epoch_day(datetime(2026, 12, 1).date())], math.log(5.0))

    # The published QmnJ replaces the real-time mean; the next read starts from the last day kept.
    fake.calls.clear()
    gauges.db.execute("INSERT OR REPLACE INTO daily VALUES (?, ?, ?, 'QmnJ')", (CODE, RGS.epoch_day(datetime(2026, 12, 1).date()), 5.844))
    gauges.refresh(fake, NOW)
    assert fake.calls[0][1]["date_debut_obs_elab"] == "2026-11-24"
    assert gauges.daily_m3s(CODE, RGS.epoch_day(datetime(2026, 12, 1).date())) == 5.844


def test_published_gauge_of_a_canyon(tmp_path):
    write_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    assert gauges.published(2223, datetime(2026, 12, 2).date(), NOW) is None  # nothing measured yet
    gauges.refresh(FakeHubEau(), NOW)

    shown = gauges.published(2223, datetime(2026, 12, 2).date(), NOW)
    assert shown["name"].startswith("L'Esteron") and shown["kind"] == "downstream" and shown["km"] == 6.1
    assert shown["q"] == 5.4 and shown["q24h"] == 5.0 and shown["qYesterday"] == 5.0
    assert shown["ranges"] == {"CORRECT": [0.6, 0.9, 1.3, 120]}
    assert shown["zones"] == []
    # The 13 days before today: measured up to yesterday, the earlier ones from the asset, else none.
    assert shown["historyFrom"] == RGS.epoch_day(datetime(2026, 11, 19).date()) and len(shown["history"]) == 13
    assert shown["history"][-1] == shown["qYesterday"] and shown["history"][-4:-1] == [6.656, 6.656, 6.656]
    assert gauges.published(1, datetime(2026, 12, 2).date(), NOW) is None
    # A measure older than a day is not shown as the current flow.
    later = gauges.published(2223, datetime(2026, 12, 4).date(), NOW + 3 * 86400)
    assert later is None


def test_a_gauge_not_shown_still_feeds_the_model(tmp_path):
    write_asset(tmp_path, show=False)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    gauges.refresh(FakeHubEau(), NOW)
    assert gauges.published(2223, datetime(2026, 12, 2).date(), NOW) is None
    assert gauges.log_flows(2223)


def add_display(repo, entries):
    asset = repo / "modele_statistique" / "river_gauges.json"
    payload = json.loads(asset.read_text())
    payload["stations"]["SILENT"] = {**payload["stations"][CODE], "label": "Silent"}
    payload["stations"][CODE]["usual"] = [0.5, 1.0, 4.0, 9.0]
    payload["display"] = {"2223": entries, "7": [dict(entries[-1], kind="neighbour", areaKm2=0.0, distKm=12.5, pathKm=None)]}
    asset.write_text(json.dumps(payload))


def shown_entry(code, **fields):
    return {"code": code, "kind": "downstream", "areaKm2": 100.0, "gaugeAreaKm2": 260.0, "pathKm": 6.1, "distKm": 3.9,
            "zones": [], "ranges": {}, **fields}


def test_the_first_gauge_of_the_display_that_measures_is_published(tmp_path):
    write_asset(tmp_path, show=False)
    # 28 November is in the asset's reports; 1 December is measured by the server since.
    november, december = RGS.epoch_day(datetime(2026, 11, 28).date()), RGS.epoch_day(datetime(2026, 12, 1).date())
    add_display(tmp_path, [shown_entry("SILENT"), shown_entry(CODE, reports=[[november, 2, 1.25]])])
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    gauges.refresh(FakeHubEau(), NOW)
    today = datetime(2026, 12, 2).date()

    shown = gauges.published(2223, today, NOW, [(november, 2), (december, 3), (RGS.epoch_day(today), 4)])
    assert shown["code"] == CODE
    # Without zones: the usual flows, the asset's report and the later one with its day's flow.
    assert shown["usual"] == [0.5, 1.0, 4.0, 9.0]
    assert shown["reports"] == [[november, "CORRECT", 1.25], [december, "GROS", 5.0]]
    # A neighbouring river: its distance as the crow flies, no area ratio without the canyon's area.
    near = gauges.published(7, today, NOW)
    assert near["kind"] == "neighbour" and near["km"] == 12.5 and near["areaRatio"] is None
    # The canyon the display leaves out shows nothing.
    assert gauges.published(1, today, NOW) is None


def test_a_preferred_neighbour_is_published_first_and_the_own_gauge_kept_apart(tmp_path):
    write_asset(tmp_path)
    add_display(tmp_path, [shown_entry(CODE)])
    asset = tmp_path / "modele_statistique" / "river_gauges.json"
    payload = json.loads(asset.read_text())
    payload["preferred"] = {"2223": shown_entry(CODE, kind="neighbour", distKm=8.0, pathKm=None)}
    asset.write_text(json.dumps(payload))
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    gauges.refresh(FakeHubEau(), NOW)
    today = datetime(2026, 12, 2).date()

    assert gauges.published(2223, today, NOW)["kind"] == "neighbour"
    assert gauges.published(2223, today, NOW, own_stream=True)["kind"] == "downstream"


def test_a_gauge_with_zones_needs_no_usual_flows_nor_reports(tmp_path):
    write_asset(tmp_path)
    zones = [{"low": "FILET", "high": "FILET", "from": 0.1, "to": 1.0}]
    add_display(tmp_path, [shown_entry(CODE, zones=zones)])
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    gauges.refresh(FakeHubEau(), NOW)

    shown = gauges.published(2223, datetime(2026, 12, 2).date(), NOW)
    assert shown["zones"] == zones and "usual" not in shown and "reports" not in shown


def test_without_asset_nothing_is_read(tmp_path):
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    calls = []
    report = gauges.refresh(lambda url, params: calls.append(url) or {"data": []}, NOW)
    assert report["gauges"] == 0 and not calls
    assert gauges.link(2223) is None and gauges.log_flows(2223) == {}


def test_a_batch_larger_than_a_page_is_read_page_after_page(tmp_path):
    write_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    fake = PagedHubEau(size=60)  # 217 real-time rows: 4 pages
    report = gauges.refresh(fake, NOW)

    realtime = [params for path, params in fake.calls if path == "observations_tr"]
    assert len(realtime) == 4 and "cursor" not in realtime[0] and realtime[1]["cursor"] == "60"
    assert realtime[3]["code_entite"] == CODE and realtime[3]["grandeur_hydro"] == "Q"
    assert report["calls"] == 5 and report["truncated"] == 0 and not report["errors"]
    latest = gauges.latest(CODE)
    assert latest.q_m3s == 5.4 and latest.q_24h_before == 5.0
    assert gauges.daily_m3s(CODE, RGS.epoch_day(date(2026, 12, 1))) == 5.0


def test_a_batch_beyond_the_pages_or_a_failed_page_keeps_the_rows_read(tmp_path):
    write_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    report = gauges.refresh(PagedHubEau(size=40), NOW)  # 6 pages, 5 read
    assert report["truncated"] == 1 and report["calls"] == 1 + RGS.HUBEAU.MAX_PAGES and not report["errors"]
    assert gauges.latest(CODE).at == int(datetime(2026, 12, 2, 1, 45, tzinfo=timezone.utc).timestamp())  # row 200

    gauges = RGS.RiverGauges(tmp_path, tmp_path / "other.sqlite3")
    report = gauges.refresh(PagedHubEau(size=100, fail_from=100), NOW)
    assert report["truncated"] == 1 and len(report["errors"]) == 1 and "timed out" in report["errors"][0]
    assert gauges.latest(CODE) is not None


def test_real_time_is_read_since_yesterday_or_over_the_last_25_hours(tmp_path):
    write_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    fake = FakeHubEau()

    def since():
        return [params for path, params in fake.calls if path == "observations_tr"][-1]["date_debut_obs"]

    gauges.refresh(fake, NOW)  # 07:00 UTC: all of yesterday
    assert since() == "2026-12-01T00:00:00Z"
    gauges.refresh(fake, datetime(2026, 12, 2, 0, 20, tzinfo=timezone.utc).timestamp())  # the 00:20 run
    assert since() == "2026-11-30T23:00:00Z"


# SAIH Ebro (Open Data API, Spanish local times)

SAIH = "A091"
SIGNAL = "A091G65QRIO1"
MADRID = RGS.SAIH.ZONE


def write_saih_asset(repo):
    asset = repo / "modele_statistique" / "river_gauges.json"
    asset.parent.mkdir(parents=True)
    asset.write_text(json.dumps({
        "stations": {SAIH: {"provider": "saih", "signal": SIGNAL, "label": "Río Alcanadre en Lascellas", "river": "Alcanadre",
                            "latitude": 42.05, "longitude": -0.08, "influence": None, "seriesEnd": "2026-11-28",
                            "recentStart": 20540, "recent": [0.5], "areaKm2": 501.0, "monthMean": [0.0] * 12, "monthStd": [1.0] * 12}},
        "canyons": {"2551": {"code": SAIH, "kind": "downstream", "areaKm2": 17.3, "gaugeAreaKm2": 501.0, "pathKm": 32.9, "distKm": 20.0,
                             "agreement": {"count": 300, "rho": 0.5, "auc": 0.9}, "show": True, "ranges": {}, "flows": {}}},
    }))


class FakeSaih:
    """Quarter-hour values: 2.0 m³/s on 29 November, 3.0 on 30 November, 4.0 from 1 December (local days)."""

    def __init__(self, fail=False):
        self.calls = []
        self.fail = fail

    @staticmethod
    def value(moment):
        return {29: 2.0, 30: 3.0}.get(moment.day, 4.0) if moment.month == 11 else 4.0 + (moment.day == 2 and moment.hour >= 6)

    def __call__(self, url, params):
        assert url == RGS.SAIH.API and params["apikey"] == "secret-key"
        self.calls.append(dict(params))
        if self.fail:
            raise OSError("refused for secret-key")
        if "inicio" not in params:
            return [{"senal": SIGNAL, "fecha": "2026-12-02 07:45:00", "valor": 5.0, "unidades": "m³/s"},
                    {"senal": "OTHER", "fecha": "2026-12-02 07:45:00", "valor": 1.0}]
        start = datetime.strptime(params["inicio"], "%Y-%m-%dT%H:%M:%S")
        rows = []
        for quarter in range(96):
            moment = start + timedelta(minutes=15 * quarter)
            rows.append({"senal": SIGNAL, "fecha": moment.strftime("%Y-%m-%d %H:%M:%S"), "valor": self.value(moment)})
        return {"info": "solo se muestran las 24 horas siguientes", "senales": rows}


def test_saih_gauges_are_read_from_the_open_data_api(tmp_path):
    write_saih_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    fake, pauses = FakeSaih(), []
    report = gauges.refresh(fake, NOW, "secret-key", pauses.append)  # 08:00 in Madrid

    saih = report["saih"]
    assert report["calls"] == 0 and saih["calls"] == 5 and not saih["errors"]
    # Never faster than 5 calls a minute.
    assert pauses == [RGS.SAIH.CALL_GAP_S] * 4
    assert fake.calls[0] == {"senal": SIGNAL, "apikey": "secret-key"}
    # The 24 hours before the run, from 07:00 local the day before.
    assert fake.calls[1]["inicio"] == "2026-12-01T07:00:00"
    # The local days after seriesEnd (28 November), the latest first.
    assert [c["inicio"] for c in fake.calls[2:]] == ["2026-12-01T00:00:00", "2026-11-30T00:00:00", "2026-11-29T00:00:00"]
    assert saih["days"] == ["2026-12-01", "2026-11-30", "2026-11-29"] and saih["missingDays"] == 0

    latest = gauges.latest(SAIH)
    assert latest.q_m3s == 5.0 and latest.q_24h_before == 4.0
    assert latest.at == int(datetime(2026, 12, 2, 7, 45, tzinfo=MADRID).timestamp())
    assert gauges.daily_m3s(SAIH, RGS.epoch_day(date(2026, 11, 29))) == 2.0
    assert gauges.daily_m3s(SAIH, RGS.epoch_day(date(2026, 12, 1))) == 4.0
    flows = gauges.log_flows(2551)
    assert math.isclose(flows[RGS.epoch_day(date(2026, 11, 30))], math.log(3.0))

    shown = gauges.published(2551, date(2026, 12, 2), NOW)
    assert shown["source"] == "saih" and shown["q"] == 5.0 and shown["qYesterday"] == 4.0 and shown["km"] == 32.9

    # The days read are not read again: the next run only reads the latest values.
    fake.calls.clear()
    report = gauges.refresh(fake, NOW + 3600, "secret-key", pauses.append)
    assert len(fake.calls) == 2 and "days" not in report["saih"]


def test_saih_days_are_caught_up_a_few_per_run_and_failures_hide_the_key(tmp_path):
    write_saih_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    later = datetime(2026, 12, 20, 8, 0, tzinfo=timezone.utc).timestamp()
    report = gauges.refresh(FakeSaih(), later, "secret-key")
    assert len(report["saih"]["days"]) == RGS.SAIH.GAUGE_DAYS_PER_RUN and report["saih"]["days"][0] == "2026-12-19"
    assert report["saih"]["missingDays"] == 21 - RGS.SAIH.GAUGE_DAYS_PER_RUN

    gauges = RGS.RiverGauges(tmp_path, tmp_path / "other.sqlite3")
    report = gauges.refresh(FakeSaih(fail=True), NOW, "secret-key")
    assert report["saih"]["calls"] == 2 and len(report["saih"]["errors"]) == 2
    assert all("secret-key" not in error and "<key>" in error for error in report["saih"]["errors"])
    assert gauges.latest(SAIH) is None


def test_saih_day_without_a_mean_is_asked_again_and_gaps_are_tolerated(tmp_path):
    write_saih_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")

    class Late(FakeSaih):
        """1 December: nothing yet at the first run, then one quarter hour in two."""

        arrived = False

        def __call__(self, url, params):
            answer = super().__call__(url, params)
            if params.get("inicio") == "2026-12-01T00:00:00":
                answer["senales"] = answer["senales"][::2] if self.arrived else answer["senales"][:40]
            return answer

    fake = Late()
    yesterday = RGS.epoch_day(date(2026, 12, 1))
    gauges.refresh(fake, NOW, "secret-key")
    assert gauges.daily_m3s(SAIH, yesterday) is None
    fake.arrived = True
    fake.calls.clear()
    report = gauges.refresh(fake, NOW + 3600, "secret-key")
    # Only the day still without a mean, besides the latest values and the 24 hours before.
    assert report["saih"]["askedAgain"] == ["2026-12-01"] and len(fake.calls) == 3
    assert gauges.daily_m3s(SAIH, yesterday) == 4.0


def test_saih_gauges_without_a_key_are_left_alone(tmp_path):
    write_saih_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    calls = []
    report = gauges.refresh(lambda url, params: calls.append(url), NOW)
    assert not calls and report["saih"]["errors"] == ["no DC_SAIH_API_KEY"]
    assert gauges.published(2551, date(2026, 12, 2), NOW) is None


BAFU_CODE = "2086"
ZURICH = RGS.BAFU.ZONE


def write_bafu_asset(repo):
    asset = repo / "modele_statistique" / "river_gauges.json"
    asset.parent.mkdir(parents=True)
    asset.write_text(json.dumps({
        "stations": {BAFU_CODE: {"provider": "bafu", "label": "Brenno - Loderio", "river": "Brenno", "latitude": 46.38, "longitude": 8.97,
                                 "influence": None, "seriesEnd": "2026-11-28", "recentStart": 20540, "recent": [0.5], "areaKm2": 397.0,
                                 "monthMean": [0.0] * 12, "monthStd": [1.0] * 12}},
        "canyons": {"3001": {"code": BAFU_CODE, "kind": "downstream", "areaKm2": 12.0, "gaugeAreaKm2": 397.0, "pathKm": 8.5, "distKm": 6.0,
                             "agreement": {"count": 40, "rho": 0.5, "auc": 0.9}, "show": True, "ranges": {}, "flows": {}}},
    }))


class FakeBafu:
    """Daily means 2.0 m³/s (local days up to 30 November, 1 December not published yet), hourly means
    3.0 on 1 December and 5.0 on 2 December (local), live values 6.0."""

    def __init__(self, fail=False):
        self.queries = []
        self.fail = fail

    def __call__(self, url, body):
        assert url == RGS.BAFU.API
        query = body["query"]
        self.queries.append(query)
        if self.fail:
            raise OSError("refused")
        since = datetime.fromisoformat(query.split('_gte: "')[1].split('"')[0].replace("Z", "+00:00"))
        if "data_1day_mean" in query:
            rows, day = [], since.astimezone(ZURICH).date()
            while day <= date(2026, 11, 30):
                start = datetime.combine(day, datetime.min.time(), ZURICH).astimezone(timezone.utc)
                rows.append({"timestamp": start.strftime("%Y-%m-%dT%H:%M:%SZ"), "value": 2.0, "station": {"no": BAFU_CODE}})
                day += timedelta(days=1)
            return {"data": {"water": {"observations": {"data_1day_mean": rows}}}}
        if "data_1hour_mean" in query:
            rows, moment = [], since
            while moment < datetime.fromtimestamp(NOW, timezone.utc) - timedelta(hours=2):
                value = 3.0 if moment.astimezone(ZURICH).day == 1 else 5.0
                rows.append({"timestamp": moment.strftime("%Y-%m-%dT%H:%M:%SZ"), "value": value, "station": {"no": BAFU_CODE}})
                moment += timedelta(hours=1)
            return {"data": {"water": {"observations": {"data_1hour_mean": rows}}}}
        return {"data": {"water": {"observations": {"data_live": [
            {"timestamp": "2026-12-02T06:40:00Z", "value": 6.0, "stationNo": BAFU_CODE},
            {"timestamp": "2026-12-02T06:30:00Z", "value": 5.5, "stationNo": BAFU_CODE}]}}}}


def test_bafu_gauges_are_read_from_the_graphql_api(tmp_path):
    write_bafu_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    fake = FakeBafu()
    report = gauges.refresh(lambda url, params: None, NOW, bafu=RGS.BAFU.BafuClient(fake))  # 08:00 in Zurich

    bafu = report["bafu"]
    assert bafu["calls"] == 3 and not bafu["errors"] and bafu["latest"] == 1 and bafu["withYesterday"] == 1
    # Daily means from seriesEnd minus the days read again, hourly means since yesterday's local midnight.
    assert '_gte: "2026-11-20T23:00:00Z"' in fake.queries[0]
    assert '_gte: "2026-11-30T23:00:00Z"' in fake.queries[1]
    assert gauges.daily_m3s(BAFU_CODE, RGS.epoch_day(date(2026, 11, 30))) == 2.0
    # Yesterday (1 December) from the hourly means while its daily mean is not published.
    assert gauges.daily_m3s(BAFU_CODE, RGS.epoch_day(date(2026, 12, 1))) == 3.0
    latest = gauges.latest(BAFU_CODE)
    assert latest.q_m3s == 6.0 and latest.at == int(datetime(2026, 12, 2, 6, 40, tzinfo=timezone.utc).timestamp())
    assert latest.q_24h_before == 3.0
    assert math.isclose(gauges.log_flows(3001)[RGS.epoch_day(date(2026, 11, 29))], math.log(2.0))

    shown = gauges.published(3001, date(2026, 12, 2), NOW)
    assert shown["source"] == "bafu" and shown["q"] == 6.0 and shown["qYesterday"] == 3.0


def test_bafu_failures_and_missing_post_access_leave_the_gauges_unread(tmp_path):
    write_bafu_asset(tmp_path)
    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    report = gauges.refresh(lambda url, params: None, NOW)
    assert report["bafu"]["errors"] == ["no POST access"]
    report = gauges.refresh(lambda url, params: None, NOW, bafu=RGS.BAFU.BafuClient(FakeBafu(fail=True)))
    assert report["bafu"]["calls"] == 3 and len(report["bafu"]["errors"]) == 3
    assert gauges.latest(BAFU_CODE) is None and gauges.published(3001, date(2026, 12, 2), NOW) is None


ACA_CODE = "EA116"


def test_aca_gauges_read_the_daily_means_since_the_last_one_kept(tmp_path):
    asset = tmp_path / "modele_statistique" / "river_gauges.json"
    asset.parent.mkdir(parents=True)
    asset.write_text(json.dumps({
        "stations": {ACA_CODE: {"provider": "aca", "variable": "4654648", "label": "Brugent - Amer", "river": "Brugent",
                                "latitude": 42.0, "longitude": 2.6, "influence": None, "seriesEnd": "2026-11-28", "recentStart": 20540,
                                "recent": [0.5], "areaKm2": 100.0, "monthMean": [0.0] * 12, "monthStd": [1.0] * 12}},
        "canyons": {"4001": {"code": ACA_CODE, "kind": "downstream", "areaKm2": 10.0, "gaugeAreaKm2": 100.0, "pathKm": 5.0, "distKm": 4.0,
                             "agreement": {"count": 40, "rho": 0.5, "auc": 0.9}, "show": True, "ranges": {}, "flows": {}}},
    }))
    calls = []

    def fake(url, params):
        calls.append((url, params))
        assert url == RGS.ACA.API
        return [{"codi_estacio": ACA_CODE, "codi_variable": "4654648", "dia": "2026-11-30T00:00:00.000", "valor": "0.4"},
                {"codi_estacio": ACA_CODE, "codi_variable": "4654648", "dia": "2026-12-01T00:00:00.000", "valor": "0.6"},
                {"codi_estacio": ACA_CODE, "codi_variable": "999", "dia": "2026-12-01T00:00:00.000", "valor": "9.0"}]

    gauges = RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")
    report = gauges.refresh(fake, NOW)
    aca = report["aca"]
    assert aca["calls"] == 1 and aca["values"] == 2 and aca["withYesterday"] == 1 and not aca["errors"]
    # From seriesEnd minus the days read again; the other variable of the station is left out.
    assert "dia >= '2026-11-21T00:00:00'" in calls[0][1]["$where"] and "'EA116'" in calls[0][1]["$where"]
    assert gauges.daily_m3s(ACA_CODE, RGS.epoch_day(date(2026, 12, 1))) == 0.6
    shown = gauges.published(4001, date(2026, 12, 2), NOW)
    assert shown["source"] == "aca" and shown["q"] is None and shown["qYesterday"] == 0.6


def merged_gauges(tmp_path, *writers):
    """The gauges of several of the tests' assets in one."""
    stations: dict = {}
    for index, writer in enumerate(writers):
        repo = tmp_path / f"asset{index}"
        writer(repo)
        stations |= json.loads((repo / "modele_statistique" / "river_gauges.json").read_text())["stations"]
    asset = tmp_path / "modele_statistique" / "river_gauges.json"
    asset.parent.mkdir()
    asset.write_text(json.dumps({"stations": stations, "canyons": {}}))
    return RGS.RiverGauges(tmp_path, tmp_path / "river-gauges.sqlite3")


def refresh_live(gauges, hubeau, saih=None, bafu=None):
    return LR.refresh(gauges, lambda url, params: (saih if url == RGS.SAIH.API else hubeau)(url, params), NOW,
                      saih=RGS.SAIH.SaihClient(saih, "secret-key", lambda s: None), bafu=RGS.BAFU.BafuClient(bafu), net=None)


def test_the_latest_values_are_read_without_the_daily_means(tmp_path):
    gauges = merged_gauges(tmp_path, write_asset, write_saih_asset, write_bafu_asset)
    hubeau, saih, bafu = FakeHubEau(), FakeSaih(), FakeBafu()
    report = refresh_live(gauges, hubeau, saih, bafu)

    assert set(report) == {"hubeau", "saih", "bafu"} and not any(r["errors"] for r in report.values())
    # Two short windows of real-time observations, never the daily means.
    assert [name for name, _ in hubeau.calls] == ["observations_tr"] * 2
    assert len(saih.calls) == 2 and len(bafu.queries) == 2 and not any("data_1day_mean" in q for q in bafu.queries)
    assert gauges.db.execute("SELECT COUNT(*) FROM daily").fetchone() == (0,)

    published = LR.payload(gauges, NOW)
    assert published["schema"] == 1 and set(published["gauges"]) == {CODE, SAIH, BAFU_CODE}
    assert published["gauges"][CODE] == [int(datetime(2026, 12, 2, 6, 0, tzinfo=timezone.utc).timestamp()), 5.4, 5.0]
    assert published["gauges"][SAIH][1:] == [5.0, 4.0]
    assert published["gauges"][BAFU_CODE][1:] == [6.0, 3.0]
    # A day later nothing of it is "now".
    assert LR.payload(gauges, NOW + 2 * 86400)["gauges"] == {}
    gauges.close()


def test_a_provider_that_fails_keeps_its_values_and_does_not_stop_the_others(tmp_path):
    gauges = merged_gauges(tmp_path, write_asset, write_saih_asset)
    gauges.put_latest(SAIH, int(NOW) - 7200, 2.0, None)
    report = refresh_live(gauges, FakeHubEau(), FakeSaih(fail=True))
    assert report["saih"]["errors"] and not report["hubeau"]["errors"]
    published = LR.payload(gauges, NOW)["gauges"]
    assert published[SAIH] == [int(NOW) - 7200, 2.0, None] and CODE in published
    gauges.close()
