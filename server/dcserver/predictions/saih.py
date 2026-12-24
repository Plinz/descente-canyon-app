"""SAIH Ebro Open Data API (Confederación Hidrográfica del Ebro, Spain, ``DC_SAIH_API_KEY``).

``?senal=<codes>&apikey=`` answers the latest value of each signal (a list),
``&inicio=YYYY-MM-DDTHH:MM:SS`` the 24 hours of quarter hours after that local time
(``{"info", "senales"}``): at most 5 calls a minute, 100 signals a call, the last 365 days, times in
Spanish local time. One [SaihClient] serves the river gauges and the rain gauges of a run, so the
pace holds across both.
"""
from __future__ import annotations

import math
from collections import defaultdict
from datetime import date, datetime, timedelta
from typing import TYPE_CHECKING, Any, Callable
from zoneinfo import ZoneInfo

from .days import EPOCH, epoch_day

if TYPE_CHECKING:
    from .river_gauges import RiverGauges

API = "https://www.saihebro.com/datos/apiopendata"
ZONE = ZoneInfo("Europe/Madrid")
CALL_GAP_S = 13.0
SIGNALS_PER_CALL = 100
KEPT_DAYS = 364


class SaihClient:
    """Calls the API for a list of signals, 100 at a time, [CALL_GAP_S] apart (the first call of the
    run excepted); errors are reported with the key hidden."""

    def __init__(self, fetch_json: Callable[[str, dict], Any], key: str | None, sleep: Callable[[float], None] = lambda _: None) -> None:
        self.fetch_json = fetch_json
        self.key = key
        self.sleep = sleep
        self.calls = 0

    def rows(self, signals: list[str], params: dict, errors: list[str]) -> list[dict] | None:
        """The rows answered for every signal, None when a call fails (its error added to [errors])."""
        assert self.key, "no key"
        rows: list[dict] = []
        for index in range(0, len(signals), SIGNALS_PER_CALL):
            if self.calls:
                self.sleep(CALL_GAP_S)
            self.calls += 1
            try:
                payload = self.fetch_json(API, {"senal": ",".join(signals[index:index + SIGNALS_PER_CALL]), **params, "apikey": self.key})
            except Exception as error:  # noqa: BLE001 - one call never stops the others
                errors.append(repr(error).replace(self.key, "<key>")[:200])
                return None
            # A list for the latest values, {"info", "senales"} for a period.
            rows += (payload.get("senales") or []) if isinstance(payload, dict) else (payload or [])
        return rows


def values(rows: list[dict], code_of: dict[str, str]) -> dict[str, list[tuple[int, float]]]:
    """(epoch second, value) of each station in time order, from SAIH rows (local times); negative
    and non-finite values left out."""
    out: dict[str, list[tuple[int, float]]] = defaultdict(list)
    for row in rows:
        code, value, stamp = code_of.get(row.get("senal")), row.get("valor"), row.get("fecha")
        if code is None or value is None or not stamp:
            continue
        try:
            moment = datetime.strptime(stamp, "%Y-%m-%d %H:%M:%S").replace(tzinfo=ZONE)
            number = float(value)
        except (TypeError, ValueError):
            continue
        if math.isfinite(number) and number >= 0:
            out[code].append((int(moment.timestamp()), number))
    for series in out.values():
        series.sort()
    return out



def local_midnight(day: int) -> datetime:
    """00:00 Spanish local time of the epoch day [day]."""
    return datetime.combine(EPOCH + timedelta(days=day), datetime.min.time()).replace(tzinfo=ZONE)


def local_day_of(moment: int) -> int:
    """The Spanish local epoch day of an epoch second."""
    return epoch_day(datetime.fromtimestamp(moment, ZONE).date())


# River gauge refresh (``river_gauges.py``)

PROVIDER = "saih"
SOURCE = "SAIH"
GAUGE_DAYS_PER_RUN = 6
# A daily mean needs values in most of the day's hours: some gauges lose quarter hours.
MIN_DAY_HOURS = 18
# The last days are asked again for the gauges still without their mean: some send hours late.
GAUGE_RECHECK_DAYS = 7


def refresh_latest(store: RiverGauges, client: SaihClient, now: float) -> dict[str, Any]:
    """The latest values and the change over 24 hours only (``live_rivers.py``)."""
    code_of = {s["signal"]: code for code, s in store.stations_of(PROVIDER).items() if s.get("signal")}
    report: dict[str, Any] = {"gauges": len(code_of), "calls": 0, "errors": []}
    if not client.key:
        report["errors"].append("no DC_SAIH_API_KEY")
        return report
    calls_before = client.calls
    _latest(store, lambda params: client.rows(sorted(code_of), params, report["errors"]), code_of, datetime.fromtimestamp(now, ZONE), report)
    report["calls"] = client.calls - calls_before
    return report


def _latest(store: RiverGauges, get: Callable[[dict], list[dict] | None], code_of: dict[str, str], local_now: datetime, report: dict) -> None:
    latest = get({})
    if latest is None:
        return
    current = values(latest, code_of)
    start = (local_now - timedelta(hours=25)).replace(minute=0, second=0, microsecond=0)
    before = values(get({"inicio": start.strftime("%Y-%m-%dT%H:%M:%S")}) or [], code_of)
    for code, series in current.items():
        at, q = series[-1]
        earlier = [v for t, v in before.get(code, []) if t <= at - 24 * 3600]
        store.put_latest(code, at, q, earlier[-1] if earlier else None)
    report["latest"] = len(current)


def refresh_gauges(store: RiverGauges, client: SaihClient, now: float) -> dict[str, Any]:
    """The latest values (one call) and the 24 hours before the run (one call) for the change over 24
    hours; the daily mean of each local day missing since the latest ``seriesEnd`` (one call a day,
    the latest days first, at most [GAUGE_DAYS_PER_RUN] a run): what the site's daily statistics
    give, the mean of the day's quarter hours. The last [GAUGE_RECHECK_DAYS] days already read are
    asked again for the gauges still without their mean."""
    stations = {code: s for code, s in store.stations_of(PROVIDER).items() if s.get("signal")}
    report: dict[str, Any] = {"gauges": len(stations), "calls": 0, "errors": []}
    if not stations:
        return report
    if not client.key:
        report["errors"].append("no DC_SAIH_API_KEY")
        return report
    code_of = {s["signal"]: code for code, s in stations.items()}
    signals = sorted(code_of)
    calls_before = client.calls

    def get(params: dict, asked: list[str] = signals) -> list[dict] | None:
        return client.rows(asked, params, report["errors"])

    local_now = datetime.fromtimestamp(now, ZONE)
    _latest(store, get, code_of, local_now, report)
    # Daily means of the local days not read yet, the latest first, after the asset's series (the
    # latest seriesEnd: a gauge whose series stops earlier had no values to give for those days).
    yesterday = epoch_day(local_now.date()) - 1
    series_end = max(epoch_day(date.fromisoformat(s["seriesEnd"])) for s in stations.values())
    read = store.read_days(PROVIDER)
    wanted = range(yesterday, max(series_end, yesterday - KEPT_DAYS), -1)
    missing = [d for d in wanted if d not in read]
    again = [d for d in wanted if d in read and d > yesterday - GAUGE_RECHECK_DAYS]
    for day in sorted(missing[:GAUGE_DAYS_PER_RUN] + again, reverse=True):
        first = day not in read
        asked = signals if first else [s for s in signals if store.daily_m3s(code_of[s], day) is None]
        if not asked:
            continue
        rows = get({"inicio": local_midnight(day).replace(tzinfo=None).strftime("%Y-%m-%dT%H:%M:%S")}, asked)
        if rows is None:
            break
        for code, series in values(rows, code_of).items():
            of_day = [(t, v) for t, v in series if local_day_of(t) == day]
            if len({t // 3600 for t, _ in of_day}) >= MIN_DAY_HOURS:
                store.put_daily(code, day, sum(v for _, v in of_day) / len(of_day), SOURCE)
        store.mark_read(PROVIDER, day)
        report.setdefault("days" if first else "askedAgain", []).append((EPOCH + timedelta(days=day)).isoformat())
    report["missingDays"] = max(0, len(missing) - len(report.get("days", [])))
    report["calls"] = client.calls - calls_before
    report["errors"] = report["errors"][:5]
    return report
