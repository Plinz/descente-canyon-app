"""Vigilance job, on the real bulletin of 14/08/2026 06:00 (storm at the Vogealle, department 74 yellow)."""
from __future__ import annotations

import copy
import gzip
import io
import json
import sqlite3
import urllib.error
from datetime import datetime, timezone
from email.message import Message
from pathlib import Path

import pytest

from dcserver import cli, manifest
from dcserver.vigilance import departments as D
from dcserver.vigilance import job as V

BULLETIN = json.loads((Path(__file__).parent / "data" / "vigilance-2026-08-14.json").read_text(encoding="utf-8"))
FILES = ["CDP_CARTE_EXTERNE.json", "CARTE_NATIONAL_J_J1.pdf"]


def at(text: str) -> int:
    return int(datetime.fromisoformat(text).replace(tzinfo=timezone.utc).timestamp())


class Response(io.BytesIO):
    def __init__(self, data: bytes, etag: str) -> None:
        super().__init__(data)
        self.headers = {"ETag": etag}


class FakeNet:
    """The bucket: an index and the bulletins it names."""

    def __init__(self) -> None:
        self.bulletins = {("2026", "08", "14", "040056"): BULLETIN}
        self.etag = '"1"'
        self.asked: list[str] = []
        self.failure: Exception | None = None

    def index(self) -> dict:
        found: dict = {}
        for year, month, day, moment in self.bulletins:
            found.setdefault(year, {}).setdefault(month, {}).setdefault(day, {})[moment] = FILES
        return found

    def open(self, url, headers=None):
        self.asked.append("index")
        if self.failure:
            raise self.failure
        if headers and headers.get("If-None-Match") == self.etag:
            raise urllib.error.HTTPError(url, 304, "Not Modified", Message(), None)
        return Response(json.dumps(self.index()).encode(), self.etag)

    def get_json(self, url, max_bytes=None):
        self.asked.append("bulletin")
        year, month, day, moment, name = url.split("/")[-5:]
        assert name == V.BULLETIN_FILE and "/metropole/" in url
        return self.bulletins[(year, month, day, moment)]


@pytest.fixture
def catalog(settings) -> Path:
    path = settings.data_dir / "catalog" / "current.db"
    path.parent.mkdir(parents=True)
    connection = sqlite3.connect(path)
    connection.execute("CREATE TABLE canyons (id INTEGER, pays TEXT, departement TEXT)")
    connection.executemany("INSERT INTO canyons VALUES (?, ?, ?)", [
        (2146, "France", "Haute-Savoie"), (1, "France", "Alpes-Maritimes , Var"), (2, "France", "La Réunion"),
        (3, "Espagne", "Huesca"), (4, "France", None), (5, "France", "Îles du Vent"), (6, "France", "Côte-d'Or"),
        (2361, "France", "Haute-Savoie"),
    ])
    connection.commit()
    connection.close()
    return path


def published(settings, public_key) -> dict:
    entry = manifest.read_published_payload(settings.v1_dir, public_key)["vigilance"]
    return json.loads(gzip.decompress((settings.v1_dir / entry["path"]).read_bytes()))


def test_the_storm_of_the_vogealle_is_published(settings, catalog, public_key):
    report = V.run(settings, net=FakeNet(), clock=lambda: 1_786_681_000)
    assert report["published"] is True and "aborted" not in report, report
    file = published(settings, public_key)
    assert file["issuedAt"] == at("2026-08-14T04:00:00")
    assert (file["from"], file["until"]) == (at("2026-08-14T04:00:00"), at("2026-08-15T22:00:00"))
    assert file["departments"]["74"] == {
        "name": "Haute-Savoie", "url": "https://vigilance.meteofrance.fr/fr/haute-savoie",
        "warnings": [["STORM", 2, at("2026-08-14T11:00:00"), at("2026-08-14T18:00:00")]],
    }
    # The catchment of 2361 also reaches Savoie; no colour overseas; nothing abroad nor in the Pacific.
    assert file["canyons"] == {"1": ["06", "83"], "2": ["974"], "6": ["21"], "2146": ["74"], "2361": ["73", "74"]}
    assert file["departments"]["974"] == {"name": "La Réunion", "url": "https://vigilance.meteofrance.fr/fr/la-reunion"}
    assert file["departments"]["21"]["url"].endswith("/cote-d-or")
    entry = manifest.load_state(settings)["vigilance"]
    assert entry["schemaVersion"] == V.SCHEMA and entry["dataVersion"] == "2026-08-14T04:00:00Z"
    assert entry["path"] in manifest.referenced_files(manifest.load_state(settings))


def test_the_same_bulletin_is_not_published_twice(settings, catalog):
    net = FakeNet()
    V.run(settings, net=net)
    sequence = manifest.load_state(settings)["sequence"]
    # Index not modified, then modified without a newer bulletin.
    for etag in ('"1"', '"2"'):
        net.etag = etag
        report = V.run(settings, net=net)
        assert report["published"] is False and "aborted" not in report
    assert manifest.load_state(settings)["sequence"] == sequence
    assert net.asked == ["index", "bulletin", "index", "index"]


def test_a_canyon_added_to_the_catalog_is_published_with_the_bulletin_kept(settings, catalog, public_key):
    net = FakeNet()
    V.run(settings, net=net)
    connection = sqlite3.connect(catalog)
    connection.execute("INSERT INTO canyons VALUES (7, 'France', 'Savoie')")
    connection.commit()
    connection.close()
    assert V.run(settings, net=net)["published"] is True
    assert published(settings, public_key)["canyons"]["7"] == ["73"]
    assert net.asked.count("bulletin") == 1


def newer(bulletin: dict, issued: str) -> dict:
    changed = copy.deepcopy(bulletin)
    changed["meta"]["product_datetime"] = issued
    return changed


def test_a_newer_bulletin_replaces_the_last_one_and_an_older_one_never_does(settings, catalog, public_key):
    net = FakeNet()
    V.run(settings, net=net)
    net.bulletins[("2026", "08", "14", "121951")] = newer(BULLETIN, "2026-08-14T12:00:00+00:00")
    net.etag = '"2"'
    assert V.run(settings, net=net)["published"] is True
    assert published(settings, public_key)["issuedAt"] == at("2026-08-14T12:00:00")
    net.bulletins[("2026", "08", "14", "130000")] = newer(BULLETIN, "2026-08-14T04:00:00+00:00")
    net.etag = '"3"'
    assert V.run(settings, net=net)["published"] is False
    assert published(settings, public_key)["issuedAt"] == at("2026-08-14T12:00:00")


@pytest.mark.parametrize("failure", [OSError("no network"), urllib.error.HTTPError("u", 503, "down", Message(), None), ValueError("not JSON")])
def test_without_answer_the_last_file_stays_and_the_job_fails(settings, catalog, public_key, failure):
    net = FakeNet()
    V.run(settings, net=net)
    before = published(settings, public_key)
    net.failure = failure
    report = V.run(settings, net=net)
    assert report["aborted"] == "NOT_READ"
    assert published(settings, public_key) == before
    assert json.loads((settings.reports_dir / V.REPORT).read_text())["aborted"] == "NOT_READ"


def broken(change) -> dict:
    bulletin = copy.deepcopy(BULLETIN)
    change(bulletin)
    return bulletin


@pytest.mark.parametrize("change", [
    lambda b: b["product"].pop("periods"),
    lambda b: b["product"].update(periods=[]),
    lambda b: b["meta"].pop("product_datetime"),
    lambda b: b["meta"].update(product_datetime="2026-08-14T04:00:00"),
    lambda b: b["product"]["periods"][0]["timelaps"]["domain_ids"].pop(),
])
def test_a_bulletin_cut_or_changed_is_refused_and_read_again(settings, catalog, change):
    # Never a department taken for green because it is missing.
    net = FakeNet()
    net.bulletins = {("2026", "08", "14", "040056"): broken(change)}
    assert V.run(settings, net=net)["aborted"] == "BAD_BULLETIN"
    assert "vigilance" not in manifest.load_state(settings)
    net.bulletins = {("2026", "08", "14", "040056"): BULLETIN}
    assert V.run(settings, net=net)["published"] is True


def set_items(bulletin: dict, period: int, code: str, items: list) -> None:
    domain = next(d for d in bulletin["product"]["periods"][period]["timelaps"]["domain_ids"] if d["domain_id"] == code)
    domain["phenomenon_items"] = items


def lap(start: str, end: str, color: int) -> dict:
    return {"begin_time": start, "end_time": end, "color_id": color}


def test_spans_are_joined_over_midnight_and_floods_last_the_day():
    bulletin = copy.deepcopy(BULLETIN)
    set_items(bulletin, 0, "74", [
        {"phenomenon_id": "2", "phenomenon_max_color_id": 3, "timelaps_items": [
            lap("2026-08-14T16:00:00Z", "2026-08-14T18:00:00Z", 2), lap("2026-08-14T18:00:00Z", "2026-08-14T22:00:00Z", 3)]},
        {"phenomenon_id": "4", "phenomenon_max_color_id": 2, "timelaps_items": []},
        # Wind: not for a torrent.
        {"phenomenon_id": "1", "phenomenon_max_color_id": 4, "timelaps_items": [lap("2026-08-14T04:00:00Z", "2026-08-14T22:00:00Z", 4)]},
    ])
    set_items(bulletin, 1, "74", [
        {"phenomenon_id": "2", "phenomenon_max_color_id": 3, "timelaps_items": [
            lap("2026-08-14T22:00:00Z", "2026-08-15T02:00:00Z", 3), lap("2026-08-15T02:00:00Z", "2026-08-15T22:00:00Z", 1)]},
    ])
    assert V.parse(bulletin)["warnings"]["74"] == [
        ["FLOOD", 2, at("2026-08-14T04:00:00"), at("2026-08-14T22:00:00")],
        ["RAIN", 2, at("2026-08-14T16:00:00"), at("2026-08-14T18:00:00")],
        ["RAIN", 3, at("2026-08-14T18:00:00"), at("2026-08-15T02:00:00")],
    ]


def test_the_last_bulletin_of_the_index():
    index = {"2025": {"12": {"31": {"235959": FILES}}}, "2026": {"01": {"01": {"050004": FILES, "090000": ["x.pdf"]}}}}
    assert V.last_bulletin(index) == "metropole/2026/01/01/050004/CDP_CARTE_EXTERNE.json"
    with pytest.raises(V.BadBulletin):
        V.last_bulletin({"2026": {}})


def test_without_catalog_the_job_says_so(settings):
    assert V.run(settings, net=FakeNet())["aborted"] in ("FAILED", "NOT_READ")
    assert "vigilance" not in manifest.load_state(settings)


def test_the_table_of_the_catchments_names_mainland_departments():
    table = json.loads(D.DATA.read_text(encoding="utf-8"))
    assert len(table) > 80 and all(len(codes) > 1 and set(codes) <= set(D.MAINLAND) for codes in table.values())
    assert len(D.MAINLAND) == 96


@pytest.mark.parametrize(("aborted", "status"), [(None, 0), ("ALREADY_RUNNING", 0), ("NOT_READ", 1)])
def test_the_command(monkeypatch, settings, capsys, aborted, status):
    monkeypatch.setattr(cli, "load_settings", lambda: settings)
    monkeypatch.setattr(V, "run", lambda s: {"job": "vigilance", **({"aborted": aborted} if aborted else {})})
    assert cli.main(["job", "vigilance"]) == status
    assert json.loads(capsys.readouterr().out)["job"] == "vigilance"
