"""The command line: parsing and the dispatch of `job` and `manifest`, the jobs replaced by stubs."""
from __future__ import annotations

import json
import subprocess
from dataclasses import replace

import pytest

from dcserver import cli, manifest
from dcserver.config import ConfigError
from dcserver.jobs import catalog
from dcserver.predictions import job as predictions
from dcserver.tiles import build as tiles


def parse(*argv: str):
    return cli.build_parser().parse_args(list(argv))


def test_job_arguments_and_their_defaults():
    args = parse("job", "catalog")
    assert (args.command, args.name, args.ids, args.limit, args.dry_run, args.pull, args.parts, args.basemap_url) == (
        "job", "catalog", None, None, False, False, None, None)
    args = parse("job", "tiles", "--parts", "base,extras", "--basemap-url", "https://x.example/a.pmtiles")
    assert (args.parts, args.basemap_url) == ("base,extras", "https://x.example/a.pmtiles")
    args = parse("job", "predictions", "--ids", "1,2", "--limit", "3", "--dry-run", "--pull")
    assert (args.ids, args.limit, args.dry_run, args.pull) == ("1,2", 3, True, True)


def test_manifest_arguments_and_their_defaults():
    args = parse("manifest", "message-add", "--id", "m1", "--fr", "Bonjour")
    assert (args.action, args.level, args.en, args.until, args.min_version, args.max_version, args.link) == (
        "message-add", "info", None, None, 0, None, None)
    assert parse("manifest", "min-version", "12").version_code == 12
    args = parse("manifest", "feature", "shares", "off")
    assert (args.name, args.value) == ("shares", "off")


def test_the_servers_listen_on_the_loopback_by_default():
    assert (parse("api").host, parse("api").port) == ("127.0.0.1", 8080)
    assert (parse("admin").host, parse("admin").port) == ("127.0.0.1", 8090)
    assert parse("canyons", "export").output == "-"


@pytest.mark.parametrize("argv", [
    [],
    ["unknown"],
    ["job"],
    ["job", "unknown"],
    ["job", "catalog", "--limit", "many"],
    ["manifest"],
    ["manifest", "message-add", "--id", "m1"],
    ["manifest", "message-add", "--id", "m1", "--fr", "x", "--level", "loud"],
    ["manifest", "feature", "shares", "maybe"],
    ["manifest", "min-version", "one"],
    ["keygen"],
    ["track"],
    ["share"],
    ["canyon-reference"],
])
def test_a_wrong_command_line_exits_with_2(argv, capsys):
    with pytest.raises(SystemExit) as exit_:
        cli.build_parser().parse_args(argv)
    assert exit_.value.code == 2
    assert "usage: dcserver" in capsys.readouterr().err


def test_a_configuration_error_stops_before_any_command(monkeypatch, capsys):
    def broken():
        raise ConfigError("DC_PEPPER is not set")

    monkeypatch.setattr(cli, "load_settings", broken)
    assert cli.main(["job", "catalog"]) == 2
    assert "Configuration error: DC_PEPPER is not set" in capsys.readouterr().err


class Jobs:
    """The jobs replaced: what was called, what they report, the monitoring pings."""

    def __init__(self, monkeypatch, settings) -> None:
        self.calls: list[tuple] = []
        self.pings: list[tuple] = []
        self.report: dict = {"published": True}
        monkeypatch.setattr(cli, "load_settings", lambda: settings)
        monkeypatch.setattr(cli, "_ping", lambda url, suffix, body=b"": self.pings.append((url, suffix, body)))
        monkeypatch.setattr(predictions, "run", self._stub("predictions"))
        monkeypatch.setattr(predictions, "run_reports", self._stub("reports"))
        monkeypatch.setattr(catalog, "run", self._stub("catalog"))
        monkeypatch.setattr(catalog, "run_app_canyons", self._stub("app-canyons"))
        monkeypatch.setattr(tiles, "run", self._stub("tiles"))

    def _stub(self, name):
        def run(settings, *args, **kwargs):
            self.calls.append((name, args, kwargs))
            return self.report

        return run


@pytest.fixture
def monitored(settings):
    return replace(settings, healthchecks_url="https://hc.example/catalog",
                   healthchecks_predictions_url="https://hc.example/predictions")


@pytest.fixture
def jobs(monkeypatch, monitored) -> Jobs:
    return Jobs(monkeypatch, monitored)


def test_the_catalog_job_gets_its_arguments_and_pings_its_check(jobs, capsys):
    assert cli.main(["job", "catalog", "--ids", "21,22", "--limit", "5", "--dry-run"]) == 0
    assert jobs.calls == [("catalog", (), {"ids": [21, 22], "limit": 5, "publish": False})]
    assert [(url, suffix) for url, suffix, _ in jobs.pings] == [
        ("https://hc.example/catalog", "/start"), ("https://hc.example/catalog", "")]
    assert json.loads(capsys.readouterr().out) == {"published": True}


def test_the_predictions_job_gets_its_arguments_and_pings_its_check(jobs):
    assert cli.main(["job", "predictions"]) == 0
    assert jobs.calls == [("predictions", (), {"ids": None, "publish": True})]
    assert [(url, suffix) for url, suffix, _ in jobs.pings] == [
        ("https://hc.example/predictions", "/start"), ("https://hc.example/predictions", "")]


@pytest.mark.parametrize("name", ["catalog", "predictions"])
def test_an_aborted_full_job_fails_and_says_why_to_its_check(jobs, name):
    jobs.report = {"aborted": "ALREADY_RUNNING"}
    assert cli.main(["job", name]) == 1
    url, suffix, body = jobs.pings[-1]
    assert (url, suffix, json.loads(body)) == (f"https://hc.example/{name}", "/fail", {"aborted": "ALREADY_RUNNING"})


@pytest.mark.parametrize("name", ["reports", "app-canyons"])
def test_the_frequent_jobs_ping_nothing_and_give_way_without_failing(jobs, name, capsys):
    for report, code in (({"published": False}, 0), ({"aborted": "ALREADY_RUNNING"}, 0), ({"aborted": "NO_CATALOG"}, 1)):
        jobs.report = report
        assert cli.main(["job", name]) == code
        assert json.loads(capsys.readouterr().out) == report
    assert [call[0] for call in jobs.calls] == [name] * 3
    assert jobs.pings == []


def test_the_tiles_job_takes_the_parts_asked_or_all(jobs):
    assert cli.main(["job", "tiles"]) == 0
    assert cli.main(["job", "tiles", "--parts", "base, extras", "--basemap-url", "https://x.example/a.pmtiles"]) == 0
    jobs.report = {"aborted": "ALREADY_RUNNING"}
    assert cli.main(["job", "tiles"]) == 1
    (_, first, options), (_, second, asked), _ = jobs.calls
    assert first == (tiles.PARTS,) and options["protomaps_url"] is None
    assert second == (("base", "extras"),) and asked["protomaps_url"] == "https://x.example/a.pmtiles"
    assert jobs.pings == []


def test_pull_updates_the_repository_and_a_failure_does_not_stop_the_job(jobs, monitored, monkeypatch, capsys):
    commands = []

    def run(command, **kwargs):
        commands.append(command)
        return subprocess.CompletedProcess(command, 1, stdout="", stderr="no network\n")

    monkeypatch.setattr(cli.subprocess, "run", run)
    assert cli.main(["job", "app-canyons", "--pull"]) == 0
    assert commands == [["git", "-C", str(monitored.repo_dir), "pull", "--ff-only", "--quiet"]]
    assert "git pull failed, building from the current checkout: no network" in capsys.readouterr().err
    assert [call[0] for call in jobs.calls] == ["app-canyons"]


@pytest.fixture
def published(monkeypatch, settings, public_key):
    """`dcserver manifest ...` on the folders of the test; returns what the app would read."""
    monkeypatch.setattr(cli, "load_settings", lambda: settings)

    def run(*argv: str) -> dict:
        assert cli.main(["manifest", *argv]) == 0
        return manifest.read_published_payload(settings.v1_dir, public_key)

    return run


def test_manifest_messages_are_added_replaced_and_removed(published):
    payload = published("message-add", "--id", "m1", "--fr", "Bonjour")
    assert payload["messages"] == [{"id": "m1", "level": "info", "minVersionCode": 0, "maxVersionCode": None, "until": None,
                                    "text": {"fr": "Bonjour"}}]
    published("message-add", "--id", "m2", "--fr", "Deux")
    payload = published("message-add", "--id", "m1", "--fr", "Salut", "--en", "Hi", "--link", "https://dc-app.fr/c/21",
                        "--min-version", "3", "--max-version", "9", "--until", "2027-01-01")
    assert [message["id"] for message in payload["messages"]] == ["m2", "m1"]
    first = payload["messages"][1]
    assert first["text"] == {"fr": "Salut", "en": "Hi"} and first["link"] == "https://dc-app.fr/c/21"
    assert (first["minVersionCode"], first["maxVersionCode"], first["until"]) == (3, 9, "2027-01-01")
    assert [message["id"] for message in published("message-remove", "--id", "m2")["messages"]] == ["m1"]


def test_manifest_features_and_minimum_version(published):
    assert published("feature", "shares", "off")["features"]["shares"] is False
    assert published("feature", "shares", "on")["features"]["shares"] is True
    assert published("min-version", "42")["minVersionCode"] == 42


def test_manifest_show_prints_the_state_and_publishes_nothing(monkeypatch, settings, capsys):
    monkeypatch.setattr(cli, "load_settings", lambda: settings)
    monkeypatch.setattr(manifest, "publish", lambda *_: pytest.fail("nothing to publish"))
    assert cli.main(["manifest", "show"]) == 0
    assert json.loads(capsys.readouterr().out) == manifest.default_state()
    assert not (settings.v1_dir / "manifest.json").exists()
