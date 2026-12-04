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
from typing import Any, Callable
from zoneinfo import ZoneInfo

API = "https://www.saihebro.com/datos/apiopendata"
ZONE = ZoneInfo("Europe/Madrid")
CALL_GAP_S = 13.0
SIGNALS_PER_CALL = 100
KEPT_DAYS = 364
EPOCH = date(1970, 1, 1)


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


def epoch_day(day: date) -> int:
    return (day - EPOCH).days


def local_midnight(day: int) -> datetime:
    """00:00 Spanish local time of the epoch day [day]."""
    return datetime.combine(EPOCH + timedelta(days=day), datetime.min.time()).replace(tzinfo=ZONE)


def local_day_of(moment: int) -> int:
    """The Spanish local epoch day of an epoch second."""
    return epoch_day(datetime.fromtimestamp(moment, ZONE).date())
