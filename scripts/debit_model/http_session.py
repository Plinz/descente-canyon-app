"""``http_json`` for the sites that are not a plain JSON API: cookies kept between requests, form
POSTs, text or bytes answers. Same retries and User-Agent."""
from __future__ import annotations

import http.cookiejar
import time
import urllib.parse
import urllib.request

from http_json import USER_AGENT


class Session:
    def __init__(self, retries: int = 5, timeout: float = 300, pause_s: float = 10.0,
                 headers: dict | None = None) -> None:
        self.retries, self.timeout, self.pause_s = retries, timeout, pause_s
        self.headers = {"User-Agent": USER_AGENT, **(headers or {})}
        self.cookies = http.cookiejar.CookieJar()
        self._opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.cookies))

    def get_bytes(self, url: str, form: dict | None = None, headers: dict | None = None) -> bytes:
        """GET [url], or POST [form] url-encoded. Raises RuntimeError after every attempt failed."""
        data = None if form is None else urllib.parse.urlencode(form).encode("utf-8")
        for attempt in range(self.retries):
            try:
                request = urllib.request.Request(url, data=data, headers={**self.headers, **(headers or {})})
                with self._opener.open(request, timeout=self.timeout) as response:
                    return response.read()
            except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
                print(f"error {error!r} {url[:140]}", flush=True)
            time.sleep(self.pause_s * (attempt + 1))
        raise RuntimeError(url[:300])

    def get_text(self, url: str, form: dict | None = None, headers: dict | None = None,
                 encoding: str = "utf-8") -> str:
        return self.get_bytes(url, form, headers).decode(encoding, errors="replace")
