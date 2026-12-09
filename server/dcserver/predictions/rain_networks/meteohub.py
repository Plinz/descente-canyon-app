"""Rain of the civil protection networks of central and southern Italy and of the Tuscan one (SIR),
through MeteoHub (Agenzia ItaliaMeteo, CC BY 4.0, no key), local days (Rome time).

These gauges only serve canyons the model learned without one (``serving_gauges.py``). Without an
account MeteoHub answers the last [OPEN_DAYS] days only: the 14 and 30 day sums of a canyon appear
once the server has kept that many days itself.

One request per network and day, of the area of its gauges. The answers are heavy (a value a minute
for most networks), so a day is asked again only while less than [ENOUGH] of the network's gauges are
kept for it. A gauge is known by its position (``stat.lat``/``stat.lon``); ``B13011`` is the rain of
the period ``trange`` ("1,0,60": 60 s) ending at ``ref`` (UTC), ``rel`` 0 an unreliable value.
"""
from __future__ import annotations

from collections import defaultdict
from datetime import datetime, time, timedelta, timezone
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of
from . import Day, Read

PREFIX = "MH_"
ZONE = ZoneInfo("Europe/Rome")
API = "https://meteohub.agenziaitaliameteo.it/api/observations"
RAIN = "B13011"
OPEN_DAYS = 7
ENOUGH = 0.8
# A day needs 18 hours of the 24 (75 %): the Tuscan network (SIR) has kept only about 85 % of its
# quarter hours since 2026-12-05, whatever the day asked for. The sum of such a day can miss some rain.
MIN_SECONDS = 18 * 3600
# Around the outermost gauges of a request.
MARGIN_DEG = 0.01


def code_of(network: str, latitude: float, longitude: float) -> str:
    return f"{PREFIX}{network}_{round(latitude * 1e5)}_{round(longitude * 1e5)}"


def read(ctx: Read) -> Iterator[Day]:
    networks: dict[str, dict[str, dict]] = defaultdict(dict)
    for code, station in ctx.stations.items():
        networks[station["network"]][code] = station
    for day in range(ctx.today - 1, max(ctx.first_day, ctx.today - OPEN_DAYS) - 1, -1):
        for network, stations in sorted(networks.items()):
            if len(ctx.kept.get(day, set()) & stations.keys()) >= ENOUGH * len(stations):
                continue
            try:
                answer = ctx.net.get_json(API, _query(network, stations, day))
            except Exception as error:  # noqa: BLE001 - the other networks are still read
                ctx.errors.append(f"{network} {day_of(day).isoformat()}: {error!r}"[:200])
                continue
            yield from _days(network, stations, day, answer)


def _bounds(day: int) -> tuple[datetime, datetime]:
    """The UTC instants of the local midnights around [day]."""
    start = datetime.combine(day_of(day), time(), ZONE)
    end = datetime.combine(day_of(day) + timedelta(days=1), time(), ZONE)
    return start.astimezone(timezone.utc), end.astimezone(timezone.utc)


def _query(network: str, stations: dict[str, dict], day: int) -> dict:
    start, end = _bounds(day)
    latitudes = [s["latitude"] for s in stations.values()]
    longitudes = [s["longitude"] for s in stations.values()]
    return {
        "q": f"reftime: >={start:%Y-%m-%d %H:%M},<={end:%Y-%m-%d %H:%M};product:{RAIN};license:CCBY_COMPLIANT",
        "networks": network,
        "latmin": round(min(latitudes) - MARGIN_DEG, 5), "latmax": round(max(latitudes) + MARGIN_DEG, 5),
        "lonmin": round(min(longitudes) - MARGIN_DEG, 5), "lonmax": round(max(longitudes) + MARGIN_DEG, 5),
    }


def _days(network: str, stations: dict[str, dict], day: int, answer: dict) -> Iterator[Day]:
    start, end = _bounds(day)
    for entry in answer.get("data") or []:
        position = entry.get("stat") or {}
        if position.get("lat") is None or position.get("lon") is None:
            continue
        code = code_of(network, position["lat"], position["lon"])
        if code not in stations:
            continue
        # A gauge may give the same rain over several periods: each is summed on its own.
        sums: dict[int, float] = defaultdict(float)
        covered: dict[int, int] = defaultdict(int)
        for product in entry.get("prod") or []:
            if product.get("var") != RAIN:
                continue
            period = _period(product.get("trange"))
            if period is None:
                continue
            for value in product.get("val") or []:
                mm = value.get("val")
                if mm is None or mm < 0 or value.get("rel") == 0:
                    continue
                at = datetime.fromisoformat(value["ref"]).replace(tzinfo=timezone.utc)
                if start < at <= end:
                    sums[period] += mm
                    covered[period] += period
        if not covered:
            continue
        best = max(covered, key=covered.get)
        if covered[best] >= MIN_SECONDS:
            yield Day(code, day, sums[best])


def _period(trange: str | None) -> int | None:
    """Seconds of an accumulation ("1,0,900"), None for another kind of value."""
    parts = (trange or "").split(",")
    if len(parts) != 3 or parts[0] != "1" or parts[1] != "0" or not parts[2].isdigit() or int(parts[2]) <= 0:
        return None
    return int(parts[2])
