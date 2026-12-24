"""Swiss federal river gauges: FOEN/BAFU hydrological observations (open data, no key).

The BAFU data platform answers GraphQL queries (``POST https://data.bafu.admin.ch/api``, anonymous):
``data_1day_mean`` (a Swiss local day, stamped at its start in UTC), ``data_1hour_mean`` (an hour,
stamped at its start) and ``data_live`` (values every 5 to 10 minutes of the last 12 hours, 9 to 19
minutes late). A query answers at most 10 000 rows (refused beyond, never cut).
"""
from __future__ import annotations

import json
from datetime import datetime, timedelta, timezone
from typing import TYPE_CHECKING, Any, Callable
from zoneinfo import ZoneInfo

from .days import epoch_day, midnight
from .net import Net

if TYPE_CHECKING:
    from .river_gauges import RiverGauges

API = "https://data.bafu.admin.ch/api"
ZONE = ZoneInfo("Europe/Zurich")
MAX_ROWS = 10000

PostJson = Callable[[str, dict], Any]


def http_post_json(url: str, body: dict, user_agent: str, timeout: int = 120) -> dict:
    """POST a JSON body, with a few retries on rate limiting and server errors."""
    return json.loads(Net(user_agent, {}, timeout=timeout).get_bytes(url, body=body).decode("utf-8"))


def utc_stamp(moment: datetime) -> str:
    return moment.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def parse_stamp(stamp: str) -> datetime:
    moment = datetime.fromisoformat(stamp.replace("Z", "+00:00"))
    return moment if moment.tzinfo else moment.replace(tzinfo=timezone.utc)


class BafuClient:
    """Discharge (``Q``) rows of a list of stations; errors are added to the caller's list."""

    def __init__(self, post_json: PostJson | None) -> None:
        self.post_json = post_json
        self.calls = 0

    def _query(self, table: str, codes: list[str], since: datetime, with_station: bool, errors: list[str]) -> list[dict] | None:
        station = '{station: {no: {_in: %s}}}' % json.dumps(codes) if with_station else '{stationNo: {_in: %s}}' % json.dumps(codes)
        fields = "timestamp value station { no }" if with_station else "timestamp value stationNo"
        text = ('{ water { observations { %s(where: {_and: [%s, {parameterName: {_eq: "Q"}}, {timestamp: {_gte: "%s"}}]}, '
                'limit: %d) { %s } } } }' % (table, station, utc_stamp(since), MAX_ROWS, fields))
        self.calls += 1
        try:
            payload = self.post_json(API, {"query": text})
        except Exception as error:  # noqa: BLE001 - one call never stops the others
            errors.append(f"{table}: {error!r}"[:200])
            return None
        if payload.get("errors"):
            errors.append(f"{table}: {payload['errors']!r}"[:200])
            return None
        return ((payload.get("data") or {}).get("water") or {}).get("observations", {}).get(table) or []

    def values(self, table: str, codes: list[str], since: datetime, errors: list[str]) -> dict[str, list[tuple[datetime, float]]] | None:
        """(UTC time, m³/s) of each station in time order, since [since]; None when the call fails.
        The live feed names its station by ``stationNo``, the aggregates by a nested ``station``."""
        live = table == "data_live"
        rows = self._query(table, codes, since, not live, errors)
        if rows is None:
            return None
        out: dict[str, list[tuple[datetime, float]]] = {}
        for row in rows:
            code = row.get("stationNo") if live else (row.get("station") or {}).get("no")
            value, stamp = row.get("value"), row.get("timestamp")
            if code is None or value is None or not stamp or value < 0:
                continue
            out.setdefault(code, []).append((parse_stamp(stamp), float(value)))
        for series in out.values():
            series.sort()
        return out


def local_day(moment: datetime) -> datetime.date:
    """Swiss local calendar day of a daily stamp (the start of that day, in UTC)."""
    return moment.astimezone(ZONE).date()


def window_start(days: int, now: float) -> datetime:
    """Local midnight [days] days before the local day of [now]."""
    local = datetime.fromtimestamp(now, ZONE)
    return datetime.combine(local.date() - timedelta(days=days), datetime.min.time(), ZONE)


# River gauge refresh (``river_gauges.py``)

PROVIDER = "bafu"
SOURCE = "BAFU"
# Yesterday's mean from the hourly means while its daily mean is not published yet.
HOURLY_SOURCE = "BAFU-H"
# The live feed gives up to 144 values a station over [LIVE_HOURS]: [MAX_ROWS] must hold a batch.
CODES_PER_CALL = 50
MAX_DAYS = 40
MIN_DAY_HOURS = 18
LIVE_HOURS = 12
# How far back the hourly reading of the latest values looks (``live_rivers.py``).
LATEST_HOURS = 3


def _put_latest(store: RiverGauges, code: str, live: list[tuple[datetime, float]] | None, hours: list[tuple[datetime, float]]) -> bool:
    """The latest live value (else the last hourly mean) and the one 24 hours before; False without any."""
    values = live or [(moment + timedelta(minutes=30), q) for moment, q in hours[-1:]]
    if not values:
        return False
    at, q = values[-1]
    before = [v for moment, v in hours if moment + timedelta(minutes=30) <= at - timedelta(hours=24)]
    store.put_latest(code, int(at.timestamp()), q, before[-1] if before else None)
    return True


def refresh_latest(store: RiverGauges, client: BafuClient, now: float) -> dict[str, Any]:
    """The latest values and the change over 24 hours only (``live_rivers.py``)."""
    codes = sorted(store.stations_of(PROVIDER))
    report: dict[str, Any] = {"gauges": len(codes), "calls": 0, "errors": [], "latest": 0}
    if client.post_json is None:
        report["errors"].append("no POST access")
        return report
    calls_before = client.calls
    for index in range(0, len(codes), CODES_PER_CALL):
        batch = codes[index:index + CODES_PER_CALL]
        hourly = client.values("data_1hour_mean", batch, datetime.fromtimestamp(now - 27 * 3600, timezone.utc), report["errors"]) or {}
        live = client.values("data_live", batch, datetime.fromtimestamp(now - LATEST_HOURS * 3600, timezone.utc), report["errors"]) or {}
        report["latest"] += sum(_put_latest(store, code, live.get(code), hourly.get(code, [])) for code in batch)
    report["calls"] = client.calls - calls_before
    report["errors"] = report["errors"][:5]
    return report


def refresh(store: RiverGauges, client: BafuClient, now: float) -> dict[str, Any]:
    """Daily means of the local days since the last one kept (``seriesEnd`` the first time, at most
    [MAX_DAYS] back); the latest live value (the last 12 hours); the hourly means since yesterday's
    local midnight: the value 24 hours before the latest one, and yesterday's mean while its daily
    mean is not published yet (at least [MIN_DAY_HOURS] hours)."""
    stations = store.stations_of(PROVIDER)
    report: dict[str, Any] = {"gauges": len(stations), "calls": 0, "errors": []}
    if not stations:
        return report
    if client.post_json is None:
        report["errors"].append("no POST access")
        return report
    calls_before = client.calls
    codes = sorted(stations)
    local_today = datetime.fromtimestamp(now, ZONE).date()
    yesterday = epoch_day(local_today) - 1
    first = max(epoch_day(local_today) - MAX_DAYS, min(store.start_days(stations, SOURCE).values()))
    since_daily = midnight(first, ZONE)
    since_live = datetime.fromtimestamp(now - LIVE_HOURS * 3600, timezone.utc)
    since_hourly = window_start(1, now)
    latest = 0
    for index in range(0, len(codes), CODES_PER_CALL):
        batch = codes[index:index + CODES_PER_CALL]
        for code, series in (client.values("data_1day_mean", batch, since_daily, report["errors"]) or {}).items():
            for moment, q in series:
                store.put_daily(code, epoch_day(local_day(moment)), q, SOURCE)
        hourly = client.values("data_1hour_mean", batch, since_hourly, report["errors"]) or {}
        live = client.values("data_live", batch, since_live, report["errors"]) or {}
        for code in batch:
            hours = hourly.get(code, [])
            latest += _put_latest(store, code, live.get(code), hours)
            day_hours = [v for moment, v in hours if epoch_day(moment.astimezone(ZONE).date()) == yesterday]
            if len(day_hours) >= MIN_DAY_HOURS:
                store.put_provisional_daily(code, yesterday, sum(day_hours) / len(day_hours), HOURLY_SOURCE)
    report["latest"] = latest
    report["withYesterday"] = store.with_value(yesterday, SOURCE, HOURLY_SOURCE)
    report["calls"] = client.calls - calls_before
    report["errors"] = report["errors"][:5]
    return report
