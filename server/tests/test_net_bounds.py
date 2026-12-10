from __future__ import annotations

import http.client
import io

import pytest

from dcserver.predictions.net import Net, ResponseTooLarge
from dcserver.tiles.pmtiles import RemoteArchive


class Socket:
    def __init__(self, raw: bytes) -> None:
        self.raw = raw

    def makefile(self, *_args, **_kwargs):
        return io.BytesIO(self.raw)


def _answers(monkeypatch, raw: bytes) -> list[str]:
    """urlopen answering the real `HTTPResponse` of the bytes [raw]."""
    calls: list[str] = []

    def urlopen(request, timeout=None):
        calls.append(request.full_url)
        response = http.client.HTTPResponse(Socket(raw))
        response.begin()
        return response

    monkeypatch.setattr("urllib.request.urlopen", urlopen)
    return calls


def _net(**kwargs) -> Net:
    return Net("agent", {}, sleep=lambda _: None, **kwargs)


@pytest.mark.parametrize("raw", [
    b"HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhello",
    b"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n",
    b"HTTP/1.0 200 OK\r\n\r\nhello",
])
def test_an_answer_up_to_the_limit_is_read(monkeypatch, raw):
    _answers(monkeypatch, raw)
    assert _net(max_bytes=5).get_bytes("https://x.example") == b"hello"
    assert _net().get_bytes("https://x.example") == b"hello"


@pytest.mark.parametrize("raw", [
    b"HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\nhello!",
    b"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n6\r\nhello!\r\n0\r\n\r\n",
    b"HTTP/1.0 200 OK\r\n\r\nhello!",
])
def test_a_longer_answer_is_refused_without_a_retry(monkeypatch, raw):
    calls = _answers(monkeypatch, raw)
    with pytest.raises(ResponseTooLarge, match=r"https://x\.example is longer than 5 bytes"):
        _net(max_bytes=5).get_bytes("https://x.example", {"key": "secret"})
    assert len(calls) == 1


def test_a_tile_archive_answering_more_than_the_range_is_not_read_whole(monkeypatch):
    calls = _answers(monkeypatch, b"HTTP/1.1 200 OK\r\nContent-Length: 1000000000000\r\n\r\n")
    with pytest.raises(ResponseTooLarge, match="was Range ignored"):
        RemoteArchive("https://x.example/planet.pmtiles", "agent", retries=0)
    assert len(calls) == 1


@pytest.mark.parametrize("raw", [
    b"HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nhello",
    b"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\na\r\nhello",
])
def test_a_cut_answer_is_still_an_error_and_tried_again(monkeypatch, raw):
    calls = _answers(monkeypatch, raw)
    with pytest.raises(http.client.IncompleteRead):
        _net().get_bytes("https://x.example")
    assert len(calls) == 2
