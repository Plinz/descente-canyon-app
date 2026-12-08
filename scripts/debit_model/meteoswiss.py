"""MeteoSwiss daily precipitation (``rre150d0``, 06-06 UTC like Météo-France RR) and SAIH Ebro rain
gauges (``PACUM``, rain of the local day in Madrid time, ``fetch_saih.py --rain``) as rain gauges.

Swiss and Spanish stations join the Météo-France gauges in a single network: the rain gauge features
(``meteofrance.features_for``) use the closest gauges whatever their country. SAIH codes are
``SAIH_<station>``. Other networks in the same files as SAIH Ebro (``rain_sites.json`` +
``rain/<code>.json``: dates, mm of the local day) join with their own prefix (``EXTRA_RAIN``:
ARPA Piemonte ``ARPAP_<point>``, ``fetch_arpa_piemonte.py``; ARPA Lombardia ``ARPALOM_<sensor>``,
``fetch_arpa_lombardia.py``; ARPA Liguria ``ARPAL_<code>``, ``fetch_arpal_liguria.py``, UTC day), with
the same quality filter.
"""
from __future__ import annotations

import csv
import io
import json
import math
from datetime import datetime
from pathlib import Path

import numpy as np
import pandas as pd

import features as F
import meteofrance as M

START_DAY = F.to_epoch_day(datetime(2004, 1, 1).date())
SAIH_PREFIX = "SAIH_"
# A day above this is a sensor fault (the wettest days of the Ebro basin stay well below).
# A day above SUSPECT_DAY_MM is mostly a sensor fault, but Mediterranean and Alpine storms do reach it:
# kept when one of the CONFIRM_NEIGHBORS closest gauges of the network measured CONFIRM_MM that day, the
# day before or after (checked 2026-12-07: the faults had 89 mm at most around them, the real days 139 mm
# or more, the lowest at Grazalema, a wet spot of its own, on 2026-02-04). The server applies the same rule (``predictions/rain_limits.py``).
SUSPECT_DAY_MM = 400.0
CONFIRM_MM = 120.0
CONFIRM_NEIGHBORS = 5
MAX_DAY_MM = 1000.0
SAIH_MIN_YEAR_RATIO = 0.35
SAIH_MAX_YEAR_RATIO = 3.5
SAIH_SPIKE_MM = 80.0
SAIH_SPIKE_NEIGHBOR_MM = 10.0
ARPAP_PREFIX = "ARPAP_"
# The other rain networks: prefix of their gauges -> (directory under build/debit-model, ``pays`` of the
# catalog they serve). An extra network serves only the canyons of its country: the ARPA Piemonte gauges
# helped the Italian canyons (-3.3 % RPS) but not the French and Swiss ones nearby, which already had
# their own gauges (+0.5 %, v13d against v13d0, 2026-12-07).
_NETWORKS = {
    ARPAP_PREFIX: ("arpap", "Italie"), "ARPALOM_": ("arpalom", "Italie"), "ARPAL_": ("arpal", "Italie"),
    "FVG_": ("fvg", "Italie"), "ARPAV_": ("arpav", "Italie"), "TN_": ("tn", "Italie"), "BZ_": ("bz", "Italie"),
    "VDA_": ("vda", "Italie"),
    # Sardinia's history stops at the end of 2023 until ARPAS sends the later years.
    "SAR_": ("sar", "Italie"),
    "XEMA_": ("xema", "Espagne"), "AEMET_": ("aemet-es", "Espagne"), "RIA_": ("ria", "Espagne"),
    "SAIHG_": ("saih-guadalquivir", "Espagne"), "HSUR_": ("hidrosur", "Espagne"), "TFE_": ("tenerife", "Espagne"),
    "GSA_": ("gsa", "Autriche"), "ARSO_": ("arso", "Slovénie"), "APDK_": ("apdkritis", "Grèce"),
    "LREC_": ("lrec", "Portugal"),
}
EXTRA_RAIN = {prefix: f"build/debit-model/{folder}" for prefix, (folder, _) in _NETWORKS.items()}
EXTRA_RAIN_COUNTRY = {prefix: country for prefix, (_, country) in _NETWORKS.items()}


def parse_daily(raw: bytes) -> dict[int, float]:
    values: dict[int, float] = {}
    if not raw:
        return values
    for row in csv.DictReader(io.StringIO(raw.decode("latin-1")), delimiter=";"):
        text = (row.get("rre150d0") or "").strip()
        if not text:
            continue
        try:
            day = F.to_epoch_day(datetime.strptime(row["reference_timestamp"][:10], "%d.%m.%Y").date())
            values[day] = float(text)
        except (KeyError, ValueError):
            continue
    return values


def load_series(directory: Path) -> tuple[dict, dict]:
    stations = json.loads((directory / "stations.json").read_text())
    series, meta = {}, {}
    for station in stations:
        values: dict[int, float] = {}
        for period in ("historical", "recent"):
            path = directory / f"{station['code']}_{period}.csv"
            if path.exists():
                values.update(parse_daily(path.read_bytes()))
        values = {d: v for d, v in values.items() if d >= START_DAY}
        if len(values) < 365:
            continue
        start = min(values)
        array = np.full(max(values) - start + 1, np.nan)
        for d, v in values.items():
            array[d - start] = v
        series[station["code"]] = (start, array)
        meta[station["code"]] = (station["lat"], station["lon"], station["alt"])
    return series, meta


def load_saih_series(directory: Path | None, prefix: str = SAIH_PREFIX) -> tuple[dict, dict]:
    """SAIH Ebro rain gauges (``rain_sites.json`` and ``rain/<code>.json`` of ``fetch_saih.py --rain``),
    or those of another network in the same files under [prefix]."""
    series, meta = {}, {}
    if directory is None or not (directory / "rain_sites.json").exists():
        return series, meta
    for site in json.loads((directory / "rain_sites.json").read_text()):
        path = directory / "rain" / f"{site['code']}.json"
        if not path.exists():
            continue
        payload = json.loads(path.read_text())
        values = {}
        for day_text, mm in zip(payload["dates"], payload["mm"]):
            day = F.to_epoch_day(datetime.strptime(day_text, "%Y-%m-%d").date())
            if day >= START_DAY and mm is not None and 0.0 <= mm <= MAX_DAY_MM:
                values[day] = float(mm)
        if len(values) < 365:
            continue
        start = min(values)
        array = np.full(max(values) - start + 1, np.nan)
        for d, v in values.items():
            array[d - start] = v
        code = prefix + site["code"]
        series[code] = (start, array)
        meta[code] = (site["latitude"], site["longitude"], None)
    _saih_quality(series, meta)
    return series, meta


def _saih_quality(series: dict, meta: dict) -> None:
    """Leaves out (NaN) what the 5 closest SAIH gauges contradict: a day above ``SUSPECT_DAY_MM`` that
    none of them confirms (see above), a year with less than
    ``SAIH_MIN_YEAR_RATIO`` or more than ``SAIH_MAX_YEAR_RATIO`` times their median total (a blocked
    or faulty gauge; a mountain gauge gets up to twice or three times the valley ones), and a day
    above ``SAIH_SPIKE_MM`` while none of them got ``SAIH_SPIKE_NEIGHBOR_MM`` the day before, that
    day or the day after."""
    codes = list(series)
    if not codes:
        return
    first = min(start for start, _ in series.values())
    last = max(start + len(values) for start, values in series.values())
    matrix = np.full((len(codes), last - first), np.nan)
    for i, code in enumerate(codes):
        start, values = series[code]
        matrix[i, start - first:start - first + len(values)] = values
    years = np.array([F.from_epoch_day(first + t).year for t in range(last - first)])
    lat = np.radians([meta[c][0] for c in codes])
    lon = np.radians([meta[c][1] for c in codes])
    closest = [np.argsort(np.hypot(lat - lat[i], (lon - lon[i]) * math.cos(lat[i])))[1:1 + CONFIRM_NEIGHBORS]
               for i in range(len(codes))]
    # Unconfirmed extreme days go first, so that a fault does not weigh on the yearly totals below.
    confirmed = matrix.copy()
    for i, t in zip(*np.where(matrix > SUSPECT_DAY_MM)):
        if not np.any(matrix[closest[i], max(t - 1, 0):t + 2] >= CONFIRM_MM):
            confirmed[i, t] = np.nan
    matrix = confirmed
    # The confirmed ones stay out of the yearly totals: a single storm must not make a whole year of a
    # wet gauge look faulty.
    usual = np.where(matrix > SUSPECT_DAY_MM, 0.0, matrix)
    clean = matrix.copy()
    for i, code in enumerate(codes):
        near = closest[i]
        for year in np.unique(years):
            days = (years == year) & ~np.isnan(matrix[i])
            if days.sum() < 200:
                continue
            others = [np.nansum(usual[j, days]) for j in near if np.mean(~np.isnan(matrix[j, days])) > 0.9]
            if len(others) >= 3:
                ratio = np.nansum(usual[i, days]) / max(float(np.median(others)), 1.0)
                if ratio < SAIH_MIN_YEAR_RATIO or ratio > SAIH_MAX_YEAR_RATIO:
                    clean[i, years == year] = np.nan
        for t in np.where(matrix[i] > SAIH_SPIKE_MM)[0]:
            around = matrix[near][:, max(t - 1, 0):t + 2]
            if np.sum(~np.isnan(around[:, min(t, 1)])) >= 3 and np.nanmax(around) < SAIH_SPIKE_NEIGHBOR_MM:
                clean[i, t] = np.nan
    for i, code in enumerate(codes):
        start, values = series[code]
        series[code] = (start, clean[i, start - first:start - first + len(values)])


def combined_network(france_cache: Path, swiss_dir: Path, points: dict[int, tuple[float, float]], output_cache: Path,
                     saih_dir: Path | None = None, extra_dirs: dict[str, Path] | None = None,
                     countries: dict[int, str] | None = None):
    """Merge Météo-France, MeteoSwiss, SAIH Ebro and the [extra_dirs] gauges (prefix -> directory) and
    recompute the nearby lists of every canyon; with [countries] (canyon -> catalog ``pays``), an
    extra network's gauges are listed only for the canyons of its [EXTRA_RAIN_COUNTRY]."""
    if output_cache.exists():
        payload = pd.read_pickle(output_cache)
        return payload["series"], payload["nearby"]
    france = pd.read_pickle(france_cache)
    series = dict(france["series"])
    meta = dict(france["meta"])
    swiss_series, swiss_meta = load_series(swiss_dir)
    series.update(swiss_series)
    meta.update(swiss_meta)
    saih_series, saih_meta = load_saih_series(saih_dir)
    series.update(saih_series)
    meta.update(saih_meta)
    extra_counts = {}
    for prefix, directory in (extra_dirs or {}).items():
        extra_series, extra_meta = load_saih_series(directory, prefix)
        series.update(extra_series)
        meta.update(extra_meta)
        extra_counts[prefix] = len(extra_series)
    codes = list(meta)
    lat_s = np.radians(np.array([meta[c][0] for c in codes]))
    lon_s = np.radians(np.array([meta[c][1] for c in codes]))
    restricted = {prefix: np.array([c.startswith(prefix) for c in codes]) for prefix in (extra_dirs or {})
                  if countries is not None and prefix in EXTRA_RAIN_COUNTRY}
    nearby = {}
    for canyon_id, (lat, lon) in points.items():
        la, lo = math.radians(lat), math.radians(lon)
        a = np.sin((lat_s - la) / 2) ** 2 + math.cos(la) * np.cos(lat_s) * np.sin((lon_s - lo) / 2) ** 2
        distance = 6371.0 * 2 * np.arcsin(np.sqrt(np.clip(a, 0, 1)))
        for prefix, mask in restricted.items():
            if EXTRA_RAIN_COUNTRY[prefix] not in (countries.get(canyon_id) or ""):
                distance = np.where(mask, np.inf, distance)
        order = np.argsort(distance)
        nearby[canyon_id] = [(codes[i], round(float(distance[i]), 3)) for i in order[: M.MAX_CANDIDATES] if distance[i] <= M.RADIUS_KM]
    output_cache.parent.mkdir(parents=True, exist_ok=True)
    pd.to_pickle({"series": series, "nearby": nearby, "meta": meta}, output_cache)
    print(f"combined gauges: {len(series)} ({len(swiss_series)} Swiss, {len(saih_series)} SAIH Ebro, others {extra_counts})", flush=True)
    return series, nearby


def build_frame(base: pd.DataFrame, france_cache: Path, swiss_dir: Path, points, output_cache: Path,
                saih_dir: Path | None = None, extra_dirs: dict[str, Path] | None = None,
                countries: dict[int, str] | None = None) -> pd.DataFrame:
    series, nearby = combined_network(france_cache, swiss_dir, points, output_cache, saih_dir, extra_dirs, countries)
    rows = [M.features_for(int(c), int(d), series, nearby) for c, d in zip(base["canyonId"], base["day"])]
    return pd.DataFrame(rows, index=base.index).astype(float)
