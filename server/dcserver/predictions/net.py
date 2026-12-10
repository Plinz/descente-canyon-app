"""HTTP of the network readers (``rain_networks``, ``river_networks``), replaced by a fake in the tests."""
from __future__ import annotations

import http.client
import json
import time
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, Callable, Mapping

RETRIED = (429, 500, 502, 503, 504)
ATTEMPTS = 4
# A connection that fails (handshake or read timeout, reset, cut answer) is tried once more only: a
# provider that is really down must not hold the run for [ATTEMPTS] timeouts of 2 minutes a request.
NETWORK_ATTEMPTS = 2
MAX_BYTES = 100 * 1024 * 1024
"""The most a response read into memory may hold: far above any real answer of the providers, far
below what would fill the VPS if one went wrong."""


class ResponseTooLarge(ValueError):
    """An answer longer than the allowed size (not an OSError: it is not retried)."""


def retry_delay(error: Exception, attempt: int) -> float | None:
    """Seconds to wait before the next attempt after [error] on the attempt [attempt] (from 0); None
    to give up. Shared by every HTTP loop of the server's readers."""
    if isinstance(error, urllib.error.HTTPError):
        if error.code not in RETRIED or attempt >= ATTEMPTS - 1:
            return None
        return 65.0 if error.code == 429 else 5.0 * (attempt + 1)
    if isinstance(error, (OSError, http.client.HTTPException)) and attempt < NETWORK_ATTEMPTS - 1:
        return 5.0 * (attempt + 1)
    return None


def retrying(call: Callable[[], Any], sleep: Callable[[float], None] | None = None) -> Any:
    """The result of [call], run again after a pause when [retry_delay] says so: every HTTP request of
    the server's readers goes through here (the retry rule is in one place)."""
    for attempt in range(ATTEMPTS):
        try:
            return call()
        except (OSError, http.client.HTTPException) as error:
            delay = retry_delay(error, attempt)
            if delay is None:
                raise
            (sleep or time.sleep)(delay)
    raise RuntimeError("unreachable")


def read_bounded(response: Any, limit: int, source: str) -> bytes:
    """The whole body of [response], [ResponseTooLarge] beyond [limit] bytes. A body of announced length
    is read with `read()`, which alone raises on a cut answer (`read(n)` returns what came)."""
    length = getattr(response, "length", None)
    if length is None:
        data = response.read(limit + 1)
    elif length <= limit:
        data = response.read()
    else:
        data = None
    if data is None or len(data) > limit:
        raise ResponseTooLarge(f"the answer of {source} is longer than {limit} bytes")
    return data


class Net:
    def __init__(self, user_agent: str, env: Mapping[str, str], timeout: int = 120,
                 sleep: Callable[[float], None] | None = None, max_bytes: int = MAX_BYTES) -> None:
        self.user_agent, self.env, self.timeout, self.max_bytes = user_agent, env, timeout, max_bytes
        # time.sleep is looked up when called, so a test replacing it is obeyed.
        self.sleep = sleep or (lambda seconds: time.sleep(seconds))
        self.calls = 0

    def key(self, name: str) -> str | None:
        """A secret of the environment (``deploy/env.example``), None when not set."""
        return (self.env.get(name) or "").strip() or None

    def _request(self, url: str, params: dict | None, form: dict | None, body: Any, headers: dict | None) -> urllib.request.Request:
        if params:
            url = f"{url}?{urllib.parse.urlencode(params)}"
        data, sent = None, {"User-Agent": self.user_agent, **(headers or {})}
        if form is not None:
            data = urllib.parse.urlencode(form).encode("utf-8")
        elif body is not None:
            data, sent = json.dumps(body).encode("utf-8"), {"Content-Type": "application/json", **sent}
        return urllib.request.Request(url, data=data, headers=sent)

    def get_bytes(self, url: str, params: dict | None = None, form: dict | None = None, body: Any = None,
                  headers: dict | None = None, max_bytes: int | None = None) -> bytes:
        """GET [url] with [params]; a POST of [form] (url-encoded) or [body] (JSON) when given. An answer
        longer than [max_bytes] (default: the Net's) raises [ResponseTooLarge], without a retry."""
        request = self._request(url, params, form, body, headers)
        limit = self.max_bytes if max_bytes is None else max_bytes
        self.calls += 1

        def once() -> bytes:
            with urllib.request.urlopen(request, timeout=self.timeout) as response:
                return read_bounded(response, limit, request.full_url.split("?")[0])

        return retrying(once, self.sleep)

    def open(self, url: str, headers: dict | None = None):
        """The response of a GET, to read as a stream (big files; the caller closes it). Same retries as
        [get_bytes]; an HTTP error status that is not retried is raised for the caller to interpret."""
        request = self._request(url, None, None, None, headers)
        self.calls += 1
        return retrying(lambda: urllib.request.urlopen(request, timeout=self.timeout), self.sleep)

    def get_text(self, url: str, params: dict | None = None, encoding: str = "utf-8", **request: Any) -> str:
        return self.get_bytes(url, params, **request).decode(encoding, errors="replace")

    def get_json(self, url: str, params: dict | None = None, **request: Any) -> Any:
        return json.loads(self.get_bytes(url, params, **request).decode("utf-8-sig"))
