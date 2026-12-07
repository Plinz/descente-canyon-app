"""JSON over HTTP for the download scripts (``fetch_*.py``): retries with a growing pause, a fixed
User-Agent, the error printed and the run stopped only when every attempt failed."""
from __future__ import annotations

import json
import time
import urllib.error
import urllib.parse
import urllib.request
from typing import Any

USER_AGENT = "DescenteCanyonDebitModel/3"


def get_json(url: str, params: dict | None = None, body: Any = None, retries: int = 5, timeout: float = 300,
             pause_s: float = 10.0) -> Any:
    """GET [url] (with the query [params]), or POST [body] as JSON; parsed answer. Raises RuntimeError
    after [retries] failed attempts, pausing [pause_s] × attempt number between them."""
    full = url if not params else f"{url}?{urllib.parse.urlencode(params)}"
    data = None if body is None else json.dumps(body).encode("utf-8")
    headers = {"User-Agent": USER_AGENT}
    if data is not None:
        headers["Content-Type"] = "application/json"
    for attempt in range(retries):
        try:
            request = urllib.request.Request(full, data=data, method="POST" if data is not None else "GET", headers=headers)
            with urllib.request.urlopen(request, timeout=timeout) as response:
                return json.loads(response.read().decode("utf-8"))
        except urllib.error.HTTPError as error:
            print(f"HTTP {error.code} {full[:140]}", flush=True)
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {full[:140]}", flush=True)
        time.sleep(pause_s * (attempt + 1))
    raise RuntimeError(full[:300])
