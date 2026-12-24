"""The feature path of the published estimates, run by the server for every canyon and day.

``compute_features`` gives the features of one canyon and target day; ``compute_batch`` those of
many at once, with the same values: nearly all the time goes to the water balance of the 400 days
before each target, simulated for all of them together. ``export_app_assets.py`` writes the golden
vectors that check it.
"""
from __future__ import annotations

import math
from dataclasses import dataclass
from datetime import date, timedelta
from typing import Any

import numpy as np

import features as F
import hydro
import meteofrance as M
import neighbors as N
import river_gauges as RG

BAND_KEYS = [f"hydroBand{i}ElevationM" for i in range(1, 6)]


def aggregate_from_lookup(values: dict[str, float], prefix: str) -> F.MonthlyAggregate:
    return F.MonthlyAggregate.from_lookup({k[len(prefix) + 1:]: v for k, v in values.items() if k.startswith(prefix + ".")})


def with_grid_cells(history: list[tuple[int, int]], recent_cells: list[tuple[int, int, int]], canyon_id: int) -> list[tuple[int, int]]:
    """The canyon's reports completed by its own cells of the site's day grid on the days the list
    has no report (the list saved by the app can be older than the grid)."""
    reported = {d for d, _ in history}
    added: dict[int, int] = {}
    for cell_canyon, cell_day, cell_rank in recent_cells:
        if cell_canyon == canyon_id and cell_day not in reported:
            added[cell_day] = min(cell_rank, added.get(cell_day, cell_rank))
    return list(history) + sorted(added.items())


def report_lag(horizon: int) -> int:
    """How many days before the morning of J the reports stop, ``horizon`` days ahead: those of today
    are read as they are posted, so an estimate for tomorrow already knows them. What is measured
    (gauges) stops at yesterday: ``horizon`` days."""
    return max(horizon - 1, 0)


@dataclass
class Row:
    """A canyon and target day before its water balance: the window (not filled) and its parameters."""

    precipitation: np.ndarray  # (WINDOW_DAYS,)
    temperature: np.ndarray
    latitude: float
    reference_elevation: float
    static: dict[str, float]
    past: list[tuple[int, int]]  # the canyon's reports the estimate knows
    history: list[tuple[int, int]]
    inputs: dict[str, Any]  # the arguments of compute_features


def compute_features(target: date, *args, **kwargs) -> dict[str, float | None] | None:
    """The features of one canyon and day (arguments of ``prepare``), None without enough weather."""
    return compute_batch([prepare(target, *args, **kwargs)])[0]


def compute_batch(rows: list[Row | None]) -> list[dict[str, float | None] | None]:
    """The features of every row of ``prepare`` (None for a None, and without enough weather)."""
    out: list[dict[str, float | None] | None] = [None] * len(rows)
    kept = [index for index, row in enumerate(rows) if row is not None]
    if not kept:
        return out
    precipitation = np.stack([rows[index].precipitation for index in kept])
    p, t, valid = hydro.fill_window(precipitation, np.stack([rows[index].temperature for index in kept]))
    usable = (valid >= hydro.MIN_VALID_DAYS) & ~np.isnan(precipitation[:, -1])
    if not usable.any():
        return out
    p, t, kept = p[usable], t[usable], [index for index, ok in zip(kept, usable) if ok]
    found = [rows[index] for index in kept]
    days = [F.to_epoch_day(row.inputs["target"]) for row in found]
    hydro_values = F.hydro_features(
        p, t, np.array(days),
        np.array([row.latitude for row in found]),
        np.array([row.reference_elevation for row in found]),
        np.array([[row.static[key] for key in BAND_KEYS] for row in found]),
        np.array([row.static["hydroSoilCapacityMm"] for row in found]),
        np.array([float(day - max(d for d, _ in row.past)) if row.past else math.nan for day, row in zip(days, found)]),
        np.array([[row.static.get(f"hydroLog{n}Mean", math.nan) for n in F.RESERVOIR_NAMES] for row in found]),
        np.array([[row.static.get(f"hydroLog{n}Std", math.nan) for n in F.RESERVOIR_NAMES] for row in found]),
    )
    for position, index in enumerate(kept):
        numbers = {name: float(array[position]) for name, array in hydro_values.items()}
        out[index] = _finish(rows[index], {name: None if math.isnan(number) else number for name, number in numbers.items()})
    return out


def prepare(
    target: date,
    weather: dict[date, tuple[float | None, float | None]],
    grid_latitude: float | None,
    grid_longitude: float | None,
    grid_elevation: float | None,
    static_values: dict[str, float],
    canyon: dict,
    history: list[tuple[int, int]],
    lookup_values: dict[str, float],
    canyon_id: int = 0,
    neighbor_list: list[tuple[int, float]] | None = None,
    recent_cells: list[tuple[int, int, int]] | None = None,
    cell_aggregates: dict[int, tuple[list[float], list[float]]] | None = None,
    rain_stations: list[tuple[str, float]] | None = None,
    rain_values: dict[str, dict[int, float]] | None = None,
    horizon: int = 0,
    automatic_rain: dict[str, float] | None = None,
    river_gauge: tuple[dict, RG.Station, dict[int, float]] | None = None,
) -> Row | None:
    """The window and the parameters of one canyon and day (None without a place). ``history`` and
    ``recent_cells``: the reports up to today; ``rain_values``, ``automatic_rain`` and the flows of
    ``river_gauge``: what is measured up to yesterday."""
    static = {k: v for k, v in static_values.items() if v is not None}
    for key, canyon_key in (("altitudeDepartM", "altitudeDepart"), ("deniveleM", "denivele"), ("longueurM", "longueur"), ("cascadeMaxM", "cascadeMax")):
        if key not in static and canyon.get(canyon_key) is not None:
            static[key] = float(canyon[canyon_key])
    if grid_latitude is not None:
        static["weatherLatitude"] = grid_latitude
    if grid_longitude is not None:
        static["weatherLongitude"] = grid_longitude
    if grid_elevation is not None:
        static["weatherElevationM"] = grid_elevation
    if any(static.get(key) is None for key in BAND_KEYS):
        base = static.get("altitudeDepartM", static.get("weatherElevationM", 1000.0))
        for key, offset in zip(BAND_KEYS, hydro.FALLBACK_BAND_OFFSETS_M):
            static[key] = round(base + offset, 1)
    static.setdefault("hydroSoilCapacityMm", hydro.DEFAULT_SOIL_CAPACITY_MM)

    window = hydro.WINDOW_DAYS
    first = target - timedelta(days=window - 1)
    precipitation = np.full(window, np.nan)
    temperature = np.full(window, np.nan)
    for index in range(window):
        p, t = weather.get(first + timedelta(days=index), (None, None))
        if p is not None:
            precipitation[index] = p
        if t is not None:
            temperature[index] = t
    latitude = grid_latitude if grid_latitude is not None else static.get("weatherLatitude")
    reference = grid_elevation if grid_elevation is not None else static.get("weatherElevationM", static.get("altitudeDepartM"))
    if latitude is None or reference is None:
        return None

    target_day = F.to_epoch_day(target)
    history = with_grid_cells(history, recent_cells or [], canyon_id)
    # The canyon's reports known when the estimate is made (ages counted from J).
    past = [(d, r) for d, r in history if d < target_day - report_lag(horizon)]
    return Row(precipitation, temperature, latitude, reference, static, past, history, {
        "target": target, "canyon_id": canyon_id, "lookup_values": lookup_values, "neighbor_list": neighbor_list,
        "recent_cells": recent_cells, "cell_aggregates": cell_aggregates, "rain_stations": rain_stations,
        "rain_values": rain_values, "horizon": horizon, "automatic_rain": automatic_rain, "river_gauge": river_gauge,
    })


def _finish(row: Row, hydro_values: dict[str, float | None]) -> dict[str, float | None]:
    """Every feature of [row], its weather and water balance given."""
    inputs = row.inputs
    target, horizon, canyon_id, lookup_values = inputs["target"], inputs["horizon"], inputs["canyon_id"], inputs["lookup_values"]
    rain_stations, recent_cells = inputs["rain_stations"], inputs["recent_cells"]
    target_day = F.to_epoch_day(target)
    priors = F.area_priors(
        target.month,
        aggregate_from_lookup(lookup_values, "s"),
        aggregate_from_lookup(lookup_values, "r"),
        aggregate_from_lookup(lookup_values, "g"),
    )
    values: dict[str, float | None] = {}
    values.update(F.time_features(target))
    values.update(row.static)
    values.update(hydro_values)
    values.update(F.history_features(row.past, target_day, target.month, priors))
    cells: dict[int, list[tuple[int, int]]] = {}
    for cell_canyon, cell_day, cell_rank in recent_cells or []:
        cells.setdefault(cell_canyon, []).append((cell_day, cell_rank))
    for entries in cells.values():
        entries.sort()
    values.update(N.features_for(
        canyon_id, target_day, {canyon_id: inputs["neighbor_list"] or []}, cells,
        N.FrozenSeasonalMeans(inputs["cell_aggregates"] or {}), lag_days=report_lag(horizon),
    ))
    series = {}
    for code, by_day in (inputs["rain_values"] or {}).items():
        if by_day:
            start = min(by_day)
            array = np.full(max(by_day) - start + 1, np.nan)
            for d, rr in by_day.items():
                array[d - start] = rr
            series[code] = (start, array)
    stations = [(code, km) for code, km in (rain_stations or []) if code in series]
    # Daily gauge file known up to today - 2, i.e. features as of J - horizon - 1.
    values.update(M.features_for(canyon_id, target_day - horizon - 1, series, {canyon_id: stations}))
    # Yesterday's rain (today - 1 = J - horizon - 1) at the automatic gauges.
    values.update(M.auto_features_from_values(rain_stations or [], inputs["automatic_rain"] or {}))
    values["infoLagDays"] = float(horizon)
    # Gauge on the canyon's stream: (link of river_gauges.json, station, log daily flow by epoch day).
    link, station, flows = inputs["river_gauge"] if inputs["river_gauge"] is not None else (None, None, {})
    gauge_link = None if link is None else {"areaC": link["areaKm2"], "areaG": link["gaugeAreaKm2"], "kind": link["kind"]}
    for name, value in RG.features_for(gauge_link, station, lambda day: flows.get(day, math.nan), target_day, horizon, row.history).items():
        values[name] = None if math.isnan(value) else value
    return values
