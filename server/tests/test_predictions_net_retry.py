from __future__ import annotations

import io
import ssl
import urllib.error

import pytest

from dcserver.predictions import bafu as BAFU
from dcserver.predictions import weather as W
from dcserver.predictions.net import ATTEMPTS, NETWORK_ATTEMPTS, Net, retry_delay


class Answer(io.BytesIO):
    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False


def _opener(monkeypatch, outcomes):
    """urlopen answering [outcomes] one after the other (an exception is raised)."""
    calls = []

    def urlopen(request, timeout=None):
        calls.append(request.full_url)
        outcome = outcomes[min(len(calls), len(outcomes)) - 1]
        if isinstance(outcome, Exception):
            raise outcome
        return Answer(outcome)

    monkeypatch.setattr("urllib.request.urlopen", urlopen)
    return calls


def _http(code):
    return urllib.error.HTTPError("https://x.example", code, "boom", {}, None)


def test_a_failed_handshake_is_tried_once_more(monkeypatch):
    slept = []
    handshake = urllib.error.URLError(TimeoutError("_ssl.c:1018: The handshake operation timed out"))
    calls = _opener(monkeypatch, [handshake, b"ok"])
    assert Net("agent", {}, sleep=slept.append).get_bytes("https://x.example") == b"ok"
    assert len(calls) == 2 and slept == [5.0]


def test_a_connection_down_is_not_tried_forever(monkeypatch):
    calls = _opener(monkeypatch, [ConnectionResetError("reset"), ssl.SSLError("eof"), TimeoutError()])
    with pytest.raises(OSError):
        Net("agent", {}, sleep=lambda _: None).get_bytes("https://x.example")
    assert len(calls) == NETWORK_ATTEMPTS


def test_http_errors_keep_their_rule(monkeypatch):
    calls = _opener(monkeypatch, [_http(404)])
    with pytest.raises(urllib.error.HTTPError):
        Net("agent", {}, sleep=lambda _: None).get_bytes("https://x.example")
    assert len(calls) == 1
    calls = _opener(monkeypatch, [_http(503)])
    with pytest.raises(urllib.error.HTTPError):
        Net("agent", {}, sleep=lambda _: None).get_bytes("https://x.example")
    assert len(calls) == ATTEMPTS
    assert retry_delay(_http(429), 0) == 65.0 and retry_delay(_http(500), 1) == 10.0 and retry_delay(ValueError(), 0) is None


def test_weather_and_swiss_calls_use_the_same_rule(monkeypatch):
    monkeypatch.setattr("time.sleep", lambda _: None)
    cut = urllib.error.URLError(TimeoutError("timed out"))
    calls = _opener(monkeypatch, [cut, b'{"a": 1}'])
    assert W.http_fetch_json("https://x.example", {}, "agent") == {"a": 1} and len(calls) == 2
    calls = _opener(monkeypatch, [cut, b'{"b": 2}'])
    assert BAFU.http_post_json("https://x.example", {}, "agent") == {"b": 2} and len(calls) == 2


def test_the_gauge_files_and_the_site_pages_retry_too(monkeypatch):
    from types import SimpleNamespace

    from dcserver.predictions import gauges as G
    from dcserver.predictions import job as J

    monkeypatch.setattr("time.sleep", lambda _: None)
    cut = urllib.error.URLError(TimeoutError("timed out"))
    calls = _opener(monkeypatch, [cut, b"file"])
    assert G.http_stream("https://x.example/f.csv", "agent").read() == b"file" and len(calls) == 2
    # The statuses the gauge tables read keep their meaning, without a retry.
    calls = _opener(monkeypatch, [_http(404)])
    assert G.http_stream("https://x.example/f.csv", "agent") is None and len(calls) == 1
    calls = _opener(monkeypatch, [_http(304)])
    assert G.http_stream("https://x.example/f.csv", "agent", if_modified_since="x") is G.NOT_MODIFIED and len(calls) == 1
    calls = _opener(monkeypatch, [_http(503), b"page"])
    sources = J.default_sources(SimpleNamespace(user_agent="agent"))
    assert sources.fetch_text("https://x.example/grid") == "page" and len(calls) == 2
