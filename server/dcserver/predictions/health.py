"""The health of the data sources, for the "Sources" page of the admin tool.

Written after each full run, and after the morning catch-up, in ``predictions/sources-health.json``
from what the server already keeps: the daily values of the river and rain stores, the Météo-France
and MeteoSwiss files, the forecasts of the weather cells and the report of the run. Nothing is asked
to the sources here.

A source may answer without any error and still give nothing for some of its gauges (Hub'Eau in La
Réunion), so every gauge is judged on its own:

* late: no value for [LAG_DAYS] days (the usual publication delay of its network, with a margin);
* zone: [ZONE_MIN] late gauges of a source near each other, stopped the same day;
* starting: a source whose hours are kept but whose first complete day is not built yet (IPMA, which
  gives the last 24 hours only) is not down;
* source down: none of its gauges of the last [ACTIVE_DAYS] days is up to date;
* errors: a source that answers with errors in [ERROR_RUNS] consecutive runs, even though its gauges
  are still up to date (an alert only then: one failed read is common and mends itself).

The last day seen of each gauge is carried from one file to the next: the rain stores only keep a
few weeks.
"""
from __future__ import annotations

import json
import math
import re
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Iterable

from ..publish import atomic_write_bytes
from .days import day_of, epoch_day

FILE = "sources-health.json"
SCHEMA = 1
WINDOW_DAYS = 30
# A gauge is up to date with a value of today - LAG at the latest. Most networks publish the day
# before; the run of 00:20 UTC reads them before they do.
LAG_DAYS = 3
LAG_OF = {"rain:AEMET_": 5}
# Météo-France gauges never seen in the hourly files are mostly read by hand and sent once a month:
# stopped on the last day of a month, they are expected until this long after it.
MONTHLY_LAG_DAYS = 40
# Gauges without a value for longer are listed apart and no longer raise anything.
ACTIVE_DAYS = 90
# Consecutive runs (6 hours apart) in which a source reports errors before they raise an alert.
ERROR_RUNS = 3
ZONE_MIN = 3
ZONE_KM = 60.0
ZONE_DAYS_APART = 1
# Below this share of up-to-date gauges (zones left out) the source is partly late.
PARTIAL_BELOW = 0.8
FULL_DAY_SHARE = 0.9
EMPTY_DAY_SHARE = 0.05
FORECAST_FRESH_H = 30

RIVER_LABELS = {
    "hubeau": "Hub'Eau", "saih": "SAIH Èbre", "bafu": "BAFU (Suisse)", "aca": "ACA (Catalogne)", "arpap": "ARPA Piémont",
    "lombardia": "ARPA Lombardie", "arso": "ARSO (Slovénie)", "hidrosur": "Hidrosur", "guadalquivir": "SAIH Guadalquivir",
    "ehyd": "eHYD (Autriche)", "bolzano": "Tyrol du Sud", "vigicrues_reunion": "Vigicrues Réunion",
}
RAIN_LABELS = {
    "SAIH_": "SAIH Èbre", "AEMET_": "AEMET", "APDK_": "Crète (APD)", "ARPAL_": "ARPA Ligurie", "ARPALOM_": "ARPA Lombardie",
    "ARPAP_": "ARPA Piémont", "ARPAV_": "ARPA Vénétie", "ARSO_": "ARSO (Slovénie)", "BZ_": "Tyrol du Sud",
    "FVG_": "Frioul (OSMER)", "GSA_": "GeoSphere Austria", "HSUR_": "Hidrosur", "LREC_": "Madère (LREC)",
    "RIA_": "RIA (Andalousie)", "SAIHG_": "SAIH Guadalquivir", "SAR_": "ARPA Sardaigne", "TFE_": "Tenerife",
    "TN_": "Meteotrentino", "VDA_": "Vallée d'Aoste", "XEMA_": "Meteocat (XEMA)",
    "DWD_": "DWD (Allemagne)", "IPMA_": "IPMA (Portugal)", "MH_": "MeteoHub (Italie)", "OH_": "OpenHi (Grèce)",
}
OPEN_METEO = "openmeteo"
SITE = "site"


@dataclass
class Gauge:
    code: str
    name: str
    # Epoch days with a value, and the last one ever seen.
    days: set[int] = field(default_factory=set)
    last: int | None = None
    position: tuple[float, float] | None = None
    # Without a position: gauges of the same area are near each other.
    area: str = ""
    canyons: set[int] = field(default_factory=set)
    # The network whose stand-in gauge the app shows while this one is late (river_gauges.stand_ins).
    relay: str | None = None
    # Météo-France only: whether the gauge was ever in an hourly file (None: another network).
    hourly: bool | None = None
    # Hours kept but no complete day yet: a feed of the last 24 hours only (IPMA) starts like this.
    collecting: bool = False

    def seen(self, day: int) -> None:
        self.days.add(day)
        self.last = day if self.last is None else max(self.last, day)


@dataclass
class Source:
    id: str
    label: str
    kind: str  # "river" | "rain"
    gauges: dict[str, Gauge] = field(default_factory=dict)

    @property
    def lag(self) -> int:
        return LAG_OF.get(self.id, LAG_DAYS)


# Collecting the gauges and their days


def river_sources(rivers: Any, today: int) -> list[Source]:
    """[rivers]: river_gauges.RiverGauges."""
    first = today - WINDOW_DAYS
    canyons: dict[str, set[int]] = defaultdict(set)
    for canyon_id, link in rivers.canyons.items():
        canyons[link["code"]].add(int(canyon_id))
    for canyon_id, links in (rivers.display or {}).items():
        for link in links:
            canyons[link["code"]].add(int(canyon_id))
    for canyon_id, link in rivers.preferred.items():
        canyons[link["code"]].add(int(canyon_id))
    for code, stand_in in rivers.stand_ins.items():
        canyons[stand_in] = canyons[code]
    kept: dict[str, set[int]] = defaultdict(set)
    for code, day in rivers.db.execute("SELECT code, day FROM daily WHERE day >= ?", (first,)):
        kept[code].add(int(day))
    last = {code: int(day) for code, day in rivers.db.execute("SELECT code, MAX(day) FROM daily GROUP BY code")}
    latest = {code: int(at) // 86400 for code, at in rivers.db.execute("SELECT code, at FROM latest")}
    sources = []
    for provider, codes in sorted(rivers.by_provider().items()):
        source = Source(f"river:{provider}", RIVER_LABELS.get(provider, provider), "river")
        for code in sorted(codes):
            station = rivers.stations[code]
            gauge = Gauge(code, station.get("label") or code, position=_position(station), canyons=canyons.get(code, set()))
            for day in _shipped_days(station):
                gauge.seen(day)
            for day in kept.get(code, ()):
                gauge.seen(day)
            for day in (last.get(code), latest.get(code)):
                if day is not None:
                    gauge.seen(day)
            source.gauges[code] = gauge
        sources.append(source)
    gauges = {code: gauge for source in sources for code, gauge in source.gauges.items()}
    for code, stand_in in rivers.stand_ins.items():
        relay = gauges.get(stand_in)
        if code in gauges and relay is not None and relay.last is not None and relay.last >= today - LAG_DAYS:
            gauges[code].relay = RIVER_LABELS.get(rivers.stations[stand_in]["provider"], rivers.stations[stand_in]["provider"])
    return sources


def rain_sources(canyon_codes: dict[int, list[str]], networks: Any, saih: Any, gauge_dir: Path) -> list[Source]:
    """[canyon_codes]: the rain gauges each canyon reads; [networks]: rain_store.RainStore and
    [saih]: saih_rain.SaihRain, None when they cannot be opened; [gauge_dir]: the Météo-France and
    MeteoSwiss files (gauges.GaugeTables)."""
    canyons: dict[str, set[int]] = defaultdict(set)
    for canyon_id, codes in canyon_codes.items():
        for code in codes:
            canyons[code].add(canyon_id)
    sources = []

    french = Source("meteofrance", "Météo-France", "rain")
    swiss = Source("meteoswiss", "MétéoSuisse", "rain")
    daily, hourly = _latest_tables(gauge_dir, "FR"), _latest_tables(gauge_dir, "FRH")
    for code in sorted(canyons):
        if code.isdigit():
            department = code[:3] if code.startswith(("97", "98")) else code[:2]
            gauge = Gauge(code, f"Poste {code} (dép. {department})", area=department, canyons=canyons[code], hourly=False)
            _, table = daily.get(department, (None, {}))
            for day in table.get(code, {}):
                gauge.seen(int(day))
            written, table = hourly.get(department, (None, {}))
            if written is not None and code in table:
                gauge.seen(written - 1)
                gauge.hourly = True
            french.gauges[code] = gauge
        elif code.startswith(("CHS_", "CHP_")):
            gauge = Gauge(code, f"Station {code.split('_', 1)[1]}", canyons=canyons[code])
            for day in _latest_table(gauge_dir, code)[1]:
                gauge.seen(int(day))
            swiss.gauges[code] = gauge
    sources.extend(source for source in (french, swiss) if source.gauges)

    stores = []
    sampled = networks.sampled_codes() if networks is not None and hasattr(networks, "sampled_codes") else set()
    if networks is not None:
        stores += [(prefix, stations, networks.values) for prefix, stations in sorted(networks.stations.items())]
    if saih is not None and saih.stations:
        stores.append(("SAIH_", saih.stations, saih.values))
    for prefix, stations, values in stores:
        source = Source(f"rain:{prefix}", RAIN_LABELS.get(prefix, prefix.rstrip("_")), "rain")
        for code, station in sorted(stations.items()):
            gauge = Gauge(code, station.get("label") or code, position=_position(station), canyons=canyons.get(code, set()))
            for day in values(code):
                gauge.seen(day)
            gauge.collecting = code in sampled
            source.gauges[code] = gauge
        sources.append(source)
    return sources


def _position(station: dict) -> tuple[float, float] | None:
    latitude, longitude = station.get("latitude"), station.get("longitude")
    return None if latitude is None or longitude is None else (float(latitude), float(longitude))


def _shipped_days(station: dict) -> Iterable[int]:
    start = station.get("recentStart")
    if start is None:
        return []
    return [int(start) + offset for offset, value in enumerate(station.get("recent") or []) if value is not None]


def _latest_table(directory: Path, key: str) -> tuple[int | None, dict]:
    """(epoch day of the file, its table) of the last copy of [key] (gauges.GaugeTables)."""
    pattern = re.compile(re.escape(key) + r"_(\d{4}-\d{2}-\d{2})\.json")
    found = sorted((m.group(1), path) for path in directory.glob(f"{key}_*.json") if (m := pattern.fullmatch(path.name)))
    if not found:
        return None, {}
    written, path = found[-1]
    try:
        data = json.loads(path.read_text())
    except (OSError, ValueError):
        return None, {}
    table = data.get("table", data) if isinstance(data, dict) else {}
    return epoch_day(date.fromisoformat(written)), table


def _latest_tables(directory: Path, kind: str) -> dict[str, tuple[int | None, dict]]:
    """Department -> its last table of [kind] (``FR`` daily, ``FRH`` hourly)."""
    departments = {path.name.split("_")[1] for path in directory.glob(f"{kind}_*.json")}
    return {department: _latest_table(directory, f"{kind}_{department}") for department in departments}


# Judging


def _state(gauge: Gauge, today: int, lag: int) -> str:
    if gauge.last is None or gauge.last < today - ACTIVE_DAYS:
        return "none"
    if gauge.hourly is False and day_of(gauge.last + 1).day == 1:
        lag = max(lag, MONTHLY_LAG_DAYS)
    return "ok" if gauge.last >= today - lag else "late"


def _km(a: tuple[float, float], b: tuple[float, float]) -> float:
    lat = math.radians((a[0] + b[0]) / 2)
    return 111.2 * math.hypot(a[0] - b[0], (a[1] - b[1]) * math.cos(lat))


def _near(a: Gauge, b: Gauge) -> bool:
    if abs(a.last - b.last) > ZONE_DAYS_APART:
        return False
    if a.position is not None and b.position is not None:
        return _km(a.position, b.position) <= ZONE_KM
    return a.area == b.area


def zones_of(late: list[Gauge]) -> list[list[Gauge]]:
    """The groups of at least [ZONE_MIN] late gauges linked one to the next by [_near]."""
    left = list(late)
    groups = []
    while left:
        group = [left.pop(0)]
        for member in group:
            near = [g for g in left if _near(member, g)]
            group.extend(near)
            left = [g for g in left if g not in near]
        if len(group) >= ZONE_MIN:
            groups.append(group)
    return groups


def _strip(gauges: list[Gauge], today: int, lag: int) -> str:
    """One letter per day of the window, oldest first: the share of [gauges] with a value that day
    (f nearly all, p part, n none, w not expected yet)."""
    letters = []
    for day in range(today - WINDOW_DAYS, today):
        share = sum(1 for g in gauges if day in g.days) / len(gauges) if gauges else 0.0
        if share >= FULL_DAY_SHARE:
            letters.append("f")
        elif day > today - lag:
            letters.append("w")
        else:
            letters.append("p" if share > EMPTY_DAY_SHARE else "n")
    return "".join(letters)


def judge(source: Source, today: int, regions: dict[int, str], errors: list[str]) -> tuple[dict, list[dict], list[dict]]:
    """(summary, gauges, alerts) of one source. [regions]: canyon -> region, to name a zone."""
    states = {code: _state(g, today, source.lag) for code, g in source.gauges.items()}
    active = [g for code, g in source.gauges.items() if states[code] != "none"]
    fresh = [g for g in active if states[g.code] == "ok"]
    late = sorted((g for g in active if states[g.code] == "late"), key=lambda g: (g.last, g.code))
    total = len(source.gauges)
    zone_of: dict[str, str] = {}
    alerts: list[dict] = []

    def alert(level: str, kind: str, gauges: Iterable[Gauge], **more: Any) -> None:
        gauges = list(gauges)
        canyons = set().union(*(g.canyons for g in gauges)) if gauges else set()
        alerts.append({"source": source.id, "label": source.label, "kind": source.kind, "level": level, "type": kind,
                       "gauges": len(gauges), "canyons": len(canyons), **more})

    seen = [g.last for g in source.gauges.values() if g.last is not None]
    # The monthly gauges alone do not show that a source still publishes.
    if not seen and any(g.collecting for g in source.gauges.values()):
        # Not a failure: the first complete day of a feed that keeps 24 hours only is built tomorrow.
        level, state = "ok", "STARTING"
    elif not any(g.last >= today - source.lag for g in fresh):
        level, state = "bad", "DOWN" if seen else "NO_DATA"
        alert(level, state, source.gauges.values(), since=_iso(max(seen)) if seen else None, error=errors[0] if errors else None)
    else:
        zones = zones_of(late)
        for index, group in enumerate(zones):
            names = Counter(regions[c] for g in group for c in g.canyons if regions.get(c))
            name = names.most_common(1)[0][0] if names else group[0].name
            zone_of.update({g.code: name for g in group})
            relays = [g.relay for g in group if g.relay]
            alert("warn", "ZONE", group, zone=name, since=_iso(max(g.last for g in group)),
                  relayed=len(relays), relay=relays[0] if relays else None)
        isolated = [g for g in late if g.code not in zone_of]
        partial = len(fresh) < PARTIAL_BELOW * (len(fresh) + len(isolated))
        if partial:
            alert("warn", "PARTIAL", isolated, since=_iso(min(g.last for g in isolated)), error=errors[0] if errors else None)
        state = "PARTIAL" if partial else "ZONE" if zones else "ERRORS" if errors else "OK"
        level = "ok" if state == "OK" else "warn"
    strip_gauges = active or [g for g in source.gauges.values() if g.last is not None] or list(source.gauges.values())
    summary = {
        "id": source.id, "label": source.label, "kind": source.kind, "level": level, "state": state, "total": total,
        "fresh": len(fresh), "late": len(late), "none": total - len(active), "lag": source.lag,
        "strip": _strip(strip_gauges, today, source.lag), "errors": errors[:5],
    }
    order = {"late": 0, "none": 1, "ok": 2}
    gauges = [
        {"code": code, "name": g.name, "state": states[code], "last": None if g.last is None else _iso(g.last),
         "zone": zone_of.get(code), "canyons": len(g.canyons), "relay": g.relay,
         "days": "".join("1" if day in g.days else "0" for day in range(today - WINDOW_DAYS, today)),
         **({"hourly": True} if g.hourly else {})}
        for code, g in sorted(source.gauges.items(), key=lambda item: (order[states[item[0]]], zone_of.get(item[0]) or "~", -len(item[1].canyons), item[0]))
    ]
    return summary, gauges, alerts


def _iso(day: int) -> str:
    return day_of(day).isoformat()


# Errors of the run


def errors_of(report: dict[str, Any]) -> dict[str, list[str]]:
    """Source -> errors, for the sources the run [report] read (an empty list: read without error)."""
    found: dict[str, list[str]] = {}

    def take(source: str, part: Any) -> None:
        if isinstance(part, dict):
            errors = [str(e) for e in part.get("errors") or []]
            if part.get("error"):
                errors.insert(0, str(part["error"]))
            found[source] = errors

    for scope in (report, report.get("catchUp") or {}):
        rivers = scope.get("riverGauges")
        if isinstance(rivers, dict):
            if "gauges" in rivers:
                take("river:hubeau", rivers)
            # Hub'Eau's report is at the top level, the other networks' under their provider.
            for provider, part in rivers.items():
                take(f"river:{provider}", part)
        if "saihRain" in scope:
            take("rain:SAIH_", scope["saihRain"])
        for name, part in (scope.get("rainNetworks") or {}).items():
            take(f"rain:{name.upper()}_", part)
    gauges = report.get("gauges")
    if isinstance(gauges, dict):
        files = [str(e) for e in gauges.get("errors") or []]
        found["meteofrance"] = [e for e in files if e.startswith(("FR_", "FRH_"))]
        found["meteoswiss"] = [e for e in files if e.startswith(("CHS_", "CHP_"))]
        if report.get("gaugeError"):
            found["meteofrance"].insert(0, str(report["gaugeError"]))
    return found


# The weather and the site: one outcome per day, kept from the runs


def _outcome(history: dict[str, str], today: int, letter: str) -> tuple[dict[str, str], str]:
    """[history] (day -> f, p or n) with today's [letter], the worst of the day kept; and its strip."""
    rank = {"f": 0, "p": 1, "n": 2}
    key = _iso(today)
    kept = {d: v for d, v in history.items() if d > _iso(today - WINDOW_DAYS)}
    if rank[letter] >= rank.get(kept.get(key), 0):
        kept[key] = letter
    return kept, "".join(kept.get(_iso(day), "w") for day in range(today - WINDOW_DAYS + 1, today + 1))


def weather_summary(store: Any, report: dict[str, Any], daily_calls: float, today: date, now: float) -> tuple[dict, str]:
    """(summary without its strip, today's letter) of Open-Meteo, from the weather store."""
    cells = [cell for cell in store.cells() if store.archive_complete(cell, today)]
    fresh = sum(1 for cell in cells if (age := store.forecast_age(cell, now)) is not None and age < FORECAST_FRESH_H * 3600)
    weather = report.get("weather") or {}
    errors = [str(e) for e in weather.get("errors") or []]
    share = fresh / len(cells) if cells else 0.0
    level, state = ("bad", "DOWN") if share < 0.5 else ("warn", "PARTIAL") if share < 0.9 else ("warn", "ERRORS") if errors else ("ok", "OK")
    summary = {
        "id": OPEN_METEO, "label": "Open-Meteo", "kind": "weather", "level": level, "state": state, "total": len(cells), "fresh": fresh,
        "lag": 1, "errors": errors[:5], "calls": weather.get("callsToday"), "callsLimit": daily_calls,
    }
    return summary, {"OK": "f", "ERRORS": "f", "PARTIAL": "p", "DOWN": "n"}[state]


def site_summary(report: dict[str, Any]) -> tuple[dict, str]:
    """(summary without its strip, today's letter) of the reports of descente-canyon.com."""
    pages = report.get("debitPages") or {}
    errors = [str(report["gridError"])] if report.get("gridError") else []
    errors += [f"canyon {f.get('id')} : {f.get('error')}" for f in pages.get("failures") or []]
    down = bool(report.get("gridError")) or not report.get("gridCells")
    level, state = ("bad", "DOWN") if down else ("warn", "ERRORS") if errors else ("ok", "OK")
    summary = {
        "id": SITE, "label": "descente-canyon.com", "kind": "site", "level": level, "state": state, "lag": 1,
        "gridCells": report.get("gridCells"), "errors": errors[:5],
    }
    return summary, {"OK": "f", "ERRORS": "p", "DOWN": "n"}[state]


# The file


def load(directory: Path) -> dict[str, Any]:
    try:
        data = json.loads((directory / FILE).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}
    return data if isinstance(data, dict) and data.get("schema") == SCHEMA else {}


def write(directory: Path, now: float, sources: list[Source], regions: dict[int, str], report: dict[str, Any],
          weather: tuple[dict, str] | None = None, site: tuple[dict, str] | None = None) -> dict[str, Any]:
    """Judges [sources] and writes the file. [report]: the run's, for the errors; [weather] and
    [site]: only given by the full run, else those of the last file are kept."""
    today = epoch_day(datetime.fromtimestamp(now, timezone.utc).date())
    previous = load(directory)
    read_now = errors_of(report)
    errors = {**(previous.get("errors") or {}), **read_now}
    streaks: dict[str, dict[str, Any]] = {}
    summaries, alerts, gauges = [], [], {}

    def streak(source_id: str, errored: bool, touched: bool) -> dict[str, Any] | None:
        """Consecutive runs with errors: kept as is while the source was not read in this run."""
        old = (previous.get("streaks") or {}).get(source_id)
        if not touched:
            return old
        if not errored:
            return None
        return {"runs": int((old or {}).get("runs", 0)) + 1, "since": (old or {}).get("since") or _iso(today)}

    def repeated(summary: dict[str, Any], canyons: int, gauges_count: int) -> None:
        """Records the streak of [summary]'s source and raises the alert of errors that keep coming back."""
        found = streaks.get(summary["id"])
        if not found:
            return
        summary["errorRuns"], summary["errorSince"] = found["runs"], found["since"]
        if summary["state"] == "ERRORS" and found["runs"] >= ERROR_RUNS:
            alerts.append({"source": summary["id"], "label": summary["label"], "kind": summary["kind"], "level": "warn", "type": "ERRORS",
                           "gauges": gauges_count, "canyons": canyons, "since": found["since"], "runs": found["runs"],
                           "error": next(iter(summary["errors"]), None)})
    for source in sources:
        for old in (previous.get("gauges") or {}).get(source.id, []):
            gauge = source.gauges.get(old["code"])
            if gauge is not None and old.get("hourly"):
                gauge.hourly = True
            if gauge is not None and old.get("last"):
                last = epoch_day(date.fromisoformat(old["last"]))
                gauge.last = last if gauge.last is None else max(gauge.last, last)
        summary, gauges[source.id], found = judge(source, today, regions, errors.get(source.id, []))
        summaries.append(summary)
        alerts.extend(found)
        kept = streak(source.id, bool(errors.get(source.id)), source.id in read_now)
        if kept:
            streaks[source.id] = kept
        repeated(summary, len(set().union(*(g.canyons for g in source.gauges.values()))) if source.gauges else 0, len(source.gauges))

    history = dict(previous.get("history") or {})
    kept_summaries = {s["id"]: s for s in previous.get("sources") or []}
    for source_id, given in ((OPEN_METEO, weather), (SITE, site)):
        if given is not None:
            summary, letter = given
            history[source_id], summary["strip"] = _outcome(history.get(source_id) or {}, today, letter)
        elif source_id in kept_summaries:
            summary = kept_summaries[source_id]
        else:
            continue
        summaries.append(summary)
        kept = streak(source_id, bool(summary["errors"]), given is not None)
        if kept:
            streaks[source_id] = kept
        repeated(summary, 0, 0)
        if summary["level"] != "ok" and summary["state"] != "ERRORS":
            alerts.append({"source": source_id, "label": summary["label"], "kind": summary["kind"], "level": summary["level"],
                           "type": summary["state"], "gauges": 0, "canyons": 0, "error": next(iter(summary["errors"]), None)})

    rank = {"bad": 0, "warn": 1, "ok": 2}
    summaries.sort(key=lambda s: (rank[s["level"]], s["label"].casefold(), s["kind"]))
    alerts.sort(key=lambda a: (rank[a["level"]], -a["canyons"], a["label"].casefold()))
    payload = {
        "schema": SCHEMA,
        "computedAt": datetime.fromtimestamp(now, timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "today": _iso(today),
        "sources": summaries,
        "alerts": alerts,
        "gauges": gauges,
        "errors": errors,
        "streaks": streaks,
        "history": history,
    }
    directory.mkdir(parents=True, exist_ok=True)
    atomic_write_bytes(directory / FILE, json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8"))
    return {"alerts": len(alerts), "sources": len(summaries)}
