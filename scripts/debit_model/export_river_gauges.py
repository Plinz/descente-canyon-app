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
* ``show``: whether the app shows the gauge. Not when the gauge is regulated all year (Hub'Eau
  influence 3 or 4) or when the canyon's reports disagree with it (``MIN_SHOWN_RHO`` on at least
  ``MIN_AGREEMENT_REPORTS`` reports); the ranges and zones only when they agree with it, canyon by
  canyon (``gauge_zones.py``).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/export_river_gauges.py \\
        --dataset-dir build/debit-model/dataset-v10
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import numpy as np
import pandas as pd

import features as F
import gauge_zones as Z
import river_gauges as RG

MIN_RANGE_REPORTS = 3
MIN_AGREEMENT_REPORTS = 10
MIN_SHOWN_RHO = 0.3
HIDDEN_RHO = 0.15
REGULATED = (3, 4)
# Last days of each series, whatever the reports: those after the dataset's (``recent``).
RECENT_DAYS = 120


# Name the server and the app know a network by, when it is not the one of the links.
SERVED_PROVIDERS = {"piemonte": "arpap"}


def extra_station_fields(root: Path = Path("build/debit-model")) -> dict[str, dict]:
    """Code of the links (with its network's prefix) -> what the network's files say of the gauge."""
    fields: dict[str, dict] = {}
    for folder, prefix, _, _ in RG.EXTRA_NETWORKS.values():
        sites, server = root / folder / "sites.json", root / folder / "server.json"
        if sites.exists():
            for site in json.loads(sites.read_text()):
                code = str(site["code"]).removeprefix(prefix)
                fields[prefix + code] = {key: value for key, value in site.items() if key != "code"}
        if server.exists():
            for code, more in json.loads(server.read_text()).items():
                fields.setdefault(prefix + code.removeprefix(prefix), {}).update(more)
    return fields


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
    parser.add_argument("--output", default="modele_statistique/river_gauges.json")
    args = parser.parse_args()

    links, stations, series = RG.load(Path(args.links), {"hubeau": Path(args.series_dir), "saih": Path(args.saih_series_dir),
                                                         "bafu": Path(args.bafu_series_dir), "aca": Path(args.aca_series_dir),
                                                         **RG.extra_series_dirs()})
    extra_fields = extra_station_fields()
    saih_signals = {site["code"]: site.get("signal") for site in json.loads(Path(args.saih_sites).read_text())} \
        if Path(args.saih_sites).exists() else {}
    aca_variables = {site["code"]: site.get("variable") for site in json.loads(Path(args.aca_sites).read_text())} \
        if Path(args.aca_sites).exists() else {}
    raw = json.loads(Path(args.links).read_text())
    histories = pd.read_pickle(Path(args.dataset_dir) / "canyon_history.pkl")
    base = pd.read_pickle(Path(args.dataset_dir) / "base.pkl")[["canyonId", "day", "rank"]]
    labels = {int(c): list(zip(g["day"], g["rank"])) for c, g in base.groupby("canyonId")}

    out_stations = {}
    out_canyons = {}
    shown = with_zones = 0
    for canyon_id, link in sorted(links.items()):
        code = link["code"]
        s = series[code]
        if code not in out_stations:
            entry = next(b for b in raw[str(canyon_id)] if b["code"] == code)
            provider = {"saih": {"provider": "saih", "signal": saih_signals.get(code)},
                        "bafu": {"provider": "bafu"},
                        "aca": {"provider": "aca", "variable": aca_variables.get(code)}}.get(entry.get("provider"), {})
            if entry.get("provider") in RG.EXTRA_NETWORKS:
                provider = {**extra_fields.get(code, {}), "provider": SERVED_PROVIDERS.get(entry["provider"], entry["provider"])}
            out_stations[code] = {**provider, "label": entry["label"], "river": entry["river"], "latitude": round(entry["latitude"], 5),
                                  "longitude": round(entry["longitude"], 5), "influence": entry["influence"],
                                  "seriesEnd": F.from_epoch_day(int(s.days[-1])).isoformat(),
                                  "recentStart": int(s.days[-RECENT_DAYS]),
                                  "recent": [None if math.isnan(v) else round(float(v), 4) for v in s.log_q[-RECENT_DAYS:]],
                                  **stations[code].to_json()}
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
    providers = {s.get("provider", "hubeau") for s in out_stations.values()}
    credits = [
        ("hubeau", "Hub'Eau hydrométrie (Etalab Licence Ouverte 2.0)"),
        ("saih", "SAIH Ebro (Confederación Hidrográfica del Ebro, loi 18/2015), surfaces CEDEX Anuario de Aforos"),
        ("bafu", "OFEV/BAFU données hydrologiques (opendata.swiss, libre usage), surfaces CAMELS-CH (CC BY 4.0)"),
        ("aca", "Agència Catalana de l'Aigua (dades obertes)"),
    ]
    payload = {
        "source": ", ".join([text for key, text in credits if key in providers] + ["liens OpenStreetMap (ODbL)"]),
        "stations": out_stations,
        "canyons": out_canyons,
    }
    Path(args.output).write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")))
    print(f"{len(out_canyons)} canyons, {len(out_stations)} gauges, shown {shown}, with zones {with_zones}, "
          f"{Path(args.output).stat().st_size / 1e6:.2f} MB")


if __name__ == "__main__":
    main()
