"""Rain of the rain gauges of the Centro Funzionale of Valle d'Aosta (CC BY 4.0, no key), UTC days.

Read from the public viewer ``str_dataview`` as its station pages do: a session (cookie and CSRF
token of the page, which ``net.Net`` does not keep), then one request per gauge for the hourly rain
of the days wanted, 30 at most.

The training reads the days of the official export (``fetch_vda.py``), which leaves empty a day
measured less than 90 % of the time, and the winter of the gauges without a heater, where the viewer
still shows a total. Here a day is the sum of its hours 00-23 with [MIN_HOURS] of them at least, and
the months of [UNHEATED] are left out (those the export of 2021-2025 mostly leaves empty).
"""
from __future__ import annotations

import http.cookiejar
import json
import re
import urllib.parse
import urllib.request
from collections import defaultdict
from datetime import datetime, timezone
from typing import Iterator

from ..days import day_of, epoch_day
from ..net import Net
from . import Day, Read

PREFIX = "VDA_"
ZONE = timezone.utc
SITE = "https://presidi2.regione.vda.it"
RAIN_PARAMETER = 93
WINDOW_DAYS = 30
MARGIN_DAYS = 3
MIN_HOURS = 22
MAX_FAILURES = 5
# Gauge -> months without a usable value: Vieyes, Ferrachet, Lex Blanche, Maen.
UNHEATED = {
    "1030": (12, 1, 2),
    "1170": (11, 12, 1, 2, 3, 4, 5),
    "1190": (11, 12, 1, 2, 3, 4, 5),
    "1720": (10, 11, 12, 1, 2, 3),
}


class Session:
    """The viewer's cookie and CSRF token (replaced by a fake in the tests)."""

    def __init__(self, net: Net) -> None:
        self.net = net
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.headers = {"User-Agent": net.user_agent, "X-Requested-With": "XMLHttpRequest"}
        page = self._read("str_dataview")
        self.headers["X-CSRF-Token"] = re.search(r"X-CSRF-Token', '(\w+)'", page).group(1)

    def _read(self, path: str, form: dict | None = None) -> str:
        data = None if form is None else urllib.parse.urlencode(form).encode("ascii")
        self.net.calls += 1
        with self.opener.open(urllib.request.Request(f"{SITE}/{path}", data=data, headers=self.headers), timeout=self.net.timeout) as response:
            return response.read().decode("utf-8", errors="replace")

    def post(self, path: str, form: dict) -> dict:
        answer = json.loads(self._read(path, form))
        if answer.get("res") != "OK":
            raise RuntimeError(f"{path}: {str(answer)[:150]}")
        return answer


def read(ctx: Read) -> Iterator[Day]:
    first = max(ctx.first_day - MARGIN_DAYS, ctx.today - WINDOW_DAYS)
    if first >= ctx.today:
        return
    session = Session(ctx.net)
    span = {"aggr": "hh", "from": f"{day_of(first)} 00:00:00", "to": f"{day_of(ctx.today - 1)} 23:59:59"}
    failures = 0
    for code in sorted(ctx.stations):
        station = code.removeprefix(PREFIX)
        try:
            answer = session.post("str_dataview_get_allparams_data", {"id": station, **span})
            values = _daily(answer, UNHEATED.get(station, ()))
        except Exception as error:  # noqa: BLE001 - one gauge never stops the others
            ctx.errors.append(f"{code}: {error!r}"[:200])
            failures += 1
            if failures >= MAX_FAILURES:
                ctx.errors.insert(0, f"stopped after {failures} failures in a row")
                return
            continue
        failures = 0
        for day, mm in values:
            if first <= day < ctx.today:
                yield Day(code, day, mm)


def _daily(answer: dict, left_out_months: tuple[int, ...]) -> list[tuple[int, float]]:
    hours: dict[int, list[float]] = defaultdict(list)
    for parameter in answer["data"]:
        if parameter["parameter_id"] != RAIN_PARAMETER:
            continue
        for stamp, mm in parameter["station_param_values"]:
            if mm is not None and mm >= 0:
                hours[epoch_day(datetime.fromtimestamp(stamp / 1000, timezone.utc).date())].append(float(mm))
    return [(day, round(sum(found), 1)) for day, found in sorted(hours.items())
            if len(found) >= MIN_HOURS and day_of(day).month not in left_out_months]
