from __future__ import annotations

import gzip
import json
import math
import sqlite3
from dataclasses import replace
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

import numpy as np
import pytest

from dcserver import manifest
from dcserver.predictions import job as J
from dcserver.predictions import journal as JL
from dcserver.predictions import review as RV
from dcserver.predictions import weather as W
from dcserver.predictions.gauges import parse_meteo_france_hourly

REPO = Path(__file__).resolve().parents[2]
HTML = REPO / "core/data/src/test/resources/html"
NOW = datetime(2026, 11, 25, 6, 45, tzinfo=timezone.utc).timestamp()
# Canyons of the lookups with reports, neighbours and rain gauges; two share a grid cell.
CANYONS = {
    23222: (45.20, 6.40, 1500.0),
    23223: (45.21, 6.41, 1100.0),
    2268: (43.90, 7.10, 600.0),
}


def cell_of(latitude: float, longitude: float) -> tuple[float, float]:
    return round(latitude * 4) / 4, round(longitude * 4) / 4


def elevation_of(latitude: float, longitude: float) -> float:
    for lat, lon, elevation in CANYONS.values():
        if abs(lat - latitude) < 1e-6 and abs(lon - longitude) < 1e-6:
            return elevation
    raise AssertionError(f"unexpected point {latitude},{longitude}")


class FakeOpenMeteo:
    """Open-Meteo answering a point with its cell's values, the temperature brought to the point."""

    def __init__(self, now: float = NOW) -> None:
        self.calls: list[tuple[str, dict]] = []
        self.now = now

    def __call__(self, url: str, params: dict) -> dict:
        self.calls.append((url, params))
        latitude, longitude = params["latitude"], params["longitude"]
        cell = cell_of(latitude, longitude)
        elevation = elevation_of(latitude, longitude)
        if "start_date" in params:
            first, last = date.fromisoformat(params["start_date"]), date.fromisoformat(params["end_date"])
        else:
            today = datetime.fromtimestamp(self.now, timezone.utc).date()
            first = today - timedelta(days=params.get("past_days", 0))
            last = today + timedelta(days=params["forecast_days"] - 1)
        days = [first + timedelta(days=i) for i in range((last - first).days + 1)]
        rain = [round(4 + 4 * math.sin(d.toordinal() / 3.0 + cell[0]), 1) if d.toordinal() % 3 else 0.0 for d in days]
        temp = [round(12 + 8 * math.sin((d.timetuple().tm_yday - 110) / 58.0) - 0.0065 * elevation, 1) for d in days]
        daily = {"time": [d.isoformat() for d in days], "precipitation_sum": rain}
        if "temperature_2m_mean" in params["daily"]:
            daily["temperature_2m_mean"] = temp
        return {"latitude": cell[0], "longitude": cell[1], "elevation": elevation, "timezone": "Europe/Paris", "daily": daily}


class FakeHubEau:
    """Hub'Eau answering every gauge asked with [litres] per second (no value at all when None)."""

    def __init__(self, litres: float | None = None) -> None:
        self.calls: list[tuple[str, dict]] = []
        self.litres = litres

    def __call__(self, url: str, params: dict) -> dict:
        self.calls.append((url, params))
        if self.litres is None:
            return {"count": 0, "data": []}
        codes = params["code_entite"].split(",")
        today = datetime.fromtimestamp(NOW, timezone.utc).date()
        rows = []
        if url.endswith("/obs_elab"):
            day = date.fromisoformat(params["date_debut_obs_elab"])
            while day < today:
                rows += [{"code_site": c, "code_station": None, "date_obs_elab": day.isoformat(), "resultat_obs_elab": self.litres} for c in codes]
                day += timedelta(days=1)
        else:
            for hours in range(26):
                stamp = datetime.fromtimestamp(NOW - 3600 * hours, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
                rows += [{"code_site": c, "code_station": None, "date_obs": stamp, "resultat_obs": self.litres} for c in codes]
        return {"count": len(rows), "data": rows}


def make_catalog(path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    connection = sqlite3.connect(path)
    connection.executescript(
        """
        CREATE TABLE canyons (id INTEGER PRIMARY KEY, region TEXT, massif TEXT, altitudeDepart REAL, denivele REAL, longueur REAL, cascadeMax REAL);
        CREATE TABLE watersheds (canyonId INTEGER PRIMARY KEY, bboxMinLongitude REAL, bboxMinLatitude REAL, bboxMaxLongitude REAL, bboxMaxLatitude REAL);
        CREATE TABLE geo_points (id INTEGER PRIMARY KEY, canyonId INTEGER, type TEXT, latitude REAL, longitude REAL);
        """
    )
    for canyon_id, (lat, lon, elevation) in CANYONS.items():
        connection.execute("INSERT INTO canyons VALUES (?, 'Alpes', NULL, ?, 200, 1500, 20)", (canyon_id, elevation))
        if canyon_id == 2268:
            connection.execute("INSERT INTO geo_points(canyonId, type, latitude, longitude) VALUES (?, 'SORTIE', ?, ?)", (canyon_id, lat - 0.01, lon))
            connection.execute("INSERT INTO geo_points(canyonId, type, latitude, longitude) VALUES (?, 'ENTREE', ?, ?)", (canyon_id, lat, lon))
        else:
            connection.execute("INSERT INTO watersheds VALUES (?, ?, ?, ?, ?)", (canyon_id, lon - 0.02, lat - 0.01, lon + 0.02, lat + 0.01))
    connection.commit()
    connection.close()


def sources(fake: FakeOpenMeteo, pages: list[str], clock=lambda: NOW, hubeau: FakeHubEau | None = None) -> J.Sources:
    grid = (HTML / "derniers_debits_grid.html").read_text()
    debits = (HTML / "canyon_debits.html").read_text()

    def fetch_text(url: str) -> str:
        if url == J.RP.GRID_URL:
            return grid
        pages.append(url)
        return debits

    gauges = hubeau or FakeHubEau()

    def fetch_json(url: str, params: dict) -> dict:
        # The river gauges of the repository's asset (river_gauges.json) are read from Hub'Eau, and
        # those of Catalonia, which answer nothing here.
        if url == J.RGS.ACA.API:
            return []
        return gauges(url, params) if url.startswith(J.RGS.HUBEAU.API) else fake(url, params)

    return J.Sources(fetch_json=fetch_json, open_url=lambda url, if_modified_since=None: None, fetch_text=fetch_text, clock=clock, sleep=lambda s: None)


@pytest.fixture
def job_settings(settings):
    make_catalog(settings.data_dir / "catalog" / "current.db")
    return replace(settings, repo_dir=REPO, openmeteo_seconds_per_call=0.0, openmeteo_reserve=0.0, debit_pages_per_run=3)


@pytest.mark.slow
def test_estimates_every_canyon_and_publishes_them(job_settings, public_key):
    fake = FakeOpenMeteo()
    pages: list[str] = []
    report = J.run(job_settings, sources=sources(fake, pages))

    assert "aborted" not in report, report
    assert report["published"] is True
    weather = report["weather"]
    assert weather["locate"] == 3
    # Two canyons share a cell: two windows filled, two forecasts.
    assert weather["cells"] == 2 and weather["cellsComplete"] == 2
    assert weather["archiveFill"] == 2 and weather["forecast"] == 2
    assert weather["callsToday"] == pytest.approx(3 + 2 * 400 / 14 + 2 * 20 / 14, abs=0.06)
    assert report["debitPages"]["read"] == 3 and len(pages) == 3
    assert report["estimated"] == 3
    assert report["riverGauges"]["gauges"] > 0 and not report["riverGauges"]["errors"]

    payload = manifest.read_published_payload(job_settings.v1_dir, public_key)
    entry = payload["predictions"]
    data = (job_settings.v1_dir / entry["path"]).read_bytes()
    assert len(data) == entry["size"]
    published = json.loads(gzip.decompress(data))
    assert published["schema"] == 1 and published["policy"] == "BALANCED"
    assert set(published["canyons"]) == {"23222", "23223", "2268"}
    canyon = published["canyons"]["23222"]
    assert canyon["src"] == "WATERSHED_CENTER" and canyon["tz"] == "Europe/Paris"
    assert published["canyons"]["2268"]["src"] == "ENTRY"
    assert [day[:2] for day in canyon["days"]] == [["2026-11-25", 0], ["2026-11-26", 1], ["2026-11-27", 2]]
    # Apart: the apps up to 3.7.1 would call them "the day after tomorrow".
    assert [day[:2] for day in canyon["later"]] == [["2026-11-28", 3], ["2026-11-29", 4]]
    for day in canyon["days"] + canyon["later"]:
        assert sum(day[2]) == pytest.approx(1.0, abs=1e-3)
        assert 0 <= day[3] <= 5
    assert {"histDaysSinceLast", "wPrecip3d", "mfCount"} <= set(canyon["basis"])
    assert [h["horizon"] for h in published["liveCheck"]["byHorizon"]] == [0, 1, 2]
    assert [h["horizon"] for h in published["liveCheck"]["laterByHorizon"]] == [3, 4]

    # The journal keeps every estimate (morning slot) with the feature values the model read.
    journal = sqlite3.connect(job_settings.data_dir / "predictions" / JL.PENDING)
    rows = journal.execute("SELECT canyon_id, horizon, slot, shadow, probabilities FROM estimate").fetchall()
    assert len(rows) == 15 and {r[2] for r in rows} == {1} and {r[3] for r in rows} == {0}
    first = next(r for r in rows if r[0] == 23222 and r[1] == 0)
    assert JL.unpack_probabilities(first[4]) == pytest.approx(canyon["days"][0][2], abs=1e-4)
    values = [JL.unpack_features(v) for (v,) in journal.execute("SELECT vals FROM features")]
    names = json.loads((REPO / "modele_statistique/feature_spec.json").read_text())["features"]
    assert len(values) == 15 and all(len(v) == len(names) for v in values)
    journal.close()
    assert report["journal"]["pending"] == 15 and report["journal"]["kept"] == 0
    review = RV.load(job_settings.data_dir / "predictions")
    assert review["computedAt"] == "2026-11-25T06:45:00Z" and review["views"] == []  # no report of the day yet
    assert "shadow" not in report

    # The canyons of one cell get the cell's rain and their own temperature.
    store = W.WeatherStore(job_settings.data_dir / "predictions" / "weather.sqlite3")
    high, low = store.located(23222), store.located(23223)
    today = date(2026, 11, 25)
    high_window, low_window = store.window(high, today), store.window(low, today)
    store.close()
    assert high.cell == low.cell
    assert high_window[today][0] == low_window[today][0]
    assert low_window[today][1] - high_window[today][1] == pytest.approx(0.0065 * 400, abs=0.11)

    # A second run the same morning: nothing to fetch, the estimates are published again.
    fake.calls.clear()
    again = J.run(job_settings, sources=sources(fake, pages, clock=lambda: NOW + 600))
    assert again["published"] is True
    assert fake.calls == []
    assert again["weather"]["forecast"] == 0 and again["weather"]["archiveRefresh"] == 0
    # Same slot: the first estimate stays.
    assert again["journal"]["pending"] == 15


@pytest.mark.slow
def test_a_failing_review_never_stops_the_estimates(job_settings, monkeypatch):
    def broken(*args, **kwargs):
        raise ValueError("unreadable")

    monkeypatch.setattr(RV, "build", broken)
    report = J.run(job_settings, sources=sources(FakeOpenMeteo(), []))
    assert report["published"] is True and "unreadable" in report["reviewError"]
    assert "journalError" not in report and report["liveCheck"] is not None


@pytest.mark.slow
def test_a_failing_journal_never_stops_the_estimates(job_settings, public_key, monkeypatch):
    def broken(*args, **kwargs):
        raise sqlite3.OperationalError("database or disk is full")

    monkeypatch.setattr(JL.Journal, "record", broken)
    monkeypatch.setattr(JL.Journal, "update", broken)
    report = J.run(job_settings, sources=sources(FakeOpenMeteo(), []))
    assert report["published"] is True and report["estimated"] == 3
    assert "disk is full" in report["journalError"]
    payload = manifest.read_published_payload(job_settings.v1_dir, public_key)["predictions"]
    published = json.loads(gzip.decompress((job_settings.v1_dir / payload["path"]).read_bytes()))
    assert published["liveCheck"] is None and len(published["canyons"]) == 3


@pytest.mark.slow
def test_a_canyon_that_cannot_be_estimated_is_named_in_the_report(job_settings, monkeypatch):
    inputs, models = J._inputs, J._run_models

    def failing_inputs(context, canyon_id, *args):
        if canyon_id == 23222:
            raise KeyError("x" * 500)
        return inputs(context, canyon_id, *args)

    def failing_models(context, items):
        if any(item.canyon_id == 2268 for item, _ in items):
            raise ValueError("broken row")
        return models(context, items)

    monkeypatch.setattr(J, "_inputs", failing_inputs)
    monkeypatch.setattr(J, "_run_models", failing_models)
    report = J.run(job_settings, sources=sources(FakeOpenMeteo(), []))
    assert report["published"] is True and report["estimated"] == 1 and report["estimateFailures"] == 2
    errors = {error["id"]: error["error"] for error in report["estimateErrors"]}
    assert errors == {23222: ("KeyError('" + "x" * 500)[:200], 2268: "ValueError('broken row')"}


@pytest.mark.slow
def test_the_shadow_model_is_recorded_on_the_same_inputs_and_never_published(job_settings, public_key, tmp_path):
    J.run(job_settings, sources=sources(FakeOpenMeteo(), []))
    payload = manifest.read_published_payload(job_settings.v1_dir, public_key)["predictions"]
    alone = json.loads(gzip.decompress((job_settings.v1_dir / payload["path"]).read_bytes()))

    # A shadow model: the published one without its network (trees only).
    shadow_dir = tmp_path / "shadow"
    shadow_dir.mkdir()
    for name in ("model.trees", "model_horizon.trees", "model_later.trees"):
        (shadow_dir / name).write_bytes((REPO / "modele_statistique" / name).read_bytes())
    thresholds = json.loads((REPO / "modele_statistique/thresholds.json").read_text())
    thresholds.pop("network")
    thresholds["horizonModel"].pop("network")
    thresholds["laterModel"].pop("network")
    (shadow_dir / "thresholds.json").write_text(json.dumps(thresholds))
    settings = replace(job_settings, shadow_model_dir=shadow_dir)
    report = J.run(settings, sources=sources(FakeOpenMeteo(), [], clock=lambda: NOW + 6 * 3600))

    assert report["shadow"]["model"] != report["modelVersion"]
    assert report["shadow"]["missingFeatures"] == [] and "error" not in report["shadow"]
    payload = manifest.read_published_payload(job_settings.v1_dir, public_key)["predictions"]
    published = json.loads(gzip.decompress((job_settings.v1_dir / payload["path"]).read_bytes()))
    assert published["modelVersion"] == alone["modelVersion"]
    journal = sqlite3.connect(job_settings.data_dir / "predictions" / JL.PENDING)
    noon = journal.execute("SELECT shadow, COUNT(*) FROM estimate WHERE slot = 2 GROUP BY shadow").fetchall()
    main = {(c, h): JL.unpack_probabilities(b) for c, h, b in journal.execute("SELECT canyon_id, horizon, probabilities FROM estimate WHERE slot = 2 AND shadow = 0")}
    trees = {(c, h): JL.unpack_probabilities(b) for c, h, b in journal.execute("SELECT canyon_id, horizon, probabilities FROM estimate WHERE slot = 2 AND shadow = 1")}
    features = journal.execute("SELECT COUNT(*) FROM features WHERE slot = 2").fetchone()[0]
    journal.close()
    assert dict(noon) == {0: 15, 1: 15}
    # Features of the published model only.
    assert features == 15
    assert set(main) == set(trees) and any(abs(main[k] - trees[k]).max() > 1e-4 for k in main)
    # The published file holds the published model's estimates.
    day0 = published["canyons"]["23222"]["days"][0]
    assert main[(23222, 0)] == pytest.approx(day0[2], abs=1e-4)

    # The shadow is the published model: skipped.
    same = replace(job_settings, shadow_model_dir=REPO / "modele_statistique")
    assert J.run(same, sources=sources(FakeOpenMeteo(), [], clock=lambda: NOW + 7 * 3600))["shadow"]["skipped"] == "SAME_AS_PUBLISHED"


@pytest.mark.slow
def test_the_usable_canyons_are_published_before_the_new_cells_are_filled(job_settings, public_key, monkeypatch):
    """Filling new cells can take an hour or two of the Open-Meteo budget: the estimates of the
    canyons already usable go out first, then again with the new ones."""
    first = J.run(job_settings, ids=[23222, 23223], sources=sources(FakeOpenMeteo(), []))
    assert first["published"] is True and first["estimated"] == 2

    events: list[tuple[str, object]] = []
    original_publish = J._publish

    def recording_publish(settings, runner, entries, live_check, now, report):
        events.append(("publish", sorted(entries)))
        original_publish(settings, runner, entries, live_check, now, report)

    class RecordingOpenMeteo(FakeOpenMeteo):
        def __call__(self, url: str, params: dict) -> dict:
            events.append(("call", url))
            return super().__call__(url, params)

    monkeypatch.setattr(J, "_publish", recording_publish)
    later = NOW + 600
    report = J.run(job_settings, sources=sources(RecordingOpenMeteo(), [], clock=lambda: later))

    assert report["publications"] == 2 and report["estimated"] == 3
    assert events[0] == ("publish", ["23222", "23223"])
    assert ("call", W.ARCHIVE_URL) in events[1:-1]
    assert events[-1] == ("publish", ["2268", "23222", "23223"])
    entry = manifest.read_published_payload(job_settings.v1_dir, public_key)["predictions"]
    published = json.loads(gzip.decompress((job_settings.v1_dir / entry["path"]).read_bytes()))
    # Dated by the estimate, not by the start of the run.
    assert published["computedAt"] == int(later)


class OtherArchivePoint(FakeOpenMeteo):
    """ERA5 answering another grid point than IFS for 2268 (a coast, steep relief), shifted by
    [shift] quarter degrees north."""

    def __init__(self, shift: int = 1, now: float = NOW) -> None:
        super().__init__(now)
        self.shift = shift

    def __call__(self, url: str, params: dict) -> dict:
        payload = super().__call__(url, params)
        if url == W.ARCHIVE_URL and abs(params["latitude"] - CANYONS[2268][0]) < 1e-6:
            payload["latitude"] += 0.25 * self.shift
        return payload


@pytest.mark.slow
def test_an_archive_from_another_grid_point_than_the_forecast_is_kept(job_settings):
    """Seen on 2026-11-30: 31 cells (147 canyons) never got their archive because ERA5 answered
    another grid point than IFS for their representative canyon."""
    report = J.run(job_settings, sources=sources(OtherArchivePoint(), []))
    assert report["estimated"] == 3
    assert report["weather"]["mismatches"] == []
    store = W.WeatherStore(job_settings.data_dir / "predictions" / "weather.sqlite3")
    cell = store.located(2268).cell
    assert store.archive_cell(cell) == W.cell_key(cell_of(*CANYONS[2268][:2])[0] + 0.25, cell_of(*CANYONS[2268][:2])[1])
    assert store.archive_cell(store.located(23222).cell) == store.located(23222).cell
    store.close()

    # Two days later the last days are read again from the same grid point.
    later = NOW + 2 * 86400
    report = J.run(job_settings, sources=sources(OtherArchivePoint(now=later), [], clock=lambda: later))
    assert report["weather"]["archiveRefresh"] == 2 and report["weather"]["mismatches"] == []
    assert report["weather"]["archiveFill"] == 0 and report["estimated"] == 3

    # Another point again: the whole window is read again from it, in the same run.
    latest = later + 2 * 86400
    report = J.run(job_settings, sources=sources(OtherArchivePoint(shift=2, now=latest), [], clock=lambda: latest))
    assert len(report["weather"]["mismatches"]) == 1
    assert report["weather"]["archiveFill"] == 1 and report["estimated"] == 3
    store = W.WeatherStore(job_settings.data_dir / "predictions" / "weather.sqlite3")
    cell = store.located(2268).cell
    assert store.archive_cell(cell) == W.cell_key(cell_of(*CANYONS[2268][:2])[0] + 0.5, cell_of(*CANYONS[2268][:2])[1])
    store.close()


@pytest.mark.slow
def test_a_new_report_is_estimated_again_within_the_quarter_of_an_hour(job_settings, public_key, monkeypatch):
    J.run(job_settings, sources=sources(FakeOpenMeteo(), []))
    payload = manifest.read_published_payload(job_settings.v1_dir, public_key)["predictions"]
    before = json.loads(gzip.decompress((job_settings.v1_dir / payload["path"]).read_bytes()))

    # Nothing new on the grid: nothing read, nothing published, no Open-Meteo call.
    fake = FakeOpenMeteo()
    pages: list[str] = []
    later = NOW + 900
    quiet = J.run_reports(job_settings, sources=sources(fake, pages, clock=lambda: later))
    assert quiet["newReports"] == 0 and quiet["published"] is False and pages == [] and fake.calls == []

    # A report of yesterday for 2268 appears on the grid.
    yesterday = W.epoch_day(date(2026, 11, 24))
    original = J.RP.parse_grid
    monkeypatch.setattr(J.RP, "parse_grid", lambda html: original(html) + [(2268, yesterday, 3)])
    report = J.run_reports(job_settings, sources=sources(fake, pages, clock=lambda: later))

    assert report["newReports"] == 1 and report["debitPages"]["read"] == 1 and len(pages) == 1
    assert report["published"] is True and 2268 in report["changedCanyons"]
    assert fake.calls == []
    payload = manifest.read_published_payload(job_settings.v1_dir, public_key)["predictions"]
    after = json.loads(gzip.decompress((job_settings.v1_dir / payload["path"]).read_bytes()))
    assert after["canyons"]["2268"]["last"] == yesterday
    assert after["canyons"]["2268"] != before["canyons"]["2268"]
    # The other canyons, the time of the full run, the model and the live check are kept.
    assert set(after["canyons"]) == set(before["canyons"])
    for key in ("computedAt", "modelVersion", "liveCheck", "policy", "ordinalCutpoints"):
        assert after[key] == before[key]
    assert json.loads((job_settings.reports_dir / J.REPORTS_REPORT).read_text())["changed"] == report["changed"]

    # Seen once: the next quarter of an hour has nothing to do.
    again = J.run_reports(job_settings, sources=sources(fake, pages, clock=lambda: later + 900))
    assert again["newReports"] == 0 and again["published"] is False
    # The journal keeps the estimates of the full runs only.
    journal = sqlite3.connect(job_settings.data_dir / "predictions" / JL.PENDING)
    assert journal.execute("SELECT COUNT(*) FROM estimate").fetchone()[0] == 15
    journal.close()


@pytest.mark.slow
def test_a_report_of_today_changes_the_days_after_but_not_today(job_settings, public_key, monkeypatch):
    J.run(job_settings, sources=sources(FakeOpenMeteo(), []))
    payload = manifest.read_published_payload(job_settings.v1_dir, public_key)["predictions"]
    before = json.loads(gzip.decompress((job_settings.v1_dir / payload["path"]).read_bytes()))["canyons"]["2268"]

    today = W.epoch_day(date(2026, 11, 25))
    original = J.RP.parse_grid
    monkeypatch.setattr(J.RP, "parse_grid", lambda html: original(html) + [(2268, today, 5)])
    J.run_reports(job_settings, sources=sources(FakeOpenMeteo(), [], clock=lambda: NOW + 9 * 3600))

    payload = manifest.read_published_payload(job_settings.v1_dir, public_key)["predictions"]
    after = json.loads(gzip.decompress((job_settings.v1_dir / payload["path"]).read_bytes()))["canyons"]["2268"]
    assert after["days"][0][2] == before["days"][0][2]
    # A flood seen today: more water expected tomorrow.
    assert after["days"][1][4] > before["days"][1][4]


@pytest.mark.slow
def test_the_rivers_are_published_apart_once_an_hour(job_settings, public_key):
    J.run(job_settings, sources=sources(FakeOpenMeteo(), [], hubeau=FakeHubEau(litres=1500.0)))
    first = manifest.read_published_payload(job_settings.v1_dir, public_key)
    rivers = json.loads(gzip.decompress((job_settings.v1_dir / first["rivers"]["path"]).read_bytes()))
    assert first["rivers"]["schemaVersion"] == 1 and rivers["gauges"]["W2335210"] == [int(NOW), 1.5, 1.5]

    # A quarter of an hour's run an hour later: the flow of the river has risen, the estimates stay.
    later = NOW + 3600
    report = J.run_reports(job_settings, sources=sources(FakeOpenMeteo(), [], clock=lambda: later, hubeau=FakeHubEau(litres=4000.0)))
    assert report["rivers"]["gauges"] > 0 and not report["rivers"]["read"]["hubeau"]["errors"]
    second = manifest.read_published_payload(job_settings.v1_dir, public_key)
    rivers = json.loads(gzip.decompress((job_settings.v1_dir / second["rivers"]["path"]).read_bytes()))
    assert rivers["gauges"]["W2335210"][1] == 4.0
    assert second["predictions"]["path"] == first["predictions"]["path"]
    # Read a moment ago: the next run leaves them.
    assert J.run_reports(job_settings, sources=sources(FakeOpenMeteo(), [], clock=lambda: later + 900)).get("rivers") is None


@pytest.mark.slow
def test_the_morning_catch_up_estimates_every_canyon_when_gauge_values_arrive(job_settings, public_key):
    J.run(job_settings, sources=sources(FakeOpenMeteo(), []))  # 06:45 UTC
    work = job_settings.data_dir / "predictions"
    fake, pages = FakeOpenMeteo(), []

    def reports(at: float):
        return J.run_reports(job_settings, sources=sources(fake, pages, clock=lambda: at))

    # The first check of the morning: nothing has arrived since the full run.
    quiet = reports(NOW + 3600)
    assert quiet["catchUp"]["new"] is False and quiet["published"] is False
    assert "river:lombardia" in quiet["catchUp"]["lacking"] and "estimated" not in quiet
    # A quarter of an hour later: not checked again.
    assert "catchUp" not in reports(NOW + 3600 + 900)

    # Yesterday's flow of a gauge arrives: every canyon is estimated again, without Open-Meteo.
    gauges = json.loads((REPO / "modele_statistique/river_gauges.json").read_text())["stations"]
    code = next(code for code, station in gauges.items() if station.get("provider") == "lombardia")
    connection = sqlite3.connect(work / "river-gauges.sqlite3")
    connection.execute("INSERT INTO daily VALUES (?, ?, 2.5, 'lombardia')", (code, W.epoch_day(date(2026, 11, 24))))
    connection.commit()
    connection.close()
    again = reports(NOW + 2 * 3600)
    assert again["catchUp"]["new"] is True and again["affected"] == 3 and again["estimated"] == 3
    assert fake.calls == [] and pages == []
    # Counted: the next check has nothing new.
    assert reports(NOW + 3 * 3600)["catchUp"]["new"] is False
    # Not in the afternoon.
    assert "catchUp" not in reports(NOW + 7 * 3600)
    lines = [json.loads(line) for line in (work / "arrivals.jsonl").read_text().splitlines()]
    assert [line["run"] for line in lines] == ["full", "catchUp", "catchUp", "catchUp"]
    assert lines[-1]["yesterday"]["river:lombardia"].startswith("1/")


def test_the_reports_run_gives_way_and_the_full_run_waits(settings, tmp_path):
    import fcntl

    lock = settings.data_dir / "predictions.lock"
    holder = lock.open("a+")
    fcntl.flock(holder.fileno(), fcntl.LOCK_EX)
    try:
        report = J.run_reports(settings, sources=J.Sources(lambda u, p: {}, lambda u: None, lambda u: "", clock=lambda: NOW))
        assert report["aborted"] == "ALREADY_RUNNING"

        waits: list[float] = []

        def release(seconds: float) -> None:
            waits.append(seconds)
            fcntl.flock(holder.fileno(), fcntl.LOCK_UN)

        with J._job_lock(lock, wait_s=60, sleep=release):
            pass
        assert len(waits) == 1
    finally:
        holder.close()


def test_a_run_on_some_canyons_keeps_the_weather_of_the_others(job_settings):
    tight = replace(job_settings, openmeteo_daily_calls=20.0)
    J.run(tight, sources=sources(FakeOpenMeteo(), []))
    J.run(tight, ids=[23222], sources=sources(FakeOpenMeteo(), [], clock=lambda: NOW + 600))
    store = W.WeatherStore(job_settings.data_dir / "predictions" / "weather.sqlite3")
    try:
        assert store.located(2268) is not None and store.located(2268).cell is not None
        assert len(store.cells()) == 2
    finally:
        store.close()


def test_the_budget_stops_the_filling_and_keeps_the_reserve(job_settings):
    fake = FakeOpenMeteo()
    tight = replace(job_settings, openmeteo_daily_calls=20.0, openmeteo_reserve=0.0)
    report = J.run(tight, sources=sources(fake, []))
    weather = report["weather"]
    assert weather["locate"] == 3
    assert weather["archiveFill"] == 0
    assert weather["callsToday"] <= 20.0
    assert report["unpublished"] == "NO_ESTIMATE"

    reserved = replace(job_settings, openmeteo_daily_calls=100.0, openmeteo_reserve=80.0)
    report = J.run(reserved, sources=sources(fake, []))
    assert report["weather"]["archiveFill"] == 0
    assert report["weather"]["callsToday"] <= 20.0


def test_without_a_catalog_the_job_waits_for_the_catalog_job(settings):
    report = J.run(replace(settings, repo_dir=REPO), sources=sources(FakeOpenMeteo(), []))
    assert report["aborted"] == "NO_CATALOG"


class Estimate:
    def __init__(self, day, horizon, rank, level, probabilities=None):
        self.date, self.horizon, self.rank, self.level = day, horizon, rank, level
        self.probabilities = probabilities or [1.0 if i == rank else 0.0 for i in range(6)]
        self.high_threshold = 0.27


def at(day: date, hour: int) -> float:
    return datetime(day.year, day.month, day.day, hour, 40, tzinfo=timezone.utc).timestamp()


def test_live_check_scores_the_first_estimate_against_the_reports(tmp_path):
    journal = JL.Journal(tmp_path)
    today = date(2026, 11, 25)
    journal.record(at(today, 0), "m1", [JL.Logged(1, Estimate(today, 0, 3, "HIGH")), JL.Logged(1, Estimate(today + timedelta(days=1), 1, 2, "MEDIUM"))])
    journal.record(at(today, 0) + 10, "m1", [JL.Logged(1, Estimate(today, 0, 0, "LOW"))])  # same slot: ignored
    journal.record(at(today, 6), "m1", [JL.Logged(1, Estimate(today, 0, 4, "HIGH"))])  # later slot: kept, not the first
    journal.record(at(today, 0), "m1", [JL.Logged(2, Estimate(today, 0, 1, "LOW"))])
    reports = {1: [(W.epoch_day(today), 4)], 2: [(W.epoch_day(today), 3)]}
    scores = journal.score(lambda canyon_id: reports.get(canyon_id, []), today, at(today, 12))
    j0 = scores["byHorizon"][0]
    assert j0 == {"horizon": 0, "reports": 2, "exact": 0, "withinOne": 1, "highReports": 2, "highCaught": 1, "highShown": 1, "highShownRight": 1}
    assert scores["byHorizon"][1]["reports"] == 0
    summary = journal.summary(today)
    by_slot = {(r["slot"], r["horizon"]): r for r in summary["rows"]}
    assert by_slot[(0, 0)]["reports"] == 2 and by_slot[(1, 0)]["exact"] == 1
    assert by_slot[(1, 0)]["rps"] == 0.0
    # Canyon 1 J+1 waits for its day; the matched estimates are kept for good.
    assert summary["pending"] == 1 and summary["kept"] == 3
    journal.close()


def test_the_journal_keeps_matched_estimates_and_forgets_the_others(tmp_path):
    journal = JL.Journal(tmp_path)
    day = date(2026, 6, 1)
    features = np.arange(181, dtype=np.float32)
    journal.record(at(day, 6), "m1", [JL.Logged(1, Estimate(day, 0, 2, "MEDIUM"), features), JL.Logged(2, Estimate(day, 0, 2, "MEDIUM"), features)], feature_names=[f"f{i}" for i in range(181)])
    reports = {1: [(W.epoch_day(day), 3)]}
    journal.score(lambda canyon_id: reports.get(canyon_id, []), day, at(day, 12))
    # The report of canyon 1 is edited the next day: its rank follows, its first sighting stays.
    reports[1] = [(W.epoch_day(day), 2)]
    journal.score(lambda canyon_id: reports.get(canyon_id, []), day + timedelta(days=1), at(day + timedelta(days=1), 12))
    later = day + timedelta(days=JL.PENDING_DAYS + 1)
    journal.score(lambda canyon_id: reports.get(canyon_id, []), later, at(later, 12))
    journal.close()

    kept = sqlite3.connect(tmp_path / JL.JOURNAL)
    assert kept.execute("SELECT canyon_id FROM estimate").fetchall() == [(1,)]
    assert kept.execute("SELECT rank, first_seen FROM report").fetchall() == [(2, at(day, 12))]
    (blob,) = kept.execute("SELECT vals FROM features").fetchone()
    assert JL.unpack_features(blob).tolist() == features.tolist()
    assert json.loads(kept.execute("SELECT names FROM feature_set").fetchone()[0])[3] == "f3"
    kept.close()
    pending = sqlite3.connect(tmp_path / JL.PENDING)
    # Canyon 2 got no report within PENDING_DAYS: forgotten.
    assert pending.execute("SELECT COUNT(*) FROM estimate").fetchone()[0] == 0
    assert pending.execute("SELECT COUNT(*) FROM features").fetchone()[0] == 0
    pending.close()


def test_the_journal_takes_over_the_estimates_of_the_old_live_check(tmp_path):
    today = date(2026, 11, 25)
    legacy = sqlite3.connect(tmp_path / JL.LEGACY)
    legacy.execute(
        "CREATE TABLE estimate (canyon_id INTEGER NOT NULL, day INTEGER NOT NULL, horizon INTEGER NOT NULL, "
        "rank INTEGER NOT NULL, level TEXT NOT NULL, made_at REAL NOT NULL, PRIMARY KEY (canyon_id, day, horizon))"
    )
    legacy.execute("INSERT INTO estimate VALUES (1, ?, 0, 2, 'MEDIUM', ?)", (W.epoch_day(today), at(today, 0)))
    legacy.commit()
    legacy.close()
    journal = JL.Journal(tmp_path)
    assert not (tmp_path / JL.LEGACY).exists()
    scores = journal.score(lambda canyon_id: [(W.epoch_day(today), 2)], today, at(today, 12))
    assert scores["byHorizon"][0]["reports"] == 1 and scores["byHorizon"][0]["exact"] == 1
    assert journal.summary(today)["rows"][0]["model"] == "legacy" and journal.summary(today)["rows"][0]["rps"] is None
    journal.close()


def test_the_shadow_model_is_compared_with_the_published_one_on_the_same_estimates(tmp_path):
    journal = JL.Journal(tmp_path)
    day = date(2026, 7, 1)
    sharp = [0.0, 0.0, 0.9, 0.1, 0.0, 0.0]
    vague = [0.1, 0.2, 0.4, 0.2, 0.1, 0.0]
    journal.record(at(day, 6), "main", [JL.Logged(1, Estimate(day, 0, 2, "MEDIUM", vague)), JL.Logged(2, Estimate(day, 0, 2, "MEDIUM", vague))])
    journal.record(at(day, 6), "candidate", [JL.Logged(1, Estimate(day, 0, 2, "MEDIUM", sharp))], shadow=True)
    journal.score(lambda canyon_id: [(W.epoch_day(day), 2)], day, at(day, 12))
    summary = journal.summary(day)
    journal.close()
    (pair,) = summary["shadowVsMain"]
    assert pair["pairs"] == 1 and pair["horizon"] == 0 and pair["slot"] == 1
    assert pair["rpsShadow"] < pair["rpsMain"]
    assert pair["rpsMain"] == pytest.approx(JL.rps(np.array(vague), 2), abs=1e-5)
    main = next(r for r in summary["rows"] if not r["shadow"])
    assert main["reports"] == 2


def test_the_rps_matches_the_walk_forward_measure(monkeypatch):
    monkeypatch.syspath_prepend(str(REPO / "scripts/debit_model"))
    import evaluation

    probabilities = np.array([[0.1, 0.2, 0.4, 0.2, 0.1, 0.0], [0.0, 0.0, 0.0, 0.1, 0.6, 0.3]])
    truth = np.array([2, 5])
    expected = evaluation.ranked_probability_score(truth, probabilities)
    assert np.mean([JL.rps(p, t) for p, t in zip(probabilities, truth)]) == pytest.approx(expected)


def test_hourly_gauges_sum_yesterday_and_estimate_the_missing_hours():
    header = "NUM_POSTE;NOM_USUEL;LAT;LON;ALTI;AAAAMMJJHH;RR1;QRR1"
    lines = [header]
    for hour in range(7, 24):
        lines.append(f"38185001;GRENOBLE;45;5;200;20261124{hour:02d};1.0;1")
    for hour in range(0, 4):
        lines.append(f"38185001;GRENOBLE;45;5;200;20261125{hour:02d};0.0;1")
    lines.append("38185002;AUTRE;45;5;200;2026112410;5.0;1")  # too few hours
    lines.append("38185001;GRENOBLE;45;5;200;2026112306;9.0;1")  # before the window
    table = parse_meteo_france_hourly(lines, date(2026, 11, 25))
    assert set(table) == {"38185001"}
    assert table["38185001"] == pytest.approx(17 + 0.125 * 3 * math.sqrt(17))


def test_the_journal_export_holds_the_estimates_reports_and_features(tmp_path):
    import importlib.util

    spec = importlib.util.spec_from_file_location("journal_export", REPO / "server/tools/journal_export.py")
    tool = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(tool)
    journal = JL.Journal(tmp_path)
    day = date(2026, 6, 1)
    features = np.linspace(0, 1, 5, dtype=np.float32)
    journal.record(at(day, 6), "main", [JL.Logged(1, Estimate(day, 0, 2, "MEDIUM"), features)], feature_names=[f"f{i}" for i in range(5)])
    journal.record(at(day, 6), "candidate", [JL.Logged(1, Estimate(day, 0, 3, "HIGH"))], shadow=True)
    journal.score(lambda canyon_id: [(W.epoch_day(day), 2)], day, at(day, 12))
    journal.close()

    result = tool.export(tmp_path / JL.JOURNAL, tmp_path / "out.npz")
    assert result == {"estimates": 2, "withFeatures": 1, "output": str(tmp_path / "out.npz")}
    data = np.load(tmp_path / "out.npz")
    assert data["model"].tolist() == ["main", "candidate"] and data["shadow"].tolist() == [False, True]
    assert data["report_rank"].tolist() == [2, 2] and data["rank"].tolist() == [2, 3]
    set_id = int(data["feature_set"][0])
    assert data["feature_set"][1] == -1 and data[f"feature_rows_{set_id}"].tolist() == [0]
    assert data[f"features_{set_id}"][0].tolist() == features.tolist()
    assert data[f"feature_names_{set_id}"].tolist() == [f"f{i}" for i in range(5)]


@pytest.mark.slow
def test_a_canyon_on_a_gauged_river_publishes_the_measure(job_settings, public_key):
    # 23223 is linked to a Hub'Eau gauge in modele_statistique/river_gauges.json, the others are not.
    report = J.run(job_settings, sources=sources(FakeOpenMeteo(), [], hubeau=FakeHubEau(litres=1500.0)))

    # Every gauge whose series ends before the test's clock (some of the asset's end later).
    stations = json.loads((REPO / "modele_statistique/river_gauges.json").read_text())["stations"]
    yesterday = datetime.fromtimestamp(NOW, timezone.utc).date() - timedelta(days=1)
    behind = sum(1 for s in stations.values() if s.get("provider", "hubeau") == "hubeau"
                 and date.fromisoformat(s["seriesEnd"]) - timedelta(days=J.RGS.REREAD_DAYS) <= yesterday)
    assert report["riverGauges"]["withYesterday"] >= behind > 0
    entry = manifest.read_published_payload(job_settings.v1_dir, public_key)["predictions"]
    canyons = json.loads(gzip.decompress((job_settings.v1_dir / entry["path"]).read_bytes()))["canyons"]
    gauge = canyons["23223"]["gauge"]
    assert gauge["code"] == "W2335210" and gauge["q"] == 1.5 and gauge["q24h"] == 1.5 and gauge["qYesterday"] == 1.5
    assert gauge["at"] == int(NOW)
    assert "gauge" not in canyons["23222"] and "gauge" not in canyons["2268"]


def test_gauges_of_other_sources_are_published_apart_from_hubeau_ones():
    common = dict(target=(42.0, -0.1, "site"), timezone_name="Europe/Madrid", lookup_source="grid", forecast_at=NOW,
                  history=[], today=date(2026, 12, 2), estimates=[], basis={})
    hubeau = J.entry_of(**common, gauge={"code": "W2335210", "source": "hubeau"})
    saih = J.entry_of(**common, gauge={"code": "A091", "source": "saih"})
    # Apps up to 3.4.12 credit Hub'Eau for any "gauge".
    assert hubeau["gauge"]["code"] == "W2335210" and "riverGauge" not in hubeau
    assert saih["riverGauge"]["source"] == "saih" and "gauge" not in saih
    # What an earlier app would present wrongly goes where it does not look.
    near = J.entry_of(**common, gauge={"code": "W2335210", "source": "hubeau", "kind": "neighbour"})
    later = J.entry_of(**common, gauge={"code": "E1", "source": "ehyd", "kind": "downstream"})
    assert near["nearGauge"]["kind"] == "neighbour" and "gauge" not in near
    assert later["nearGauge"]["source"] == "ehyd" and "flowGauge" not in later
    # A neighbour preferred to the canyon's own gauge: apps up to 3.6.0 keep reading the latter.
    both = J.entry_of(**common, gauge={"code": "N1", "source": "hubeau", "kind": "neighbour"},
                      own_gauge={"code": "W2335210", "source": "hubeau", "kind": "downstream"})
    assert both["nearGauge"]["code"] == "N1" and both["gauge"]["code"] == "W2335210"
    unread = J.entry_of(**common, gauge={"code": "N1", "source": "hubeau", "kind": "neighbour"},
                        own_gauge={"code": "E1", "source": "ehyd", "kind": "downstream"})
    assert unread["nearGauge"]["code"] == "N1"

