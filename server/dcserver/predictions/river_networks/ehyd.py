"""Discharge of the Austrian river gauges (eHYD, Hydrographischer Dienst; CC BY 4.0, source
"ehyd.gv.at", no key), m³/s. Shown in the app only, the model never read them.

The national service gives the latest value of every gauge and nothing before it (the history of
``fetch_ehyd.py`` is the yearbooks, a few years old). So one call per run, the values seen are kept
here for [KEPT_DAYS], and the mean of a day is that of the values seen in it, when there are
[MIN_SAMPLES] of them over [MIN_SPAN_S] at least. The gauges are ``EHYD_<HZB number>``.
"""
from __future__ import annotations

from datetime import datetime
from typing import TYPE_CHECKING, Any
from zoneinfo import ZoneInfo

from ..days import epoch_day

if TYPE_CHECKING:
    from ..net import Net
    from ..river_gauges import RiverGauges

PROVIDER = "ehyd"
PREFIX = "EHYD_"
ZONE = ZoneInfo("Europe/Vienna")
API = "https://gis.lfrz.gv.at/api/geodata/i000501/ogc/features/v1/collections/i000501:pegel_aktuell/items"
KEPT_DAYS = 3
MIN_SAMPLES = 3
MIN_SPAN_S = 12 * 3600
# How far from 24 h before the latest value the one compared with may be.
DAY_BEFORE_TOLERANCE_S = 3 * 3600


def refresh(store: RiverGauges, net: Net, now: float) -> dict[str, Any]:
    stations = store.stations_of(PROVIDER)
    calls = net.calls
    features = net.get_json(API, {"f": "application/geo+json", "limit": 10000})["features"]
    store.db.execute("CREATE TABLE IF NOT EXISTS samples (code TEXT NOT NULL, at INTEGER NOT NULL, q REAL NOT NULL, PRIMARY KEY (code, at))")
    store.db.execute("DELETE FROM samples WHERE at < ?", (int(now) - KEPT_DAYS * 86400,))
    today = epoch_day(datetime.fromtimestamp(now, ZONE).date())
    latest = 0
    for feature in features:
        found = _value(feature.get("properties") or {})
        if found is None or found[0] not in stations:
            continue
        code, at, q = found
        store.db.execute("INSERT OR REPLACE INTO samples VALUES (?, ?, ?)", (code, at, q))
        samples = list(store.db.execute("SELECT at, q FROM samples WHERE code = ? ORDER BY at", (code,)))
        store.put_latest(code, at, q, _day_before(samples, at))
        _put_days(store, code, samples, today)
        latest += 1
    return {"gauges": len(stations), "calls": net.calls - calls, "latest": latest,
            "withYesterday": store.with_value(today - 1, PROVIDER), "errors": []}


def _value(properties: dict) -> tuple[str, int, float] | None:
    q, stamp = properties.get("wert"), properties.get("zeitpunkt")
    if properties.get("parameter") != "Q" or properties.get("einheit") != "m³/s" or stamp is None:
        return None
    if not isinstance(q, (int, float)) or q < 0:
        return None
    return f"{PREFIX}{properties.get('hzbnr')}", int(datetime.fromisoformat(stamp).timestamp()), float(q)


def _day_before(samples: list[tuple[int, float]], at: int) -> float | None:
    near = [(abs(moment - (at - 86400)), q) for moment, q in samples if abs(moment - (at - 86400)) <= DAY_BEFORE_TOLERANCE_S]
    return min(near)[1] if near else None


def _put_days(store: RiverGauges, code: str, samples: list[tuple[int, float]], today: int) -> None:
    days: dict[int, list[tuple[int, float]]] = {}
    for at, q in samples:
        days.setdefault(epoch_day(datetime.fromtimestamp(at, ZONE).date()), []).append((at, q))
    for day, found in days.items():
        if day < today and len(found) >= MIN_SAMPLES and found[-1][0] - found[0][0] >= MIN_SPAN_S:
            store.put_provisional_daily(code, day, sum(q for _, q in found) / len(found), PROVIDER)
