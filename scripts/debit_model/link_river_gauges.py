"""Link French canyons to Hub'Eau gauges on their own stream (see river_gauges.py).

* downstream: gauge reached by walking down the OpenStreetMap waterways from the canyon's exit
  (``osm_waterways.py``), gauge basin 0.7 to ``--max-ratio`` times the canyon's, at most
  ``--max-km`` along the rivers;
* upstream: gauge inside the canyon's catchment polygon, 0.25 to 1.05 times its area.

Candidates are sorted with a usable series first (3 years of QmnJ in ``--series-dir``, gauge still in
service), then gauges
without strong influence (Hub'Eau ``influence_generale_site`` 3 or 4: regulated all year), then the
closest basin area. Each canyon's list also carries the agreement of the first usable gauge with its
reports (``agreement``: count, Spearman rho and AUC of the flow for GROS and above), used to decide
what the app shows.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/link_river_gauges.py
"""
from __future__ import annotations

import argparse
import json
import math
from collections import Counter
from datetime import date
from pathlib import Path

import numpy as np
from shapely.geometry import Point, shape

import features as F
import osm_waterways as W
import river_gauges as RG

EXIT_POINTS = ("SORTIE", "PARKING_AVAL", "ENTREE")
OVERSEAS_REGIONS = ("01", "02", "03", "04", "06")


def haversine_km(a, b, c, d) -> float:
    p1, p2 = math.radians(a), math.radians(c)
    x = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(d - b) / 2) ** 2
    return 12742 * math.asin(math.sqrt(x))


def agreement(flows: list[float], ranks: list[int]) -> dict:
    """Spearman rho between log flow and level, AUC of the flow for GROS and above."""
    out = {"count": len(flows), "rho": None, "auc": None}
    if len(flows) < 5:
        return out
    x, y = np.array(flows), np.array(ranks)
    rx = np.argsort(np.argsort(x)).astype(float)
    ry = np.argsort(np.argsort(y + np.arange(len(y)) * 1e-9)).astype(float)
    if rx.std() > 0 and ry.std() > 0:
        out["rho"] = round(float(np.corrcoef(rx, ry)[0, 1]), 3)
    high = y >= F.HIGH_RANK
    if 0 < high.sum() < len(y):
        pos, neg = x[high], x[~high]
        wins = (pos[:, None] > neg[None, :]).sum() + 0.5 * (pos[:, None] == neg[None, :]).sum()
        out["auc"] = round(float(wins / (len(pos) * len(neg))), 3)
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--canyons", default="offline-data/full/room-import/canyons.json")
    parser.add_argument("--watersheds", default="offline-data/full/room-import/watersheds.json")
    parser.add_argument("--geo-points", default="offline-data/full/room-import/geo_points.json")
    parser.add_argument("--sites", default="build/debit-model/hubeau/sites.json")
    parser.add_argument("--series-dir", default="build/debit-model/hubeau/series")
    parser.add_argument("--waterways", default="build/debit-model/osm-rivers/france-waterways.gpkg")
    parser.add_argument("--observations", default="build/debit-pipeline/descente-refresh-2026-10-13/valid_debit_observations.jsonl")
    parser.add_argument("--max-ratio", type=float, default=RG.MAX_AREA_RATIO)
    parser.add_argument("--max-km", type=float, default=RG.MAX_PATH_KM)
    parser.add_argument("--output", default="build/debit-model/river-gauges/links.json")
    args = parser.parse_args()

    canyons = {c["id"]: c for c in json.loads(Path(args.canyons).read_text())}
    sheds = {int(w["canyonId"]): w for w in json.loads(Path(args.watersheds).read_text())}
    points: dict[int, dict[str, tuple[float, float]]] = {}
    for p in json.loads(Path(args.geo_points).read_text()):
        if p.get("latitude") is not None:
            points.setdefault(p["canyonId"], {})[p["type"]] = (p["latitude"], p["longitude"])
    sites = [s for s in json.loads(Path(args.sites).read_text())
             if s.get("latitude_site") is not None and s.get("surface_bv") and s.get("code_region") and s["code_region"][0] not in OVERSEAS_REGIONS]
    series_dir = Path(args.series_dir)
    usable: dict[str, RG.Series] = {}
    for s in sites:
        path = series_dir / f"{s['code_site']}.json"
        if path.exists():
            payload = json.loads(path.read_text())
            if RG.usable(payload):
                usable[s["code_site"]] = RG.Series(payload["dates"], payload["q"])
    reports: dict[int, list[tuple[int, int]]] = {}
    with Path(args.observations).open(encoding="utf-8") as handle:
        for line in handle:
            row = json.loads(line)
            if row.get("niveau") in F.RANK_BY_LEVEL and row.get("date"):
                reports.setdefault(int(row["canyonId"]), []).append((F.to_epoch_day(date.fromisoformat(row["date"])), F.RANK_BY_LEVEL[row["niveau"]]))

    net = W.Network(args.waterways)
    on_way: dict[int, list] = {}
    for s in sites:
        river = W.norm(s.get("libelle_cours_eau"))
        snap = net.snap(s["longitude_site"], s["latitude_site"], 400, {river} if river else set(), prefer_river=s["surface_bv"] > 100)
        if snap is not None:
            s["_snap"] = snap
            on_way.setdefault(snap.way, []).append((snap.index, s))

    def record(s, kind, area, ref, path_km=None, snap_m=None) -> dict:
        code = s["code_site"]
        return {"code": code, "kind": kind, "label": s.get("libelle_site"), "river": s.get("libelle_cours_eau"),
                "latitude": s["latitude_site"], "longitude": s["longitude_site"],
                "areaG": float(s["surface_bv"]), "areaC": round(area, 3), "ratio": round(s["surface_bv"] / area, 3),
                "distKm": round(haversine_km(ref[0], ref[1], s["latitude_site"], s["longitude_site"]), 2),
                "pathKm": None if path_km is None else round(path_km, 2), "influence": s.get("influence_generale_site"),
                "usable": code in usable, "snapCanyonM": None if snap_m is None else round(snap_m),
                "snapGaugeM": round(s["_snap"].dist_m) if "_snap" in s else None}

    links: dict[str, list[dict]] = {}
    stats = Counter()
    for cid, c in canyons.items():
        if c.get("pays") != "France":
            continue
        w, pts = sheds.get(cid), points.get(cid, {})
        ref = next((pts[t] for t in EXIT_POINTS if t in pts), next(iter(pts.values()), None))
        area = float((w or {}).get("upstreamCatchmentAreaKm2") or 0)
        if ref is None or area <= 0:
            stats["no catchment or point"] += 1
            continue
        names = {n for n in [W.norm(c.get("coursEau")), W.norm(c.get("bassin")), W.norm(c.get("nom"))]
                 + [W.norm(x) for x in (c.get("nomComplet") or "").split(",")] if n}
        found: dict[str, dict] = {}
        geometry = w["geometry"] if isinstance(w["geometry"], dict) else json.loads(w["geometry"])
        polygon = shape(geometry)
        for s in sites:
            if abs(s["latitude_site"] - ref[0]) > 0.4 or abs(s["longitude_site"] - ref[1]) > 0.6:
                continue
            if 0.25 <= s["surface_bv"] / area <= 1.05 and polygon.contains(Point(s["longitude_site"], s["latitude_site"])):
                found[s["code_site"]] = record(s, "upstream", area, ref)
        snap = net.snap(ref[1], ref[0], 500, names)
        if snap is None:
            stats["exit off the network"] += 1
        else:
            for way, i0, i1, km0 in net.walk(snap, args.max_km):
                for index, s in on_way.get(way, ()):
                    if i0 <= index <= i1 and s["code_site"] not in found:
                        km = km0 + net.km_along(way, i0, index)
                        if 0.7 <= s["surface_bv"] / area <= args.max_ratio and km <= args.max_km:
                            found[s["code_site"]] = record(s, "downstream", area, ref, km, snap.dist_m)
        if not found:
            stats["no gauge"] += 1
            continue
        ordered = sorted(found.values(), key=lambda b: (not b["usable"], b["influence"] in (3, 4), abs(math.log(b["ratio"])), b["distKm"]))
        first = next((b for b in ordered if b["usable"]), None)
        if first is not None:
            series = usable[first["code"]]
            pairs = [(series.at(d), r) for d, r in reports.get(cid, []) if not math.isnan(series.at(d))]
            first["agreement"] = agreement([q for q, _ in pairs], [r for _, r in pairs])
        links[str(cid)] = ordered
        stats["linked" if first is not None else "linked, no usable series"] += 1
    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(links, ensure_ascii=False, indent=0))
    print(dict(stats))
    chosen = [next(b for b in v if b["usable"]) for v in links.values() if any(b["usable"] for b in v)]
    print("kinds:", Counter(b["kind"] for b in chosen), "ratio p10/50/90:", np.percentile([b["ratio"] for b in chosen], [10, 50, 90]).round(2))


if __name__ == "__main__":
    main()
