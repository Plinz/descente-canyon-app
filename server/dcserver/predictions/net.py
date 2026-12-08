"""HTTP of the network readers (``rain_networks``, ``river_networks``), replaced by a fake in the tests."""
from __future__ import annotations

import json
import time
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, Callable, Mapping

RETRIED = (429, 500, 502, 503, 504)
ATTEMPTS = 4


class Net:
    def __init__(self, user_agent: str, env: Mapping[str, str], timeout: int = 120,
                 sleep: Callable[[float], None] = time.sleep) -> None:
        self.user_agent, self.env, self.timeout, self.sleep = user_agent, env, timeout, sleep
        self.calls = 0

    def key(self, name: str) -> str | None:
        """A secret of the environment (``deploy/env.example``), None when not set."""
        return (self.env.get(name) or "").strip() or None

    def get_bytes(self, url: str, params: dict | None = None, form: dict | None = None, body: Any = None,
                  headers: dict | None = None) -> bytes:
        """GET [url] with [params]; a POST of [form] (url-encoded) or [body] (JSON) when given."""
        if params:
            url = f"{url}?{urllib.parse.urlencode(params)}"
        data, sent = None, {"User-Agent": self.user_agent, **(headers or {})}
        if form is not None:
            data = urllib.parse.urlencode(form).encode("utf-8")
        elif body is not None:
            data, sent = json.dumps(body).encode("utf-8"), {"Content-Type": "application/json", **sent}
        request = urllib.request.Request(url, data=data, headers=sent)
        self.calls += 1
        for attempt in range(ATTEMPTS):
            try:
                with urllib.request.urlopen(request, timeout=self.timeout) as response:
                    return response.read()
            except urllib.error.HTTPError as error:
                if error.code not in RETRIED or attempt == ATTEMPTS - 1:
                    raise
                self.sleep(65 if error.code == 429 else 5 * (attempt + 1))
        raise RuntimeError("unreachable")

    def get_text(self, url: str, params: dict | None = None, encoding: str = "utf-8", **request: Any) -> str:
        return self.get_bytes(url, params, **request).decode(encoding, errors="replace")

    def get_json(self, url: str, params: dict | None = None, **request: Any) -> Any:
        return json.loads(self.get_bytes(url, params, **request).decode("utf-8-sig"))
