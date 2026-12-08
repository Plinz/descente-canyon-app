"""Download French hydrometric data (Hub'Eau, free, no key) around the canyons.

1. referential of hydrometric sites (coordinates, upstream basin area, influence);
2. for every canyon, the gauged sites within ``--radius-km``;
3. validated daily mean discharge (QmnJ) of those sites since ``--start``.

``--realtime`` only writes ``realtime.json``: the sites that published a discharge over the last
24 hours (``export_river_gauges.py`` shows no silent gauge).

Outputs (``--output-dir``): ``sites.json``, ``canyon_sites.json``, ``series/<code_site>.json``.
Resumable: series already downloaded are skipped.
"""
from __future__ import annotations

import argparse
import json
import math
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

from http_json import get_json

API = "https://hubeau.eaufrance.fr/api/v2/hydrometrie"
POINT_PREFERENCE = ["ENTREE", "PARKING_AMONT", "SORTIE", "PARKING_AVAL", "POINT_REMARQUABLE"]


def get(url: str, params: dict | None = None) -> dict:
    return get_json(url, params, timeout=120, pause_s=5.0)


def paginate(url: str, params: dict) -> list[dict]:
    rows: list[dict] = []
    payload = get(url, params)
    rows.extend(payload.get("data") or [])
    while payload.get("next") and payload.get("data"):
        payload = get(payload["next"])
        rows.extend(payload.get("data") or [])
    return rows


def haversine_km(lat1, lon1, lat2, lon2) -> float:
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = p2 - p1, math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 6371.0 * 2 * math.asin(math.sqrt(a))


def canyon_points(geo_points_path: Path) -> dict[int, tuple[float, float]]:
    by_canyon: dict[int, dict[str, tuple[float, float]]] = {}
    for point in json.loads(geo_points_path.read_text()):
        if point.get("latitude") is None or point.get("longitude") is None:
            continue
        by_canyon.setdefault(int(point["canyonId"]), {}).setdefault(point.get("type") or "", (point["latitude"], point["longitude"]))
    output = {}
    for canyon_id, points in by_canyon.items():
        for kind in POINT_PREFERENCE:
            if kind in points:
                output[canyon_id] = points[kind]
                break
        else:
            output[canyon_id] = next(iter(points.values()))
    return output


def realtime_sites() -> list[str]:
    """Site codes with a real-time discharge over the last 24 hours, read half an hour every two
    hours (the API refuses to page beyond a depth of rows)."""
    first = datetime.now(timezone.utc) - timedelta(hours=24)
    found: set[str] = set()
    for hour in range(0, 24, 2):
        start = first + timedelta(hours=hour)
        rows = paginate(f"{API}/observations_tr", {
            "grandeur_hydro": "Q", "date_debut_obs": start.strftime("%Y-%m-%dT%H:%M:%SZ"),
            "date_fin_obs": (start + timedelta(minutes=30)).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "fields": "code_station,code_site", "size": 20000})
        found.update(row.get("code_site") or row["code_station"][:8] for row in rows)
    return sorted(found)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--geo-points", default="offline-data/full/room-import/geo_points.json")
    parser.add_argument("--output-dir", default="build/debit-model/hubeau")
    parser.add_argument("--radius-km", type=float, default=30.0)
    parser.add_argument("--max-sites-per-canyon", type=int, default=6)
    parser.add_argument("--start", default="2000-01-01")
    parser.add_argument("--delay-s", type=float, default=0.3)
    parser.add_argument("--workers", type=int, default=4)
    parser.add_argument("--codes", help="JSON list of site codes to download as well (river gauge links)")
    parser.add_argument("--realtime", action="store_true", help="only write realtime.json")
    args = parser.parse_args()

    output_dir = Path(args.output_dir)
    (output_dir / "series").mkdir(parents=True, exist_ok=True)
    if args.realtime:
        found = realtime_sites()
        (output_dir / "realtime.json").write_text(json.dumps(found))
        print(f"sites with a real-time discharge: {len(found)}")
        return
    sites_path = output_dir / "sites.json"
    if sites_path.exists():
        sites = json.loads(sites_path.read_text())
    else:
        sites = paginate(f"{API}/referentiel/sites", {"format": "json", "size": 5000})
        sites_path.write_text(json.dumps(sites))
    sites = [s for s in sites if s.get("latitude_site") is not None and s.get("grandeur_hydro") in (None, "Q", "QH")]
    print(f"sites with coordinates: {len(sites)}", flush=True)

    points = canyon_points(Path(args.geo_points))
    canyon_sites: dict[str, list[dict]] = {}
    for canyon_id, (lat, lon) in points.items():
        candidates = []
        for site in sites:
            if abs(site["latitude_site"] - lat) > 0.4 or abs(site["longitude_site"] - lon) > 0.6:
                continue
            distance = haversine_km(lat, lon, site["latitude_site"], site["longitude_site"])
            if distance <= args.radius_km:
                candidates.append({
                    "code_site": site["code_site"],
                    "distanceKm": round(distance, 3),
                    "surfaceBvKm2": site.get("surface_bv"),
                    "influence": site.get("influence_generale_site"),
                    "altitude": site.get("altitude_site"),
                })
        candidates.sort(key=lambda c: c["distanceKm"])
        if candidates:
            canyon_sites[str(canyon_id)] = candidates[: args.max_sites_per_canyon]
    (output_dir / "canyon_sites.json").write_text(json.dumps(canyon_sites))
    wanted = sorted({c["code_site"] for values in canyon_sites.values() for c in values}
                    | set(json.loads(Path(args.codes).read_text()) if args.codes else []))
    print(f"canyons with a site within {args.radius_km} km: {len(canyon_sites)}; sites to download: {len(wanted)}", flush=True)

    fields = "code_site,code_station,date_obs_elab,resultat_obs_elab"
    pending = [code for code in wanted if not (output_dir / "series" / f"{code}.json").exists()]

    def download(code: str) -> int:
        target = output_dir / "series" / f"{code}.json"
        rows = paginate(f"{API}/obs_elab", {
            "code_entite": code,
            "grandeur_hydro_elab": "QmnJ",
            "date_debut_obs_elab": args.start,
            "fields": fields,
            "size": 20000,
        })
        site_rows = [r for r in rows if r.get("code_station") is None]
        if not site_rows:
            stations = sorted({r["code_station"] for r in rows if r.get("code_station")})
            site_rows = [r for r in rows if stations and r.get("code_station") == stations[0]]
        series = sorted((r["date_obs_elab"][:10], r["resultat_obs_elab"]) for r in site_rows if r.get("resultat_obs_elab") is not None)
        target.write_text(json.dumps({"code_site": code, "dates": [d for d, _ in series], "q": [q for _, q in series]}))
        time.sleep(args.delay_s)
        return len(series)

    from concurrent.futures import ThreadPoolExecutor
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        for number, count in enumerate(pool.map(download, pending), start=1):
            if number % 50 == 0:
                print(f"[{number}/{len(pending)}] downloaded", flush=True)
    print("done", flush=True)


if __name__ == "__main__":
    main()
