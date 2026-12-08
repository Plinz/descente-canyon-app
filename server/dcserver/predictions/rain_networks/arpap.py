"""Rain of the ARPA Piemonte rain gauges (open data, no key), local days (Rome time).

Each run reads:

* the real-time feed (``/api_realtime/data_pie``: hourly values of the last 3 days, [REALTIME_PAGE]
  rows a page): ``cum_rain_1h``, an hour stamped 01:00 holding the rain of 00:00-01:00;
* the validated daily rain (``/meteoidro/dati_giornalieri_meteo``, ``ptot``, about 4 days late) of
  every point: it replaces the real-time sums.

The asset's gauges carry their real-time ``stationCode``.
"""
from __future__ import annotations

import urllib.parse
from datetime import date, datetime
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day
from . import Day, Read, Sample

PREFIX = "ARPAP_"
ZONE = ZoneInfo("Europe/Rome")
REALTIME_API = "https://utility.arpa.piemonte.it/api_realtime/data_pie"
DAILY_API = "https://utility.arpa.piemonte.it/meteoidro/dati_giornalieri_meteo/"
REALTIME_PAGE = 10000
DAILY_PAGE = 5000
MAX_PAGES = 10


def read(ctx: Read) -> Iterator[Day | Sample]:
    code_of = {s["stationCode"]: code for code, s in ctx.stations.items() if s.get("stationCode")}
    for row in _pages(ctx, REALTIME_API, {"page_size": REALTIME_PAGE}):
        code, mm, stamp = code_of.get(row.get("station_code")), row.get("cum_rain_1h"), row.get("date")
        if code is not None and mm is not None and stamp:
            yield Sample(code, int(datetime.fromisoformat(stamp).timestamp()), float(mm))
    for row in _pages(ctx, DAILY_API, {"data_min": day_of(ctx.first_day).isoformat(), "page_size": DAILY_PAGE}):
        point = urllib.parse.urlsplit(row.get("fk_id_punto_misura_meteo") or "").path.rstrip("/").rsplit("/", 1)[-1]
        if row.get("ptot") is not None and row.get("data"):
            yield Day(PREFIX + point, epoch_day(date.fromisoformat(row["data"])), float(row["ptot"]))


def _pages(ctx: Read, url: str, params: dict) -> Iterator[dict]:
    """Every row of a paged answer (``data``/``total_pages`` of the real-time API, ``results``/
    ``next`` of the historic one); a failed page is reported and ends the answer."""
    for page in range(1, MAX_PAGES + 1):
        try:
            payload = ctx.net.get_json(url, {**params, "page": page})
        except Exception as error:  # noqa: BLE001 - the other feed is still read
            ctx.errors.append(f"{url.rsplit('/', 2)[-2]}: {error!r}"[:200])
            return
        yield from payload.get("data") or payload.get("results") or []
        last = payload.get("total_pages")
        if (page >= last) if last is not None else not payload.get("next"):
            return
