"""Export the debit model and its runtime data to ``modele_statistique/``, which the server's
estimates job reads (the APK keeps only ``metrics.json`` and ``canyon_reliability.json``).

Also writes the golden vectors checked by the server's tests and verifies that the exported tree
models (``tree_model.py``) reproduce CatBoost probabilities. Each model is CatBoost averaged with the
network of ``network.py`` (``model.mlp``, ``model_horizon.mlp``, ``model_later.mlp``).
"""
from __future__ import annotations

import argparse
import json
import math
import shutil
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
import pandas as pd
from catboost import CatBoostClassifier

import evaluation as E
import features as F
import history as H
import meteofrance as M
import neighbors as N
import network as NN
import river_gauges as RG
import runtime_reference as R
import tree_model as T
from label_quality import is_message_only_high_report
from runtime_inputs import UNKNOWN, is_rain_station_key, neighbor_inputs, rain_inputs, resolve_lookup  # noqa: F401 (re-exported)
from weather_store import WeatherStore

# Probability of GROS or more from which the estimate is flagged, for every horizon: the user's choice of
# 26/12/2026 (docs/debit-prediction-model.md, "Seuil d'alerte") rather than the best F1 of a training
# (0.30 / 0.33 / 0.27). The level shown keeps its own thresholds.
ALERT_THRESHOLD = 0.27

OBSOLETE_ASSETS = [
    "high_risk_overlay.onnx",
    "model.onnx",
    "model_horizon.onnx",
    "high_risk_overlay.json",
    "high_risk_overlay_feature_spec.json",
    "high_risk_overlay_metrics.json",
    "runtime-lookups",
]


def clean_number(value):
    if value is None:
        return None
    if isinstance(value, bool):
        return 1.0 if value else 0.0
    number = float(value)
    if math.isnan(number) or math.isinf(number):
        return None
    return round(number, 6)


def write_json(path: Path, payload, minify: bool = False) -> None:
    text = json.dumps(payload, ensure_ascii=False, separators=(",", ":")) if minify else json.dumps(payload, ensure_ascii=False, indent=2)
    path.write_text(text, encoding="utf-8")


def export_static(dataset_dir: Path, output_dir: Path) -> dict[str, dict]:
    static = json.loads((dataset_dir / "canyon_static.json").read_text())
    keys = set(F.STATIC_FEATURES) | {f"hydroBand{i}ElevationM" for i in range(1, 6)} | {"hydroSoilCapacityMm"}
    keys |= {f"hydroLog{n}{s}" for n in F.RESERVOIR_NAMES for s in ("Mean", "Std")}
    exported = {}
    for canyon_id, values in static.items():
        entry = {key: clean_number(values.get(key)) for key in sorted(keys)}
        exported[canyon_id] = {key: value for key, value in entry.items() if value is not None}
    write_json(output_dir / "canyon_static_features.json", exported, minify=True)
    return exported


def lookup_payload(
    histories: dict[int, list[tuple[int, int]]],
    canyons: dict[int, dict],
    neighbor_table: dict[int, list[tuple[int, float]]],
    cell_aggregates: dict[int, tuple[list[float], list[float]]],
    rain_nearby: dict[int, list[tuple[str, float]]],
) -> dict:
    observations = H.observations_frame(histories, canyons)
    massifs, regions, global_ = H.build_lookups(observations, None)
    canyon_entries = {}
    for canyon_id in sorted(set(histories) | set(neighbor_table) | set(rain_nearby)):
        canyon = canyons.get(canyon_id, {})
        entry = {"regionKey": canyon.get("region") or UNKNOWN, "massifKey": canyon.get("massif") or UNKNOWN}
        for index, (day, rank) in enumerate(histories.get(canyon_id, [])):
            entry[f"h{index}"] = day * 10 + rank
        for neighbor_id, distance in neighbor_table.get(canyon_id, []):
            entry[f"n{neighbor_id}"] = round(distance, 2)
        for station, distance in rain_nearby.get(canyon_id, []):
            entry[f"mf{station}"] = round(distance, 2)
        canyon_entries[str(canyon_id)] = entry
    return {
        "schemaVersion": 3,
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "targetMode": "six_ordinal_cumulative",
        "labels": F.LEVELS,
        "unknownKeys": {"region": UNKNOWN, "massif": UNKNOWN},
        "lookupFeatureNames": [],
        "defaults": {},
        "global": {f"g.{k}": v for k, v in global_.to_lookup().items()},
        "regions": {name: {f"r.{k}": v for k, v in agg.to_lookup().items()} for name, agg in sorted(regions.items())},
        "massifs": {name: {f"s.{k}": v for k, v in agg.to_lookup().items()} for name, agg in sorted(massifs.items())},
        # Monthly (count, level sum) of each canyon's grid cells: neighbours' usual level.
        "cellSeasonal": {str(c): [*counts, *sums] for c, (counts, sums) in sorted(cell_aggregates.items())},
        "canyons": canyon_entries,
    }


def export_model(final_dir: Path, output_dir: Path, sample: pd.DataFrame, model_name: str = "today", file_name: str = "model.trees") -> dict:
    model = CatBoostClassifier()
    model.load_model(str(final_dir / f"model_{model_name}.cbm"))
    matrix = sample[F.FEATURE_NAMES].to_numpy(dtype=np.float64)
    matrix = np.where(np.isnan(matrix), F.MISSING, matrix).astype(np.float32)
    max_diff = T.export(model, F.FEATURE_NAMES, F.LEVELS, output_dir / file_name, matrix)
    return {
        "treeMaxAbsDiff": max_diff,
        "classes": [str(c) for c in model.classes_],
        "importances": model.get_feature_importance().tolist(),
    }


def export_network(final_dir: Path, output_dir: Path, model_name: str, file_name: str) -> dict:
    """Copies the trained network and checks that it reads back (``network.py`` format)."""
    source = final_dir / f"network_{model_name}.mlp"
    network = NN.Network.read(source)
    shutil.copyfile(source, output_dir / file_name)
    if NN.Network.read(output_dir / file_name).widths != network.widths:
        raise SystemExit(f"{file_name}: copy does not read back")
    return {"members": len(network.members), "widths": network.widths, "bytes": (output_dir / file_name).stat().st_size}


RELIABILITY_MIN_REPORTS = 10
# The model of each day ahead, as the server picks it (``model.group_of``).
MODEL_OF_HORIZON = ("today", "horizon", "horizon", "later", "later")
# Horizons of the golden vectors, in turn: every model, today's the most.
GOLDEN_HORIZONS = (0, 0, 1, 0, 3, 2, 0, 4, 1, 0, 3, 2)


def export_reliability(walkforward_dir: Path, output_dir: Path) -> dict:
    """canyon_reliability.json: for each canyon with enough walk-forward test reports, how often
    what the app shows (level, or range when it hesitates) held the reported level, with the
    thresholds of each fold (each fold's model never saw its reports)."""
    walk = json.loads((walkforward_dir / "report.json").read_text())
    oof = pd.read_pickle(walkforward_dir / "oof_today.pkl")
    right = np.zeros(len(oof), dtype=bool)
    for fold, rows in oof.groupby("fold").groups.items():
        index = oof.index.get_indexer(rows)
        probabilities = oof.loc[rows, [f"p{k}" for k in range(6)]].to_numpy()
        low, high = E.shown_range(probabilities, np.array(walk["folds"][fold]["thresholds"]))
        rank = oof.loc[rows, "rank"].to_numpy()
        right[index] = (rank >= low) & (rank <= high)
    oof = oof.assign(right=right)
    years = [F.from_epoch_day(int(day)).year for day in (oof["day"].min(), oof["day"].max())]
    table = oof.groupby("canyonId")["right"].agg(["size", "sum"])
    table = table[table["size"] >= RELIABILITY_MIN_REPORTS]
    payload = {
        "firstYear": years[0],
        "lastYear": years[1],
        "minReports": RELIABILITY_MIN_REPORTS,
        "canyons": {str(int(canyon)): [int(row["size"]), int(row["sum"])] for canyon, row in table.iterrows()},
    }
    write_json(output_dir / "canyon_reliability.json", payload, minify=True)
    return {"canyons": len(payload["canyons"]), "reports": int(table["size"].sum()), "shownRight": round(float(table["sum"].sum() / table["size"].sum()), 4)}


def golden_vectors(
    dataset_dir: Path,
    weather_path: Path,
    targets_path: Path,
    lookups: dict,
    static: dict[str, dict],
    canyons: dict[int, dict],
    histories: dict[int, list[tuple[int, int]]],
    output_path: Path,
    count: int,
    models: dict[str, CatBoostClassifier],
    networks: dict[str, NN.Network],
    thresholds: dict[str, list[float]],
    cells: dict[int, list[tuple[int, int]]] | None = None,
    rain_series: dict | None = None,
    hourly_codes: set[str] | None = None,
    river: tuple[dict, dict, dict] | None = None,
) -> int:
    """``river``: the river gauge links, stations and series of ``RG.load`` (gauged canyons are
    picked too, their gauge flows written with the vector)."""
    base = pd.read_pickle(dataset_dir / "base.pkl")
    store = WeatherStore.load(weather_path)
    targets = {}
    for line in targets_path.read_text().splitlines():
        if line.strip():
            target = json.loads(line)
            for canyon_id in target["canyonIds"]:
                targets[int(canyon_id)] = target["targetId"]
    rng = np.random.default_rng(11)
    snowy = base[base["hSwe"] > 50].sample(min(count // 3, 50), random_state=3)
    gauged = base.iloc[0:0]
    if river is not None and "rgZ" in base:
        gauged = base[base["rgZ"].notna() & (base["hSwe"] <= 50)].sample(min(count // 4, 20), random_state=7)
    others = base.sample(count - len(snowy) - len(gauged), random_state=5)
    picks = pd.concat([snowy, gauged, others])
    vectors = []
    for pick_number, (_, row) in enumerate(picks.iterrows()):
        horizon = GOLDEN_HORIZONS[pick_number % len(GOLDEN_HORIZONS)]
        canyon_id = int(row["canyonId"])
        series = store.get(targets[canyon_id])
        target = F.from_epoch_day(int(row["day"]))
        weather = {}
        first_day = int(row["day"]) - 420
        for day in range(first_day, int(row["day"]) + 1):
            index = day - series.start_day
            if 0 <= index < len(series.precipitation):
                p = series.precipitation[index]
                t = series.temperature[index]
                # punch a few holes to exercise the fill rule
                if rng.random() < 0.01:
                    t = np.nan
                weather[F.from_epoch_day(day)] = (None if np.isnan(p) else float(p), None if np.isnan(t) else float(t))
        canyon = canyons.get(canyon_id, {})
        static_values = static.get(str(canyon_id), {})
        lookup_values = resolve_lookup(lookups, canyon_id, canyon)
        neighbor_list, aggregates = neighbor_inputs(lookups, canyon_id)
        day0 = int(row["day"])
        # The site's day grid: the neighbours' cells and the canyon's own ones.
        recent = [
            (n, d, lv) for n in [canyon_id] + [n for n, _ in neighbor_list] for d, lv in (cells or {}).get(n, [])
            if day0 - 16 <= d <= day0
        ]
        history = histories.get(canyon_id, [])
        if pick_number % 4 == 3:
            # Debit list saved weeks ago on the device: the grid completes it (with_grid_cells).
            history = [(d, r) for d, r in history if d < day0 - 20]
        stations = rain_inputs(lookups, canyon_id)
        rain_values = {}
        for code, _ in stations:
            if rain_series and code in rain_series:
                start, values_rr = rain_series[code]
                by_day = {}
                for d in range(day0 - 32, day0 + 1):
                    index = d - start
                    if 0 <= index < len(values_rr) and not np.isnan(values_rr[index]):
                        by_day[d] = float(values_rr[index])
                rain_values[code] = by_day
        automatic_rain = {
            code: by_day[day0 - horizon - 1]
            for code, by_day in rain_values.items()
            if M.is_automatic(code, hourly_codes or set()) and (day0 - horizon - 1) in by_day
        }
        river_gauge = None
        river_vector = None
        if river is not None and canyon_id in river[0]:
            link = river[0][canyon_id]
            station, gauge_series = river[1][link["code"]], river[2][link["code"]]
            # What the server holds: the gauge on the report days and on the days before today.
            days = {d for d, _ in history[-RG.KNN_REPORTS:]} | set(range(day0 - horizon - 4, day0))
            flows = {d: gauge_series.at(d) for d in sorted(days) if not np.isnan(gauge_series.at(d))}
            asset_link = {"code": link["code"], "kind": link["kind"], "areaKm2": link["areaC"], "gaugeAreaKm2": link["areaG"]}
            river_vector = {"link": asset_link, "station": station.to_json(), "flows": [[d, round(v, 6)] for d, v in flows.items()]}
            # Read back as the server reads river_gauges.json (rounded values).
            river_gauge = (asset_link, RG.Station.from_json(link["code"], river_vector["station"]), {d: v for d, v in river_vector["flows"]})
        values = R.compute_features(
            target, weather, series.latitude, series.longitude, series.elevation,
            static_values, canyon, history, lookup_values,
            canyon_id=canyon_id, neighbor_list=neighbor_list, recent_cells=recent, cell_aggregates=aggregates,
            rain_stations=stations, rain_values=rain_values, horizon=horizon, automatic_rain=automatic_rain,
            river_gauge=river_gauge,
        )
        if values is None:
            continue
        vector = np.array([[F.finalize_value(values.get(name)) for name in F.FEATURE_NAMES]], dtype=np.float32)
        model_name = MODEL_OF_HORIZON[horizon]
        model = models[model_name]
        tau = np.array(thresholds[model_name])
        order = [list(model.classes_).index(level) for level in F.LEVELS]
        probabilities = NN.blend(model.predict_proba(vector)[:, order], networks[model_name].predict_proba(vector))
        vectors.append({
            "horizon": horizon,
            "probabilities": [round(float(p), 6) for p in probabilities[0]],
            "level": int(E.decide(probabilities, tau)[0]),
            "displayScore": round(float(E.display_score(probabilities, tau)[0]), 6),
            "canyonId": canyon_id,
            "targetDate": target.isoformat(),
            "grid": {"latitude": series.latitude, "longitude": series.longitude, "elevation": series.elevation},
            "canyon": {k: canyon.get(k) for k in ("altitudeDepart", "denivele", "longueur", "cascadeMax")},
            "weather": [[d.isoformat(), p, t] for d, (p, t) in sorted(weather.items())],
            "static": static_values,
            "history": [[d, r] for d, r in history],
            "lookup": {k: v for k, v in lookup_values.items() if not ((k[:1] in ("h", "n") and k[1:].isdigit()) or is_rain_station_key(k))},
            "rainStations": [[c, km] for c, km in stations],
            "automaticRain": automatic_rain,
            "rainValues": {c: [[d, rr] for d, rr in sorted(v.items())] for c, v in rain_values.items()},
            "neighbors": [[n, d] for n, d in neighbor_list],
            "cellSeasonal": {str(n): [*a[0], *a[1]] for n, a in aggregates.items()},
            "recentCells": [[n, d, lv] for n, d, lv in recent],
            **({"riverGauge": river_vector} if river_vector is not None else {}),
            "expected": {name: clean_number(values.get(name)) for name in F.FEATURE_NAMES},
        })
    output_path.parent.mkdir(parents=True, exist_ok=True)
    write_json(output_path, {"featureNames": F.FEATURE_NAMES, "missing": F.MISSING, "vectors": vectors}, minify=True)
    return len(vectors)


def report_quality_cases(observations_path: Path, golden_path: Path, sample: int = 400) -> int:
    """Add message-only filter cases (all positives + a sample of high non-descended reports)."""
    candidates = []
    with observations_path.open("r", encoding="utf-8") as handle:
        for line in handle:
            row = json.loads(line)
            rank = F.RANK_BY_LEVEL.get(row.get("niveau"))
            if rank is None or rank < 3 or row.get("isDescended") is not False or not row.get("comment"):
                continue
            candidates.append((rank, row["comment"], is_message_only_high_report(rank, False, row["comment"])))
    rng = np.random.default_rng(17)
    positives = [c for c in candidates if c[2]]
    negatives = [c for c in candidates if not c[2]]
    picked = positives + [negatives[i] for i in rng.choice(len(negatives), size=min(sample, len(negatives)), replace=False)]
    payload = json.loads(golden_path.read_text())
    payload["reportQuality"] = [{"rank": r, "isDescended": False, "comment": c, "expected": e} for r, c, e in picked]
    write_json(golden_path, payload, minify=True)
    return len(picked)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset-dir", default="build/debit-model/dataset")
    parser.add_argument("--final-dir", default="build/debit-model/final")
    parser.add_argument("--walkforward-dir", default="build/debit-model/walkforward")
    parser.add_argument("--later-walkforward-dir", default=None,
                        help="walk-forward of the horizon and later models, when trained apart from today's")
    parser.add_argument("--weather", default="build/debit-model/weather/era5_daily-2026-10-29.npz")
    parser.add_argument("--targets", default="build/debit-pipeline/weather-planning-2026-10-29/weather_targets.jsonl")
    parser.add_argument("--output-dir", default="modele_statistique")
    parser.add_argument("--golden-path", default="modele_statistique/golden_vectors.json")
    parser.add_argument("--golden-count", type=int, default=24)
    parser.add_argument("--history-observations", default="build/debit-pipeline/descente-refresh-2026-10-13/all_debit_observations.jsonl")
    parser.add_argument("--meteofrance-cache", default="build/debit-model/meteofrance-cache/rain_stations_v14e.pkl")
    parser.add_argument("--hourly-stations", default="build/debit-model/meteofrance-cache/hourly_stations.json")
    parser.add_argument("--river-gauge-links", default="build/debit-model/river-gauges/links.json")
    parser.add_argument("--hubeau-series", default="build/debit-model/hubeau/series")
    parser.add_argument("--saih-series", default="build/debit-model/saih/series")
    parser.add_argument("--bafu-series", default="build/debit-model/bafu/series")
    parser.add_argument("--aca-series", default="build/debit-model/aca/series")
    args = parser.parse_args()

    dataset_dir, final_dir, output_dir = Path(args.dataset_dir), Path(args.final_dir), Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)
    for name in OBSOLETE_ASSETS:
        path = output_dir / name
        if path.is_dir():
            shutil.rmtree(path)
        elif path.exists():
            path.unlink()

    canyons = {int(row["id"]): row for row in json.loads(Path("offline-data/full/room-import/canyons.json").read_text())}
    histories = pd.read_pickle(dataset_dir / "canyon_history.pkl")
    summary = json.loads((final_dir / "summary.json").read_text())
    walk = json.loads((Path(args.walkforward_dir) / "report.json").read_text())

    if args.later_walkforward_dir:
        later_walk = json.loads((Path(args.later_walkforward_dir) / "report.json").read_text())
        walk.update({key: later_walk[key] for key in ("pooledHorizonJ1", "pooledLaterJ3") if key in later_walk})
        for name, block in later_walk["folds"].items():
            walk["folds"][name]["horizons"] = block["horizons"]

    model_info = export_model(final_dir, output_dir, pd.read_pickle(final_dir / "sample_rows_today.pkl"), "today", "model.trees")
    horizon_info = export_model(final_dir, output_dir, pd.read_pickle(final_dir / "sample_rows_horizon.pkl"), "horizon", "model_horizon.trees")
    later_info = export_model(final_dir, output_dir, pd.read_pickle(final_dir / "sample_rows_later.pkl"), "later", "model_later.trees")
    network_info = export_network(final_dir, output_dir, "today", "model.mlp")
    horizon_network_info = export_network(final_dir, output_dir, "horizon", "model_horizon.mlp")
    later_network_info = export_network(final_dir, output_dir, "later", "model_later.mlp")
    static = export_static(dataset_dir, output_dir)
    reliability_info = export_reliability(Path(args.walkforward_dir), output_dir)
    points = N.canyon_points(Path("offline-data/full/room-import/geo_points.json"), Path(args.targets))
    neighbor_table = N.neighbor_table(points)
    cells = N.day_cells(N.load_raw_reports([Path(args.history_observations)]))
    rain_cache = pd.read_pickle(args.meteofrance_cache)
    lookups = lookup_payload(histories, canyons, neighbor_table, N.monthly_aggregates(cells), rain_cache["nearby"])
    write_json(output_dir / "runtime_feature_lookups.json", lookups, minify=True)

    sources = {name: "computed" for name in F.TIME_FEATURES}
    sources.update({name: "static" for name in F.STATIC_FEATURES})
    sources.update({name: "weather" for name in F.WEATHER_FEATURES})
    sources.update({name: "lookup" for name in F.HISTORY_FEATURES})
    sources.update({name: "lookup" for name in F.NEIGHBOR_FEATURES})
    sources.update({name: "weather" for name in F.RAIN_FEATURES})
    sources.update({name: "weather" for name in F.AUTO_RAIN_FEATURES})
    sources.update({name: "computed" for name in F.INFO_FEATURES})
    sources.update({name: "riverGauge" for name in F.RIVER_GAUGE_FEATURES + F.RIVER_GAUGE_HISTORY_FEATURES})
    write_json(output_dir / "feature_spec.json", {
        "schemaVersion": 3,
        "labels": F.LEVELS,
        "features": [{"name": name, "source": sources[name], "default": F.MISSING} for name in F.FEATURE_NAMES],
        "staticFeatureNames": F.STATIC_FEATURES,
        "lookupFeatureNames": F.HISTORY_FEATURES,
        "dynamicFeatureNames": F.WEATHER_FEATURES,
    })
    risk, horizon_risk, later_risk = (
        {**summary[name]["riskThresholds"], "balanced": ALERT_THRESHOLD} for name in ("today", "horizon", "later")
    )
    write_json(output_dir / "thresholds.json", {
        "schemaVersion": 5,
        "targetMode": "six_ordinal_cumulative",
        "defaultPolicy": "balanced",
        "policies": {name: {"highThreshold": value} for name, value in risk.items()},
        "cumulativeThresholds": [round(v, 4) for v in summary["today"]["thresholds"]],
        "ordinalCutpoints": {"secFilet": 0.5, "filetCorrect": 1.5, "correctGros": 2.5, "grosTresGros": 3.5, "tresGrosCrue": 4.5},
        # Network averaged with the trees: p = (1 - weight) * p_trees + weight * p_network.
        "network": {"asset": "model.mlp", "weight": NN.WEIGHT},
        # J+1 / J+2 model (model_horizon.trees): same contract, real-time information lagged.
        "horizonModel": {
            "modelAsset": "model_horizon.trees",
            "network": {"asset": "model_horizon.mlp", "weight": NN.WEIGHT},
            "policies": {name: {"highThreshold": value} for name, value in horizon_risk.items()},
            "cumulativeThresholds": [round(v, 4) for v in summary["horizon"]["thresholds"]],
        },
        # J+3 / J+4 model, trained with information three and four days old.
        "laterModel": {
            "modelAsset": "model_later.trees",
            "network": {"asset": "model_later.mlp", "weight": NN.WEIGHT},
            "policies": {name: {"highThreshold": value} for name, value in later_risk.items()},
            "cumulativeThresholds": [round(v, 4) for v in summary["later"]["thresholds"]],
        },
    })
    importances = sorted(zip(F.FEATURE_NAMES, model_info["importances"]), key=lambda item: -item[1])
    pooled = walk.get("pooled", {})
    write_json(output_dir / "metrics.json", {
        "schemaVersion": 3,
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "model": "catboost_mlp_hydro_ordinal_v3",
        "targetMode": "six_ordinal_cumulative",
        "labels": F.LEVELS,
        "featureCount": len(F.FEATURE_NAMES),
        "features": F.FEATURE_NAMES,
        "trainRowCount": summary["rowCount"],
        "calibrationRowCount": 0,
        "testRowCount": int(pooled.get("model", {}).get("n", 0)),
        "trainingPeriod": {"first": summary["firstDay"], "last": summary["lastDay"]},
        "iterations": {"today": summary["today"]["iterations"], "horizon": summary["horizon"]["iterations"], "later": summary["later"]["iterations"]},
        "weatherSources": {"history": "Open-Meteo archive, models=era5", "recentAndForecast": "Open-Meteo forecast, models=ecmwf_ifs025"},
        "decision": {
            "today": {"cumulativeThresholds": summary["today"]["thresholds"], "riskThresholds": risk},
            "horizon": {"cumulativeThresholds": summary["horizon"]["thresholds"], "riskThresholds": horizon_risk},
            "later": {"cumulativeThresholds": summary["later"]["thresholds"], "riskThresholds": later_risk},
        },
        "realtimeSources": {
            "neighbourReports": "descente-canyon.com 'derniers débits' day grid, canyons within 30 km",
            "rainGauges": "Météo-France daily climatological network + MeteoSwiss SwissMetNet/precipitation networks, within 25 km",
            "riverGauges": "Hub'Eau daily discharge (QmnJ) of a gauge on the canyon's own stream (OpenStreetMap waterways), French canyons",
        },
        "walkForward": {
            "pooled": pooled,
            "pooledHorizonJ1": walk.get("pooledHorizonJ1", {}),
            "pooledLaterJ3": walk.get("pooledLaterJ3", {}),
            "folds": {name: {key: block[key] for key in ("model", "persistence", "seasonalClimatology", "segments", "seasons", "calibrationHigh", "horizons", "coldCanyon") if key in block} for name, block in walk["folds"].items()},
        },
        "topFeatureImportances": [{"feature": name, "importance": round(value, 4)} for name, value in importances[:30]],
        "runtimeLookupMetadata": {
            "regionCount": len(lookups["regions"]),
            "massifCount": len(lookups["massifs"]),
            "canyonCount": len(lookups["canyons"]),
        },
        "files": {"model": "model.trees", "horizonModel": "model_horizon.trees", "network": "model.mlp", "horizonNetwork": "model_horizon.mlp", "laterModel": "model_later.trees", "laterNetwork": "model_later.mlp", "featureSpec": "feature_spec.json", "canyonStaticFeatures": "canyon_static_features.json", "runtimeLookups": "runtime_feature_lookups.json", "thresholds": "thresholds.json", "reliability": "canyon_reliability.json"},
        "treeModel": {"format": "DCOT v1 (scripts/debit_model/tree_model.py)", "maxAbsDiffVsCatBoost": float(f"{max(info['treeMaxAbsDiff'] for info in (model_info, horizon_info, later_info)):.3g}")},
        "networkModel": {
            "format": "DCMN v1 (scripts/debit_model/network.py)",
            "weight": NN.WEIGHT,
            "today": network_info,
            "horizon": horizon_network_info,
            "later": later_network_info,
            "maxAbsDiffVsTorch": float(f"{max(summary[name]['network']['maxDiffVsTorch'] for name in ('today', 'horizon', 'later')):.3g}"),
        },
    })
    models, networks = {}, {}
    for name in ("today", "horizon", "later"):
        models[name] = CatBoostClassifier()
        models[name].load_model(str(final_dir / f"model_{name}.cbm"))
        networks[name] = NN.Network.read(final_dir / f"network_{name}.mlp")
    golden = golden_vectors(
        dataset_dir, Path(args.weather), Path(args.targets), lookups, static, canyons, histories,
        Path(args.golden_path), args.golden_count, models, networks,
        {name: summary[name]["thresholds"] for name in models}, cells, rain_cache["series"],
        {code for codes in json.loads(Path(args.hourly_stations).read_text()).values() for code in codes},
        RG.load(Path(args.river_gauge_links), {"hubeau": Path(args.hubeau_series), "saih": Path(args.saih_series),
                                                "bafu": Path(args.bafu_series), "aca": Path(args.aca_series),
                                                **RG.extra_series_dirs()}) if Path(args.river_gauge_links).exists() else None,
    )
    quality = report_quality_cases(Path(args.history_observations), Path(args.golden_path))
    print(json.dumps({"treeModel": max(info["treeMaxAbsDiff"] for info in (model_info, horizon_info, later_info)), "network": [network_info, horizon_network_info, later_network_info], "reliability": reliability_info, "goldenVectors": golden, "reportQualityCases": quality}, indent=1))


if __name__ == "__main__":
    main()
