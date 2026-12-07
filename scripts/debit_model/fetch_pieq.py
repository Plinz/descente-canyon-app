"""River gauges of ARPA Piemonte (open data, no key; terms: arpa.piemonte.it/note-legali). Rain and
the same history are in ``fetch_arpa_piemonte.py``; this script adds the real-time feed.

* history, ``https://utility.arpa.piemonte.it/meteoidro/``: ``stazione_idrologica`` (positions,
  river, ``superficie_bacino`` when known) and ``dati_giornalieri_idro`` (daily mean ``portatamedia``,
  m³/s). Validated, published a year at a time (up to 2025-12-31 in December 2026);
* real time, ``https://utility.arpa.piemonte.it/api_realtime/``: ``data_pie`` holds the LAST 3 DAYS
  only (``date_from`` goes no further back), hourly, local time, and gives the water level, not the
  discharge. The discharge is read from the station's latest rating curve (``scale_deflusso``, one
  per year), linearly between its points, never beyond them; a day is kept with [MIN_HOURS] hourly
  values. Days between the end of the history and the first run of this script are published nowhere.

Outputs (``--output-dir``): ``sites.json`` (code, position, label, river, areaKm2; ``realtime`` =
station code of the feed) and ``series/<code>.json`` (same format as ``fetch_hubeau.py``: dates and
litres per second); codes are the point ids (``PIE-001032-901``). A run keeps the real-time days of
the earlier runs; the validated history wins over them. ``realtime-days.json`` lists those days.
Sites without an area get one from ``gauge_areas.py --fill``.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_pieq.py
    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/gauge_areas.py \\
        --sites build/debit-model/pieq/sites.json --work-dir build/debit-model/gauge-areas/piedmont \\
        --output build/debit-model/pieq/dem-areas.json --fill --series-dir build/debit-model/pieq/series
"""
from __future__ import annotations

import argparse
import json
import time
from collections import defaultdict
from datetime import date
from pathlib import Path

import numpy as np

from fetch_arpa_piemonte import REALTIME_API, all_rows, point_id
from http_json import get_json

MIN_HOURS = 18


def point_of(station: dict) -> str:
    return point_id(station["fk_id_punto_misura_idro"])


def rating_curves() -> dict[str, tuple[np.ndarray, np.ndarray, str]]:
    """Latest rating curve of each point: levels (m), discharges (m³/s), first day of validity."""
    curves: dict[str, dict[str, list]] = defaultdict(lambda: defaultdict(list))
    for row in all_rows("scale_deflusso", {}):
        if row.get("livello") is not None and row.get("portata") is not None:
            curves[point_id(row["fk_id_punto_misura_idro"])][row["data_inizio"]].append((row["livello"], row["portata"]))
    out = {}
    for point, periods in curves.items():
        start = max(periods)
        pairs = sorted(periods[start])
        out[point] = (np.array([p[0] for p in pairs]), np.array([p[1] for p in pairs]), start)
    return out


def realtime_levels(station_code: str) -> dict[str, list[float]]:
    levels: dict[str, list[float]] = defaultdict(list)
    page = 1
    while True:
        payload = get_json(f"{REALTIME_API}/data_pie", {"station_code": station_code, "page": page, "page_size": 1000}, timeout=180)
        for row in payload["data"] or []:
            if row.get("hydrometric_level") is not None:
                levels[row["date"][:10]].append(float(row["hydrometric_level"]))
        if page >= (payload["total_pages"] or 0):
            return levels
        page += 1


def realtime_days(station_code: str, curve: tuple[np.ndarray, np.ndarray, str]) -> dict[str, float]:
    """Daily mean discharge (m³/s) of the complete past days of the feed."""
    level, flow, _ = curve
    today = date.today().isoformat()
    out = {}
    for day, values in realtime_levels(station_code).items():
        inside = [v for v in values if level[0] <= v <= level[-1]]
        if day < today and len(inside) >= MIN_HOURS and len(inside) >= 0.9 * len(values):
            out[day] = float(np.mean(np.interp(inside, level, flow)))
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/pieq")
    parser.add_argument("--start", default="2000-01-01")
    parser.add_argument("--delay-s", type=float, default=0.5)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "history").mkdir(parents=True, exist_ok=True)
    (out / "series").mkdir(parents=True, exist_ok=True)

    # One record per period of a station: the latest one describes the point.
    records: dict[str, list[dict]] = defaultdict(list)
    for station in all_rows("stazione_idrologica", {}):
        records[point_of(station)].append(station)
    registry = {(a["codice_istat_comune"], int(a["progr_punto_com"])): a["station_code"]
                for a in get_json(f"{REALTIME_API}/pie_anag", timeout=180) if a.get("progr_punto_com") is not None}
    curves = rating_curves()
    print(f"{len(records)} hydrological points, {len(curves)} with a rating curve", flush=True)
    previous = out / "realtime-days.json"
    live: dict[str, dict[str, float]] = json.loads(previous.read_text()) if previous.exists() else {}

    sites = []
    for number, (code, periods) in enumerate(sorted(records.items()), start=1):
        periods.sort(key=lambda s: s.get("data_inizio") or "")
        station = periods[-1]
        if station.get("latitudine_n_wgs84_d") is None:
            continue
        history_file = out / "history" / f"{code}.json"
        if not history_file.exists():
            rows = all_rows("dati_giornalieri_idro", {"fk_id_punto_misura_idro": code, "data_min": args.start})
            history_file.write_text(json.dumps({r["data"]: r["portatamedia"] for r in rows if r.get("portatamedia") is not None}))
            time.sleep(args.delay_s)
        history = json.loads(history_file.read_text())
        if not history:
            continue
        istat, progr = code.split("-")[1:3]
        feed = registry.get((istat, int(progr)))
        active = station.get("data_fine") is None or station["data_fine"] >= max(history)
        if feed and code in curves and active:
            live.setdefault(code, {}).update(realtime_days(feed, curves[code]))
            time.sleep(args.delay_s)
        values = {**live.get(code, {}), **history}
        days = sorted(values)
        (out / "series" / f"{code}.json").write_text(
            json.dumps({"code_site": code, "dates": days, "q": [round(values[d] * 1000.0, 1) for d in days]}))
        # The API gives the area as text ("321.000").
        area = next((float(s["superficie_bacino"]) for s in reversed(periods) if s.get("superficie_bacino")), None)
        sites.append({"code": code, "latitude": station["latitudine_n_wgs84_d"], "longitude": station["longitudine_e_wgs84_d"],
                      "label": station["denominazione"], "river": station.get("corso_acqua"), "basin": station.get("bacino_idrografico"),
                      "areaKm2": area, "historyEnd": max(history), "realtime": feed if code in curves else None})
        if number % 20 == 0:
            print(f"[{number}/{len(records)}] points", flush=True)
    previous.write_text(json.dumps(live))
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} river gauges with a discharge series, {sum(1 for s in sites if s['areaKm2'])} with an area, "
          f"{sum(1 for d in live.values() if d)} with real-time days", flush=True)


if __name__ == "__main__":
    main()
