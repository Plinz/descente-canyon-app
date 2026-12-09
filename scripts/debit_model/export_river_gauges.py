"""Writes ``modele_statistique/river_gauges.json``: what the server needs for the river gauge
features (river_gauges.py) and what the app shows next to the estimate.

* ``stations``: each linked gauge (Hub'Eau site code, SAIH Ebro station code with ``provider``
  ``saih`` and its quarter-hour ``signal``, BAFU station number with ``provider`` ``bafu``), its name, river, position, basin area, climatology of
  log daily flow per month (the anomaly of ``rgZ``); the gauges of the other networks
  (``river_gauges.EXTRA_NETWORKS``) carry their ``provider`` and every field of their ``sites.json``
  and, when there is one, ``server.json`` (what the module of ``river_networks`` needs); the last day of its series here
  (``seriesEnd``: the server reads the following days from Hub'Eau or SAIH Ebro) and its last
  ``RECENT_DAYS`` log flows (``recent`` from epoch day ``recentStart``: the reports that came after
  the dataset);
* ``canyons``: the chosen link of each canyon (``link_river_gauges.py``, first usable gauge), the
  log flow of the gauge on the canyon's report days up to the gauge's ``seriesEnd`` (``flows``,
  epoch day -> log m³/s; the server measures the later days itself), and for the app the gauge flow of the canyon's reports by level
  (``ranges``: quartiles and median in m³/s, levels with at least ``MIN_RANGE_REPORTS`` reports,
  read by apps up to 3.5.x) and the flow ``zones`` of the levels the gauge tells apart
  (``gauge_zones.py``);
* ``display``: what the app shows, canyon by canyon (``display_gauges.py``): gauges in
  order of preference, of the canyon's stream or of a neighbouring river, with their zones or, without
  zones, the last reports and their flow. A gauge only shown has its station here too, and each
  station its ``usual`` flows (percentiles ``USUAL_PERCENTILES`` of its daily means);
* ``show`` (``canyons``, read by servers built before ``display``): whether to show the model's gauge. Not when the gauge is regulated all year (Hub'Eau
  influence 3 or 4) or when the canyon's reports disagree with it (``MIN_SHOWN_RHO`` on at least
  ``MIN_AGREEMENT_REPORTS`` reports); the ranges and zones only when they agree with it, canyon by
  canyon (``gauge_zones.py``).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_hubeau.py --realtime
    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/export_river_gauges.py \\
        --dataset-dir build/debit-model/dataset-v14e
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import numpy as np
import pandas as pd

import display_gauges as D
import features as F
import gauge_zones as Z
import link_river_gauges as L
import river_gauges as RG

MIN_RANGE_REPORTS = 3
MIN_AGREEMENT_REPORTS = 10
MIN_SHOWN_RHO = 0.3
HIDDEN_RHO = 0.15
REGULATED = (3, 4)
# Last days of each series, whatever the reports: those after the dataset's (``recent``).
RECENT_DAYS = 120
USUAL_PERCENTILES = (10, 25, 75, 90)


# Name the server and the app know a network by, when it is not the one of the links.
SERVED_PROVIDERS = {"piemonte": "arpap"}


def extra_station_fields(root: Path = Path("build/debit-model")) -> dict[str, dict]:
    """Code of the links (with its network's prefix) -> what the network's files say of the gauge."""
    fields: dict[str, dict] = {}
    for folder, prefix, _, _ in RG.ALL_NETWORKS.values():
        sites, server = root / folder / "sites.json", root / folder / "server.json"
        if sites.exists():
            for site in json.loads(sites.read_text()):
                code = str(site["code"]).removeprefix(prefix)
                fields[prefix + code] = {key: value for key, value in site.items() if key != "code"}
        if server.exists():
            for code, more in json.loads(server.read_text()).items():
                fields.setdefault(prefix + code.removeprefix(prefix), {}).update(more)
    return fields


def station_entry(gauge: D.Gauge, provider_fields: dict, climatology: dict) -> dict:
    """A gauge of the asset, whether the model reads it or only the app shows it."""
    s = gauge.series
    known = np.exp(s.log_q[np.isfinite(s.log_q)])
    return {**provider_fields, "label": gauge.label, "river": gauge.river, "latitude": round(gauge.latitude, 5),
            "longitude": round(gauge.longitude, 5), "influence": gauge.influence,
            "seriesEnd": F.from_epoch_day(int(s.days[-1])).isoformat(),
            "recentStart": int(s.days[-RECENT_DAYS]),
            "recent": [None if math.isnan(v) else round(float(v), 4) for v in s.log_q[-RECENT_DAYS:]],
            "usual": [round(float(v), 3) for v in np.percentile(known, USUAL_PERCENTILES)],
            **climatology}


def display_gauges_of(series_dirs: dict[str, Path], sites: dict[str, list[dict]], realtime: set[str] | None) -> dict[str, D.Gauge]:
    """Every gauge fit to be shown: a year of daily means or more, still measuring (Hub'Eau: a
    real-time discharge, in [realtime] when known)."""
    gauges: dict[str, D.Gauge] = {}
    for provider, found in sites.items():
        for site in found:
            code = site["code"]
            if provider == "hubeau" and realtime is not None and code not in realtime:
                continue
            path = series_dirs[provider] / RG.series_file(provider, code)
            if not path.exists():
                continue
            payload = json.loads(path.read_text())
            dates = payload.get("dates") or []
            if len(dates) < D.MIN_SERIES_DAYS or (dates[-1] < RG.ACTIVE_SINCE and provider not in RG.HISTORY_ONLY):
                continue
            gauges[code] = D.Gauge(code, provider, site["label"], site["river"], site["latitude"], site["longitude"],
                                   site["area"], site["influence"], RG.Series(payload["dates"], payload["q"]))
    return gauges


def sites_by_network(root: Path) -> dict[str, list[dict]]:
    """Provider -> its gauges with a position and a basin area, as the linker reads them."""
    hubeau = root / "hubeau/sites.json"
    sites = {"hubeau": L.hubeau_sites(hubeau) + L.hubeau_sites(hubeau, (L.REUNION_REGION,))
             + L.hubeau_sites(hubeau, L.ANTILLES_REGIONS),
             "saih": L.saih_sites(root / "saih/sites.json"),
             "bafu": L.area_sites(root / "bafu/sites.json"),
             "aca": L.area_sites(root / "aca/sites.json")}
    for provider, (folder, prefix, _, _) in RG.ALL_NETWORKS.items():
        found = L.area_sites(root / folder / "sites.json")
        if provider in RG.HISTORY_ONLY and found:
            measuring = {str(s["code"]) for s in json.loads((root / folder / "sites.json").read_text()) if s.get("realtime")}
            found = [s for s in found if str(s["code"]) in measuring]
        sites[provider] = [{**s, "code": prefix + str(s["code"])} for s in found]
    return sites


def canyon_places(canyons: Path, watersheds: Path, geo_points: Path) -> dict[int, tuple[tuple[float, float], float]]:
    """Canyon -> its exit (else another point) and catchment area, 0 when unknown."""
    areas = {int(w["canyonId"]): float(w.get("upstreamCatchmentAreaKm2") or 0) for w in json.loads(watersheds.read_text())}
    points: dict[int, dict[str, tuple[float, float]]] = {}
    for p in json.loads(geo_points.read_text()):
        if p.get("latitude") is not None:
            points.setdefault(p["canyonId"], {})[p["type"]] = (p["latitude"], p["longitude"])
    places = {}
    for canyon in json.loads(canyons.read_text()):
        found = points.get(canyon["id"])
        if found:
            ref = next((found[t] for t in L.EXIT_POINTS if t in found), next(iter(found.values())))
            places[canyon["id"]] = (ref, areas.get(canyon["id"], 0.0))
    return places


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--links", default="build/debit-model/river-gauges/links.json")
    parser.add_argument("--series-dir", default="build/debit-model/hubeau/series")
    parser.add_argument("--saih-series-dir", default="build/debit-model/saih/series")
    parser.add_argument("--saih-sites", default="build/debit-model/saih/sites.json")
    parser.add_argument("--bafu-series-dir", default="build/debit-model/bafu/series")
    parser.add_argument("--aca-series-dir", default="build/debit-model/aca/series")
    parser.add_argument("--aca-sites", default="build/debit-model/aca/sites.json")
    parser.add_argument("--dataset-dir", default="build/debit-model/dataset")
    parser.add_argument("--display-links", help="links to show from (default: --links), with the networks the model does not read")
    parser.add_argument("--realtime", default="build/debit-model/hubeau/realtime.json")
    parser.add_argument("--canyons", default="offline-data/full/room-import/canyons.json")
    parser.add_argument("--watersheds", default="offline-data/full/room-import/watersheds.json")
    parser.add_argument("--geo-points", default="offline-data/full/room-import/geo_points.json")
    parser.add_argument("--output", default="modele_statistique/river_gauges.json")
    args = parser.parse_args()

    series_dirs = {"hubeau": Path(args.series_dir), "saih": Path(args.saih_series_dir), "bafu": Path(args.bafu_series_dir),
                   "aca": Path(args.aca_series_dir), **RG.extra_series_dirs()}
    links, stations, series = RG.load(Path(args.links), series_dirs)
    extra_fields = extra_station_fields()
    saih_signals = {site["code"]: site.get("signal") for site in json.loads(Path(args.saih_sites).read_text())} \
        if Path(args.saih_sites).exists() else {}
    aca_variables = {site["code"]: site.get("variable") for site in json.loads(Path(args.aca_sites).read_text())} \
        if Path(args.aca_sites).exists() else {}
    raw = json.loads(Path(args.links).read_text())
    histories = pd.read_pickle(Path(args.dataset_dir) / "canyon_history.pkl")
    base = pd.read_pickle(Path(args.dataset_dir) / "base.pkl")[["canyonId", "day", "rank"]]
    labels = {int(c): list(zip(g["day"], g["rank"])) for c, g in base.groupby("canyonId")}

    def provider_fields(code: str, provider: str) -> dict:
        if provider in RG.ALL_NETWORKS:
            return {**extra_fields.get(code, {}), "provider": SERVED_PROVIDERS.get(provider, provider)}
        return {"saih": {"provider": "saih", "signal": saih_signals.get(code)},
                "bafu": {"provider": "bafu"},
                "aca": {"provider": "aca", "variable": aca_variables.get(code)}}.get(provider, {})

    out_stations = {}
    out_canyons = {}
    model_entries = {}  # what the app shows of the model's gauge, when it shows it
    shown = with_zones = 0
    for canyon_id, link in sorted(links.items()):
        code = link["code"]
        s = series[code]
        if code not in out_stations:
            entry = next(b for b in raw[str(canyon_id)] if b["code"] == code)
            gauge = D.Gauge(code, entry.get("provider", "hubeau"), entry["label"], entry["river"], entry["latitude"],
                            entry["longitude"], entry["areaG"], entry["influence"], s)
            out_stations[code] = station_entry(gauge, provider_fields(code, gauge.provider), stations[code].to_json())
        history = histories.get(canyon_id, [])
        flows = {}
        for day, _ in history[-RG.KNN_REPORTS:]:
            value = s.at(int(day))
            if not math.isnan(value):
                flows[str(int(day))] = round(value, 4)
        ranges = {}
        by_level: dict[int, list[float]] = {}
        reports = []  # (rank, flow) oldest first
        for day, rank in sorted(labels.get(canyon_id, [])):
            value = s.at(int(day))
            if not math.isnan(value):
                by_level.setdefault(int(rank), []).append(math.exp(value))
                reports.append((int(rank), math.exp(value)))
        for rank, values in sorted(by_level.items()):
            if len(values) >= MIN_RANGE_REPORTS:
                q25, q50, q75 = np.percentile(values, [25, 50, 75])
                ranges[F.LEVELS[rank]] = [round(float(q25), 3), round(float(q50), 3), round(float(q75), 3), len(values)]
        agreement = link.get("agreement") or {}
        count, rho = agreement.get("count") or 0, agreement.get("rho")
        regulated = link.get("influence") in REGULATED
        disagree = count >= MIN_AGREEMENT_REPORTS and rho is not None and rho < HIDDEN_RHO
        show = not regulated and not disagree
        ranges_ok = show and count >= MIN_AGREEMENT_REPORTS and rho is not None and rho >= MIN_SHOWN_RHO
        zones = Z.zones(reports, F.LEVELS) if ranges_ok else []
        shown += show
        with_zones += bool(zones)
        out_canyons[str(canyon_id)] = {
            "code": code, "kind": link["kind"], "areaKm2": link["areaC"], "gaugeAreaKm2": link["areaG"],
            "pathKm": link.get("pathKm"), "distKm": link.get("distKm"),
            "agreement": {"count": count, "rho": rho, "auc": agreement.get("auc")},
            "show": show, "ranges": ranges if zones else {}, "zones": zones, "flows": flows,
        }
        if show:
            rows = [(int(day), int(rank), math.exp(s.at(int(day)))) for day, rank in sorted(labels.get(canyon_id, []))
                    if not math.isnan(s.at(int(day)))]
            model_entries[canyon_id] = D.entry({"kind": link["kind"], "areaKm2": link["areaC"], "pathKm": link.get("pathKm"),
                                                "distKm": link.get("distKm")}, code, link["areaG"], rows, zones,
                                               ranges if zones else {})
    # What the app shows: the canyon's stream first, else a neighbouring river.
    realtime_path = Path(args.realtime)
    realtime = set(json.loads(realtime_path.read_text())) | D.LIVE_ELSEWHERE if realtime_path.exists() else None
    shown_gauges = display_gauges_of(series_dirs, sites_by_network(Path("build/debit-model")), realtime)
    display_links = json.loads(Path(args.display_links or args.links).read_text())
    places = canyon_places(Path(args.canyons), Path(args.watersheds), Path(args.geo_points))
    everywhere = list(shown_gauges.values())
    out_display = {}
    out_preferred = {}
    for canyon_id, (position, area) in sorted(places.items()):
        reports = [(int(day), int(rank)) for day, rank in labels.get(canyon_id, [])]
        model = links.get(canyon_id)
        first = model_entries.get(canyon_id)
        entries = D.own_stream(display_links.get(str(canyon_id), []), shown_gauges, reports, first=first,
                               skip=model["code"] if model and first is None else None)
        near = None
        if not entries:
            entries = D.neighbours(position, area, everywhere, reports) or D.regional(position, area, everywhere, reports)
        else:
            # A gauge linked to the canyon's stream is no neighbour, shown or not.
            stream = {candidate["code"] for candidate in display_links.get(str(canyon_id), [])}
            stream |= {entry["code"] for entry in entries} | ({model["code"]} if model else set())
            around = D.neighbours(position, area, [g for g in everywhere if g.code not in stream], reports)
            near = D.takeover(entries[0], around, shown_gauges, reports)
            entries = entries + D.stand_ins(entries, around, near)
        if not entries:
            continue
        out_display[str(canyon_id)] = entries
        if near:
            out_preferred[str(canyon_id)] = near
        for entry in [*entries, *([near] if near else [])]:
            code = entry["code"]
            if code not in out_stations:
                gauge = shown_gauges[code]
                climatology = RG.Station.from_series(code, gauge.area_km2, gauge.series.days, gauge.series.log_q).to_json()
                out_stations[code] = station_entry(gauge, provider_fields(code, gauge.provider), climatology)
    providers = {s.get("provider", "hubeau") for s in out_stations.values()}
    credits = [
        ("hubeau", "Hub'Eau hydrométrie (Etalab Licence Ouverte 2.0)"),
        ("saih", "SAIH Ebro (Confederación Hidrográfica del Ebro, loi 18/2015), surfaces CEDEX Anuario de Aforos"),
        ("bafu", "OFEV/BAFU données hydrologiques (opendata.swiss, libre usage), surfaces CAMELS-CH (CC BY 4.0)"),
        ("aca", "Agència Catalana de l'Aigua (dades obertes)"),
        ("ehyd", "ehyd.gv.at (CC BY 4.0)"),
        ("bolzano", "Province autonome de Bolzano (CC0)"),
    ]
    payload = {
        "source": ", ".join([text for key, text in credits if key in providers] + ["liens OpenStreetMap (ODbL)"]),
        "stations": out_stations,
        "canyons": out_canyons,
        "display": out_display,
        "preferred": out_preferred,
    }
    Path(args.output).write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")))
    first = [out_preferred.get(canyon_id, entries[0]) for canyon_id, entries in out_display.items()]
    print(f"{len(out_canyons)} canyons, {len(out_stations)} gauges, model gauge shown {shown}, with zones {with_zones}, "
          f"{Path(args.output).stat().st_size / 1e6:.2f} MB")
    print(f"display: {len(first)} canyons ({sum(e['kind'] == D.NEIGHBOUR for e in first)} on a neighbouring river), "
          f"with zones {sum(bool(e['zones']) for e in first)}, {len(out_preferred)} take over from the own gauge")


if __name__ == "__main__":
    main()
