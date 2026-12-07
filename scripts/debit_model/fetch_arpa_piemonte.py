"""Rain gauges and river gauges of ARPA Piemonte (open data, no key; terms: arpa.piemonte.it/note-legali).

Historic API (``https://utility.arpa.piemonte.it/meteoidro/``, Django REST, paginated):

* ``stazione_meteorologica``: positions; ``dati_giornalieri_meteo?fk_id_punto_misura_meteo=PIE-<istat>-<progr>``:
  daily rain ``ptot`` (mm), up to two days ago;
* ``stazione_idrologica`` (positions, ``superficie_bacino`` when known), ``dati_giornalieri_idro``:
  daily mean discharge ``portatamedia`` (m³/s).

The real-time API (``/api_realtime/data_pie``: hourly values of the last 3 days, ``pie_anag``: its
registry) names the same point by ``codice_istat_comune`` + ``progr_punto_com``. Only the rain gauges of that
registry are kept (229 of 287 in December 2026): the server reads them there.

Outputs (``--output-dir``), the formats of ``fetch_saih.py``: ``rain_sites.json`` + ``rain/<code>.json``
(dates, mm) and ``sites.json`` + ``series/<code>.json`` (dates, litres per second); codes are the
point ids (``PIE-001003-900``). Resumable.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_arpa_piemonte.py
"""
from __future__ import annotations

import argparse
import json
import time
import urllib.parse
from pathlib import Path

from http_json import get_json

API = "https://utility.arpa.piemonte.it/meteoidro"
REALTIME_API = "https://utility.arpa.piemonte.it/api_realtime"
PAGE_SIZE = 5000


def all_rows(path: str, params: dict) -> list[dict]:
    url = f"{API}/{path}/?{urllib.parse.urlencode({**params, 'page_size': PAGE_SIZE})}"
    rows = []
    while url:
        payload = get_json(url)
        rows += payload["results"]
        url = payload.get("next")
    return rows


def point_id(url: str) -> str:
    return url.rstrip("/").rsplit("/", 1)[-1]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/arpap")
    parser.add_argument("--start", default="2005-01-01")
    parser.add_argument("--active-since", default="2026-06-01")
    parser.add_argument("--delay-s", type=float, default=0.5)
    parser.add_argument("--no-flow", action="store_true")
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)
    (out / "series").mkdir(parents=True, exist_ok=True)

    # Rain gauges: points with a rain sensor and data up to the last months.
    stations = all_rows("stazione_meteorologica", {})
    points = {p["url"]: p for p in all_rows("punti_misura_meteo", {})}
    rain_sites = {}
    for s in stations:
        if not any(x["id_parametro"] == "PLUV" and (x["data_fine"] is None or x["data_fine"] >= args.active_since) for x in s["sensori_meteo"]):
            continue
        point = points.get(s["fk_id_punto_misura_meteo"])
        if point is None or (point.get("data_fine_dati") or "") < args.active_since or s.get("latitudine_n_wgs84_d") is None:
            continue
        code = point_id(point["url"])
        if s.get("data_fine") is None or code not in rain_sites:
            rain_sites[code] = {"code": code, "latitude": s["latitudine_n_wgs84_d"], "longitude": s["longitudine_e_wgs84_d"],
                                "altitude": s.get("quota_stazione"), "label": point["denominazione"],
                                "istat": s["codice_istat_comune"], "progr": point.get("progr_punto_com")}
    # Only the gauges of the real-time feed: the server reads yesterday's rain there (the daily
    # history ends 4 days ago), and the model must not learn from gauges it will never have.
    registry = {(a["codice_istat_comune"], int(a["progr_punto_com"])): a["station_code"]
                for a in get_json(f"{REALTIME_API}/pie_anag", timeout=180) if a.get("progr_punto_com") is not None}
    for code, site in list(rain_sites.items()):
        station = registry.get((site["istat"], int(site["progr"])))
        if station is None:
            del rain_sites[code]
        else:
            site["stationCode"] = station
    print(f"{len(rain_sites)} rain gauges in service with a real-time feed", flush=True)
    for number, (code, site) in enumerate(sorted(rain_sites.items()), start=1):
        target = out / "rain" / f"{code}.json"
        if not target.exists():
            rows = all_rows("dati_giornalieri_meteo", {"fk_id_punto_misura_meteo": code, "data_min": args.start})
            series = sorted((r["data"], r["ptot"]) for r in rows if r.get("ptot") is not None)
            target.write_text(json.dumps({"code": code, "dates": [d for d, _ in series], "mm": [v for _, v in series]}))
            time.sleep(args.delay_s)
        if number % 25 == 0:
            print(f"[{number}/{len(rain_sites)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(list(rain_sites.values()), ensure_ascii=False, indent=0))

    if args.no_flow:
        return
    sites = []
    for s in all_rows("stazione_idrologica", {}):
        if s.get("data_fine") is not None and s["data_fine"] < args.active_since or s.get("latitudine_n_wgs84_d") is None:
            continue
        code = f"PIE-{s['codice_istat_comune']}-" + str(s["url"].rstrip("/").rsplit("/", 1)[-1].split("-")[2])
        target = out / "series" / f"{code}.json"
        if not target.exists():
            rows = all_rows("dati_giornalieri_idro", {"fk_id_punto_misura_idro": code, "data_min": args.start})
            series = sorted((r["data"], r["portatamedia"]) for r in rows if r.get("portatamedia") is not None)
            target.write_text(json.dumps({"code_site": code, "dates": [d for d, _ in series], "q": [round(q * 1000.0, 1) for _, q in series]}))
            time.sleep(args.delay_s)
        if json.loads(target.read_text())["dates"]:
            sites.append({"code": code, "latitude": s["latitudine_n_wgs84_d"], "longitude": s["longitudine_e_wgs84_d"],
                          "label": s["denominazione"], "river": s.get("corso_acqua"), "basin": s.get("bacino_idrografico"),
                          "areaKm2": s.get("superficie_bacino")})
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} river gauges with a discharge series, {sum(1 for s in sites if s['areaKm2'])} with an area", flush=True)


if __name__ == "__main__":
    main()
