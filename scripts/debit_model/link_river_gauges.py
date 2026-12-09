"""Link canyons to river gauges on their own stream (see river_gauges.py): French canyons
(metropolitan France and La Réunion, each on its own OpenStreetMap extract) to the Hub'Eau gauges
(``fetch_hubeau.py``), Spanish canyons to the SAIH Ebro gauges (``fetch_saih.py``) and to the gauges of
the Catalan internal basins (ACA, ``fetch_aca.py``), Swiss canyons to the federal BAFU gauges
(``fetch_bafu.py``). Italian, Slovenian and Andalusian canyons to the networks of
``river_gauges.EXTRA_NETWORKS``.

* downstream: gauge reached by walking down the OpenStreetMap waterways from the canyon's exit
  (``osm_waterways.py``) without crossing a lake or reservoir (``river_gauges.MAX_LAKE_KM``), gauge basin 0.7 to ``--max-ratio`` times the canyon's (Hub'Eau;
  ``--saih-max-ratio`` for SAIH Ebro, whose gauges are on the larger rivers, ``--bafu-max-ratio``
  for BAFU), at most ``--max-km`` along the rivers;
* upstream: gauge inside the canyon's catchment polygon, 0.25 to 1.05 times its area.

Candidates are sorted with a usable series first (3 years of daily means, gauge still in service),
then gauges without strong influence (Hub'Eau ``influence_generale_site`` 3 or 4: regulated all
year; SAIH gives none), then the closest basin area. Each link names its ``provider``. Each canyon's
list also carries the agreement of the first usable gauge with its reports (``agreement``: count,
Spearman rho and AUC of the flow for GROS and above), used to decide what the app shows.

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
REUNION_REGION = "04"
REUNION = "La Réunion"
ANTILLES_REGIONS = ("01", "02")  # Guadeloupe, Martinique
ANTILLES = ("Guadeloupe", "Martinique")


def country_of(c: dict) -> set[str]:
    """Countries of a catalog canyon ("France , Suisse" on a border)."""
    return {p.strip() for p in (c.get("pays") or "").split(",") if p.strip()}


def hubeau_sites(path: Path, regions: tuple[str, ...] | None = None) -> list[dict]:
    """Hub'Eau sites with a position and a basin area: metropolitan France, or the given regions."""
    def wanted(s):
        region = (s.get("code_region") or [None])[0]
        if region is None:
            return False
        return region in regions if regions else region not in OVERSEAS_REGIONS
    return [{"code": s["code_site"], "label": s.get("libelle_site"), "river": s.get("libelle_cours_eau"),
             "latitude": s["latitude_site"], "longitude": s["longitude_site"], "area": float(s["surface_bv"]),
             "influence": s.get("influence_generale_site")}
            for s in json.loads(path.read_text())
            if s.get("latitude_site") is not None and s.get("surface_bv") and wanted(s)]


def area_sites(path: Path) -> list[dict]:
    """Gauges with a position and a basin area (``fetch_bafu.py``: CAMELS-CH or computed areas,
    ``fetch_aca.py``: computed areas, ``gauge_areas.py --fill``)."""
    if not path.exists():
        return []
    return [{"code": s["code"], "label": s.get("label"), "river": s.get("river"), "latitude": s["latitude"],
             "longitude": s["longitude"], "area": float(s["areaKm2"]), "influence": None}
            for s in json.loads(path.read_text()) if s.get("latitude") is not None and s.get("areaKm2")]


def saih_sites(path: Path) -> list[dict]:
    """SAIH Ebro gauges with a position and a basin area (``fetch_saih.py``)."""
    if not path.exists():
        return []
    return [{"code": s["code"], "label": s.get("label"), "river": s.get("river"), "latitude": s["latitude"],
             "longitude": s["longitude"], "area": float(s["areaKm2"]), "influence": None}
            for s in json.loads(path.read_text()) if s.get("latitude") is not None and s.get("areaKm2")]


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
    parser.add_argument("--saih-sites", default="build/debit-model/saih/sites.json")
    parser.add_argument("--saih-series-dir", default="build/debit-model/saih/series")
    parser.add_argument("--saih-waterways", default="build/debit-model/osm-rivers/espagne-waterways.gpkg")
    parser.add_argument("--saih-max-ratio", type=float, default=RG.MAX_SAIH_AREA_RATIO)
    parser.add_argument("--reunion-waterways", default="build/debit-model/osm-rivers/reunion-waterways.gpkg")
    parser.add_argument("--antilles-waterways", default="build/debit-model/osm-rivers/antilles-waterways.gpkg")
    parser.add_argument("--bafu-sites", default="build/debit-model/bafu/sites.json")
    parser.add_argument("--bafu-series-dir", default="build/debit-model/bafu/series")
    parser.add_argument("--bafu-waterways", default="build/debit-model/osm-rivers/suisse-waterways.gpkg")
    parser.add_argument("--bafu-max-ratio", type=float, default=RG.MAX_BAFU_AREA_RATIO)
    parser.add_argument("--aca-sites", default="build/debit-model/aca/sites.json")
    parser.add_argument("--aca-series-dir", default="build/debit-model/aca/series")
    parser.add_argument("--aca-max-ratio", type=float, default=RG.MAX_SAIH_AREA_RATIO)
    parser.add_argument("--observations", default="build/debit-pipeline/descente-refresh-2026-10-13/valid_debit_observations.jsonl")
    parser.add_argument("--max-ratio", type=float, default=RG.MAX_AREA_RATIO)
    parser.add_argument("--max-km", type=float, default=RG.MAX_PATH_KM)
    parser.add_argument("--display", action="store_true",
                        help="also the networks only the app shows (river_gauges.DISPLAY_NETWORKS)")
    parser.add_argument("--output", default="build/debit-model/river-gauges/links.json")
    args = parser.parse_args()

    canyons = {c["id"]: c for c in json.loads(Path(args.canyons).read_text())}
    sheds = {int(w["canyonId"]): w for w in json.loads(Path(args.watersheds).read_text())}
    points: dict[int, dict[str, tuple[float, float]]] = {}
    for p in json.loads(Path(args.geo_points).read_text()):
        if p.get("latitude") is not None:
            points.setdefault(p["canyonId"], {})[p["type"]] = (p["latitude"], p["longitude"])
    def in_reunion(c):
        return REUNION in (c.get("departement") or "")

    def in_antilles(c):
        return "France" in country_of(c) and (c.get("departement") or "") in ANTILLES
    # (provider, sites, series directory, waterways, canyons linked on this network)
    networks = [
        ("hubeau", hubeau_sites(Path(args.sites)), Path(args.series_dir), args.waterways,
         lambda c: "France" in country_of(c) and not in_reunion(c) and not in_antilles(c)),
        ("hubeau", hubeau_sites(Path(args.sites), (REUNION_REGION,)), Path(args.series_dir), args.reunion_waterways, in_reunion),
        ("hubeau", hubeau_sites(Path(args.sites), ANTILLES_REGIONS), Path(args.series_dir), args.antilles_waterways, in_antilles),
        ("saih", saih_sites(Path(args.saih_sites)), Path(args.saih_series_dir), args.saih_waterways,
         lambda c: "Espagne" in country_of(c)),
        ("bafu", area_sites(Path(args.bafu_sites)), Path(args.bafu_series_dir), args.bafu_waterways,
         lambda c: "Suisse" in country_of(c)),
        ("aca", area_sites(Path(args.aca_sites)), Path(args.aca_series_dir), args.saih_waterways,
         lambda c: "Espagne" in country_of(c)),
    ]
    extra = RG.ALL_NETWORKS if args.display else RG.EXTRA_NETWORKS
    for provider, (folder, prefix, country, ways) in extra.items():
        sites = area_sites(Path("build/debit-model") / folder / "sites.json")
        networks.append((provider, [{**s, "code": prefix + str(s["code"])} for s in sites], Path("build/debit-model") / folder / "series",
                         f"build/debit-model/osm-rivers/{ways}-waterways.gpkg", lambda c, country=country: country in country_of(c)))
    usable: dict[str, RG.Series] = {}
    for provider, sites, series_dir, _, _ in networks:
        for s in sites:
            path = series_dir / RG.series_file(provider, s["code"])
            if path.exists():
                payload = json.loads(path.read_text())
                if RG.usable(payload):
                    usable[s["code"]] = RG.Series(payload["dates"], payload["q"])
    reports: dict[int, list[tuple[int, int]]] = {}
    with Path(args.observations).open(encoding="utf-8") as handle:
        for line in handle:
            row = json.loads(line)
            if row.get("niveau") in F.RANK_BY_LEVEL and row.get("date"):
                reports.setdefault(int(row["canyonId"]), []).append((F.to_epoch_day(date.fromisoformat(row["date"])), F.RANK_BY_LEVEL[row["niveau"]]))

    def record(provider, s, kind, area, ref, path_km=None, snap_m=None) -> dict:
        return {"code": s["code"], "provider": provider, "kind": kind, "label": s["label"], "river": s["river"],
                "latitude": s["latitude"], "longitude": s["longitude"],
                "areaG": s["area"], "areaC": round(area, 3), "ratio": round(s["area"] / area, 3),
                "distKm": round(haversine_km(ref[0], ref[1], s["latitude"], s["longitude"]), 2),
                "pathKm": None if path_km is None else round(path_km, 2), "influence": s["influence"],
                "usable": s["code"] in usable, "snapCanyonM": None if snap_m is None else round(snap_m),
                "snapGaugeM": round(s["_snap"].dist_m) if "_snap" in s else None}

    links: dict[str, list[dict]] = {}
    stats = Counter()
    max_ratio = {"hubeau": args.max_ratio, "saih": args.saih_max_ratio, "bafu": args.bafu_max_ratio, "aca": args.aca_max_ratio,
                 **{provider: RG.MAX_SAIH_AREA_RATIO for provider in RG.ALL_NETWORKS}}
    for provider, sites, _, waterways, linked_here in networks:
        if not sites or not Path(waterways).exists():
            continue
        net = W.Network(waterways)
        water = Path(waterways.replace("-waterways.gpkg", "-water.gpkg"))
        lakes = W.Lakes(str(water)) if water.exists() else None
        on_way: dict[int, list] = {}
        for s in sites:
            river = W.norm(s["river"])
            snap = net.snap(s["longitude"], s["latitude"], 400, {river} if river else set(), prefer_river=s["area"] > 100)
            if snap is not None:
                s["_snap"] = snap
                on_way.setdefault(snap.way, []).append((snap.index, s))
        for cid, c in canyons.items():
            if not linked_here(c) or str(cid) in links:
                continue
            w, pts = sheds.get(cid), points.get(cid, {})
            ref = next((pts[t] for t in EXIT_POINTS if t in pts), next(iter(pts.values()), None))
            area = float((w or {}).get("upstreamCatchmentAreaKm2") or 0)
            if ref is None or area <= 0:
                stats[f"{provider}: no catchment or point"] += 1
                continue
            names = {n for n in [W.norm(c.get("coursEau")), W.norm(c.get("bassin")), W.norm(c.get("nom"))]
                     + [W.norm(x) for x in (c.get("nomComplet") or "").split(",")] if n}
            found: dict[str, dict] = {}
            geometry = w["geometry"] if isinstance(w["geometry"], dict) else json.loads(w["geometry"])
            polygon = shape(geometry)
            for s in sites:
                if abs(s["latitude"] - ref[0]) > 0.4 or abs(s["longitude"] - ref[1]) > 0.6:
                    continue
                if 0.25 <= s["area"] / area <= 1.05 and polygon.contains(Point(s["longitude"], s["latitude"])):
                    found[s["code"]] = record(provider, s, "upstream", area, ref)
            snap = net.snap(ref[1], ref[0], 500, names)
            if snap is None:
                stats[f"{provider}: exit off the network"] += 1
            else:
                lake_before = 0.0  # lake kilometres of the pieces already walked
                for way, i0, i1, km0 in net.walk(snap, args.max_km):
                    for index, s in on_way.get(way, ()):
                        if i0 <= index <= i1 and s["code"] not in found:
                            km = km0 + net.km_along(way, i0, index)
                            if 0.7 <= s["area"] / area <= max_ratio[provider] and km <= args.max_km:
                                lake = 0.0 if lakes is None else lake_before + lakes.km_inside(*net.line(way, i0, index), net.kx)
                                if lake < RG.MAX_LAKE_KM:
                                    found[s["code"]] = record(provider, s, "downstream", area, ref, km, snap.dist_m)
                    if lakes is not None:
                        lake_before += lakes.km_inside(*net.line(way, i0, i1), net.kx)
            if not found:
                stats[f"{provider}: no gauge"] += 1
                continue
            ordered = sorted(found.values(), key=lambda b: (not b["usable"], b["influence"] in (3, 4), abs(math.log(b["ratio"])), b["distKm"]))
            first = next((b for b in ordered if b["usable"]), None)
            if first is not None:
                series = usable[first["code"]]
                pairs = [(series.at(d), r) for d, r in reports.get(cid, []) if not math.isnan(series.at(d))]
                first["agreement"] = agreement([q for q, _ in pairs], [r for _, r in pairs])
            links[str(cid)] = ordered
            stats[f"{provider}: " + ("linked" if first is not None else "linked, no usable series")] += 1
    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(links, ensure_ascii=False, indent=0))
    print(dict(stats))
    chosen = [next(b for b in v if b["usable"]) for v in links.values() if any(b["usable"] for b in v)]
    print("kinds:", Counter(b["kind"] for b in chosen), "ratio p10/50/90:", np.percentile([b["ratio"] for b in chosen], [10, 50, 90]).round(2))


if __name__ == "__main__":
    main()
