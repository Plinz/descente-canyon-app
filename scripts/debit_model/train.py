"""Walk-forward evaluation and final training of the debit models.

Each model is a CatBoost classifier averaged with a small neural network (``network.py``) trained on
the same rows. Three models share the feature contract:

* ``today`` (J0): every real-time source is known up to J-1;
* ``horizon`` (J+1, J+2): reports (the canyon's own and its neighbours') and gauges are only known
  up to today - 1, i.e. lagged by the horizon (``infoLagDays``); trained on rows whose real-time
  and history features are lagged by 1 or 2 days;
* ``later`` (J+3, J+4): the same with 3 or 4 days, on half of the rows with the reports of one day
  more: the server also reads those posted today (``runtime_reference.report_lag``).

Walk-forward: for each test period, the models only know observations dated before the period
(canyon history, massif/region priors and training rows), exactly like the app on the first day of
that period. Decision thresholds are tuned on the last training year (validation), never on test.

Usage:
  python train.py walkforward --dataset-dir build/debit-model/dataset --output-dir build/debit-model/walkforward
  python train.py final --dataset-dir build/debit-model/dataset --walkforward-dir build/debit-model/walkforward --output-dir build/debit-model/final

``--models horizon,later`` runs only some of the models (``final``: added to those of the output directory).
"""
from __future__ import annotations

import argparse
import json
import time
from datetime import date
from pathlib import Path

import numpy as np
import pandas as pd
from catboost import CatBoostClassifier, Pool

import evaluation as E
import features as F
import history as H
import network as N

FOLDS = [
    ("2023", "2023-01-01", "2024-01-01"),
    ("2024", "2024-01-01", "2025-01-01"),
    ("2025-2026", "2025-01-01", "2026-11-01"),
]
MODELS = ("today", "horizon", "later")
MODEL_LAGS = {"horizon": (1, 2), "later": (3, 4)}
# Rows of the ``later`` training that know the reports of one day more.
EVENING_FRACTION = 0.5
# Reports posted the very day of the descent (posting dates of the site): what the evening knows of today's.
SAME_DAY_POSTED = 0.72
VALIDATION_DAYS = 365
COLD_AUGMENT_FRACTION = 0.12  # share of training rows duplicated as "cold canyon" rows
AUTO_HIDDEN_FRACTION = 0.2  # training rows without yesterday's automatic gauges (app used before 05:44 UTC)
PARAMS = dict(
    loss_function="MultiClass",
    depth=7,
    learning_rate=0.08,
    l2_leaf_reg=5.0,
    iterations=3000,
    border_count=128,
    random_strength=1.0,
    thread_count=8,
    random_seed=7,
    verbose=200,
    class_names=F.LEVELS,
    train_dir="build/debit-model/catboost_info",
)


def day(iso: str) -> int:
    return F.to_epoch_day(date.fromisoformat(iso))


def load(dataset_dir: Path):
    base = pd.read_pickle(dataset_dir / "base.pkl")
    histories = pd.read_pickle(dataset_dir / "canyon_history.pkl")
    canyons = {int(row["id"]): row for row in json.loads(Path("offline-data/full/room-import/canyons.json").read_text())}
    observations = H.observations_frame(histories, canyons)
    return base, histories, observations


def load_lagged(dataset_dir: Path) -> dict[int, pd.DataFrame]:
    """Real-time and since-last-report features as known 1 to 4 days earlier, indexed by observationId."""
    lags = sorted(lag for of_model in MODEL_LAGS.values() for lag in of_model)
    return {lag: pd.read_pickle(dataset_dir / f"realtime_lag{lag}.pkl").set_index("observationId") for lag in lags}


# What the reports give, apart from what is measured (gauges): the reports of today are read in the evening.
REPORT_COLUMNS = F.NEIGHBOR_FEATURES + F.SINCE_LAST_FEATURES
MEASURE_COLUMNS = [name for name in F.REALTIME_FEATURES if name not in F.NEIGHBOR_FEATURES] + F.INFO_FEATURES


def with_lag(frame: pd.DataFrame, lagged: dict[int, pd.DataFrame], lags: np.ndarray, histories, observations, cutoff: int | None,
             report_lags: np.ndarray | None = None) -> pd.DataFrame:
    """Copy of ``frame`` (history columns included) with what is known ``lags`` days earlier
    (0 = as is): real-time features, the canyon's own reports and what is measured since the last
    one. ``report_lags``: the reports (own and neighbours') known until another day than the gauges.
    ``cutoff``: the fold cutoff of the massif/region priors, as in ``with_history``."""
    report_lags = lags if report_lags is None else report_lags
    output = frame.copy()
    ids = output["observationId"].to_numpy()
    for columns, row_lags in ((MEASURE_COLUMNS, lags), (REPORT_COLUMNS, report_lags)):
        for lag in lagged:
            mask = row_lags == lag
            if mask.any():
                output.loc[output.index[mask], columns] = lagged[lag].loc[ids[mask], columns].to_numpy()
    behind = report_lags > 0
    if behind.any():
        history = H.add_history(output[behind], histories, observations, cutoff, report_lags[behind])
        columns = F.HISTORY_FEATURES + [H.MASSIF_FRAC_LOW]
        output.loc[output.index[behind], columns] = history[columns].to_numpy()
    return output


def random_lags(frame: pd.DataFrame, seed: int, choices: tuple[int, ...] = MODEL_LAGS["horizon"]) -> np.ndarray:
    return np.random.default_rng(seed).choice(list(choices), size=len(frame))


def evening_lags(lags: np.ndarray, seed: int, fraction: float) -> np.ndarray:
    """``lags`` with one day more of reports on a ``fraction`` of the rows."""
    return lags - (np.random.default_rng(seed).random(len(lags)) < fraction)


def lagged_rows(model_name: str, frame: pd.DataFrame, seed: int, lagged, histories, observations, cutoff: int | None) -> pd.DataFrame:
    """The training (or validation) rows of the ``horizon`` or ``later`` model."""
    lags = random_lags(frame, seed, MODEL_LAGS[model_name])
    report_lags = evening_lags(lags, seed + 100, EVENING_FRACTION) if model_name == "later" else None
    return with_lag(frame, lagged, lags, histories, observations, cutoff, report_lags)


def with_history(base, histories, observations, cutoff: int | None):
    return H.add_history(base, histories, observations, cutoff)


def matrix(frame: pd.DataFrame) -> np.ndarray:
    values = frame[F.FEATURE_NAMES].to_numpy(dtype=np.float64)
    return np.where(np.isnan(values), F.MISSING, values).astype(np.float32)


def labels(frame: pd.DataFrame) -> np.ndarray:
    return frame["rank"].to_numpy(dtype=np.int64)


def predict(model: CatBoostClassifier, frame: pd.DataFrame) -> np.ndarray:
    probabilities = model.predict_proba(matrix(frame))
    order = [list(model.classes_).index(level) for level in F.LEVELS]
    return probabilities[:, order]


def baselines(frame: pd.DataFrame) -> dict[str, np.ndarray]:
    last = frame["histLastRank"].to_numpy()
    since = frame["histDaysSinceLast"].to_numpy()
    season = np.clip(np.rint(frame["histSeasonMeanRank"].to_numpy()), 0, 5).astype(np.int64)
    persistence = np.where(last >= 0, last, season).astype(np.int64)
    recent = np.where((last >= 0) & (since <= 14), last, season).astype(np.int64)
    return {"persistence": persistence, "recentPersistenceElseSeason": recent, "seasonalClimatology": season}


def segment(frame: pd.DataFrame) -> np.ndarray:
    since = frame["histDaysSinceLast"].to_numpy()
    return np.select(
        [since < 0, since <= 7, since <= 30, since <= 365],
        ["noHistory", "last0-7d", "last8-30d", "last31-365d"],
        default="last>365d",
    )


# Highest threshold of P(GROS or more) served from J+1 on. The cost the thresholds minimise is almost
# flat around it, and the tuner can drift up for a gain of nothing while missing high flows (v14: 0.33
# against 0.29, cost 0.3769 against 0.3781, high flows found 61.1 % against 64.7 %): kept at v13's value.
MAX_HORIZON_HIGH_THRESHOLD = 0.29


def report_block(y, probabilities, thresholds, frame) -> dict:
    pred = E.decide(probabilities, thresholds)
    block = {"model": {**E.level_metrics(y, pred), **E.probabilistic_metrics(y, probabilities)}}
    for name, levels in baselines(frame).items():
        block[name] = {**E.level_metrics(y, levels), **E.probabilistic_metrics(y, np.clip(E.onehot_probabilities(levels), 0.01, 1) / np.clip(E.onehot_probabilities(levels), 0.01, 1).sum(axis=1, keepdims=True))}
    segments = segment(frame)
    block["segments"] = {}
    for name in sorted(set(segments)):
        mask = segments == name
        persistence = baselines(frame[mask])["persistence"]
        block["segments"][name] = {
            "model": E.level_metrics(y[mask], pred[mask]),
            "persistence": E.level_metrics(y[mask], persistence),
        }
    months = np.array([F.from_epoch_day(d).month for d in frame["day"]])
    block["seasons"] = {}
    for name, members in (("winter", (12, 1, 2)), ("spring", (3, 4, 5)), ("summer", (6, 7, 8)), ("autumn", (9, 10, 11))):
        mask = np.isin(months, members)
        if mask.sum():
            block["seasons"][name] = E.level_metrics(y[mask], pred[mask])
    block["calibrationHigh"] = E.calibration_table(y, probabilities)
    block["confusion"] = pd.crosstab(pd.Series(y, name="true"), pd.Series(pred, name="pred")).to_dict()
    return block


def augment(train: pd.DataFrame, seed: int = 13) -> pd.DataFrame:
    """Hide yesterday's automatic gauges on a share of rows (the Météo-France hourly file is published
    at 05:44 UTC), then add cold-canyon copies so the model also serves canyons without reports nor
    climatology."""
    train = train.copy()
    hide = np.random.default_rng(seed + 40).random(len(train)) < AUTO_HIDDEN_FRACTION
    columns = [name for name in F.AUTO_RAIN_FEATURES if name != "mfAutoCount"]
    train.loc[train.index[hide], columns] = np.nan
    train.loc[train.index[hide], "mfAutoCount"] = 0.0
    sample = train.sample(frac=COLD_AUGMENT_FRACTION, random_state=seed)
    return pd.concat([train, H.cold_canyon(sample)], ignore_index=True)


def fit(train: pd.DataFrame, validation: pd.DataFrame | None, iterations: int | None = None) -> CatBoostClassifier:
    train = augment(train)
    params = dict(PARAMS)
    if iterations is not None:
        params["iterations"] = iterations
    model = CatBoostClassifier(**params)
    train_pool = Pool(matrix(train), [F.LEVELS[r] for r in labels(train)], feature_names=F.FEATURE_NAMES)
    if validation is not None:
        validation_pool = Pool(matrix(validation), [F.LEVELS[r] for r in labels(validation)], feature_names=F.FEATURE_NAMES)
        model.fit(train_pool, eval_set=validation_pool, early_stopping_rounds=150, use_best_model=True)
    else:
        model.fit(train_pool)
    return model


def fit_network(train: pd.DataFrame) -> N.Network:
    """Network averaged with CatBoost, trained on the same augmented rows."""
    rows = augment(train)
    return N.train(matrix(rows), labels(rows), log=lambda line: print(line, flush=True))


def predict_both(model: CatBoostClassifier, network: N.Network, frame: pd.DataFrame) -> tuple[np.ndarray, np.ndarray]:
    """(CatBoost alone, CatBoost averaged with the network) probabilities."""
    trees = predict(model, frame)
    return trees, N.blend(trees, network.predict_proba(matrix(frame)))


def trees_only(y_validation, validation_trees, y_test, test_trees) -> dict:
    """Metrics of CatBoost alone (its own thresholds), to follow what the network adds."""
    thresholds = E.tune_thresholds(y_validation, validation_trees)
    return {**E.level_metrics(y_test, E.decide(test_trees, thresholds)), **E.probabilistic_metrics(y_test, test_trees)}


def oof_frame(probabilities: np.ndarray, test: pd.DataFrame, name: str, trees: np.ndarray | None = None) -> pd.DataFrame:
    frame = pd.DataFrame(probabilities, columns=[f"p{k}" for k in range(6)])
    if trees is not None:
        for k in range(6):
            frame[f"t{k}"] = trees[:, k]
    frame["rank"] = labels(test)
    frame["fold"] = name
    frame["day"] = test["day"].to_numpy()
    frame["canyonId"] = test["canyonId"].to_numpy()
    frame["segment"] = segment(test)
    for baseline_name, levels in baselines(test).items():
        frame[baseline_name] = levels
    return frame


def today_block(train, validation, test) -> tuple[dict, pd.DataFrame, tuple]:
    """Report block and out-of-fold predictions of the J0 model of a fold, with (model, network, thresholds)."""
    model = fit(train, validation)
    network = fit_network(train)
    validation_trees, validation_probabilities = predict_both(model, network, validation)
    thresholds = E.tune_thresholds(labels(validation), validation_probabilities)
    risk = E.risk_thresholds(labels(validation), validation_probabilities)
    test_trees, test_probabilities = predict_both(model, network, test)
    block = report_block(labels(test), test_probabilities, thresholds, test)
    block["treesOnly"] = trees_only(labels(validation), validation_trees, labels(test), test_trees)
    cold_test = H.cold_canyon(test)
    _, cold_probabilities = predict_both(model, network, cold_test)
    cold_y = labels(cold_test)
    block["coldCanyon"] = {
        "model": {**E.level_metrics(cold_y, E.decide(cold_probabilities, thresholds)), **E.probabilistic_metrics(cold_y, cold_probabilities)},
        "massifSeasonalClimatology": E.level_metrics(cold_y, np.clip(np.rint(cold_test["histSeasonMeanRank"].to_numpy()), 0, 5).astype(np.int64)),
    }
    auto_missing = test.copy()
    auto_missing[[n for n in F.AUTO_RAIN_FEATURES if n != "mfAutoCount"]] = np.nan
    auto_missing["mfAutoCount"] = 0.0
    _, missing_probabilities = predict_both(model, network, auto_missing)
    block["autoMissing"] = {**E.level_metrics(labels(test), E.decide(missing_probabilities, thresholds)), **E.probabilistic_metrics(labels(test), missing_probabilities)}
    block["thresholds"] = thresholds.tolist()
    block["riskThresholds"] = risk
    block["bestIteration"] = int(model.get_best_iteration())
    importances = model.get_feature_importance()
    block["topFeatures"] = sorted(zip(F.FEATURE_NAMES, importances.tolist()), key=lambda item: -item[1])[:30]
    return block, oof_frame(test_probabilities, test, "", test_trees), (model, network, thresholds)


def lagged_block(model_name: str, train, validation, test, lagged, histories, observations, cutoff: int, today: tuple | None) -> tuple[dict, dict, pd.DataFrame]:
    """``horizon`` or ``later`` model of a fold: its thresholds, its metrics by horizon (``J+1/horizonModel``...;
    ``/evening``: today's reports read too) and the out-of-fold predictions of its first horizon."""
    model_train = lagged_rows(model_name, train, 41, lagged, histories, observations, cutoff)
    model_validation = lagged_rows(model_name, validation, 43, lagged, histories, observations, cutoff)
    model = fit(model_train, model_validation)
    network = fit_network(model_train)
    validation_trees, validation_probabilities = predict_both(model, network, model_validation)
    thresholds = E.tune_thresholds(labels(model_validation), validation_probabilities)
    settings = {
        "thresholds": thresholds.tolist(),
        "riskThresholds": E.risk_thresholds(labels(model_validation), validation_probabilities),
        "bestIteration": int(model.get_best_iteration()),
    }
    y = labels(test)
    # The canyon was reported the day before the estimate is made for J+1: what the evening changes most.
    own = test["histDaysSinceLast"].to_numpy() == 1
    horizons, first = {}, None
    for horizon in MODEL_LAGS[model_name]:
        lags = np.full(len(test), horizon)
        horizon_test = with_lag(test, lagged, lags, histories, observations, cutoff)
        trees, probabilities = predict_both(model, network, horizon_test)

        def metrics(p, tau=thresholds):
            return {**E.level_metrics(y, E.decide(p, tau)), **E.probabilistic_metrics(y, p)}

        horizons[f"J+{horizon}/{model_name}Model"] = metrics(probabilities)
        horizons[f"J+{horizon}/{model_name}TreesOnly"] = trees_only(labels(model_validation), validation_trees, y, trees)
        persistence = baselines(horizon_test)["persistence"]
        horizons[f"J+{horizon}/persistence"] = E.level_metrics(y, persistence)
        if today is not None:
            horizons[f"J+{horizon}/todayModel"] = metrics(predict_both(today[0], today[1], horizon_test)[1], today[2])
        for share, name in ((SAME_DAY_POSTED, "evening"), (1.0, "eveningAll")):
            evening_test = with_lag(test, lagged, lags, histories, observations, cutoff, evening_lags(lags, 45, share))
            evening = predict_both(model, network, evening_test)[1]
            horizons[f"J+{horizon}/{model_name}Model/{name}"] = metrics(evening)
            if horizon == 1:
                horizons[f"J+1/{model_name}Model/{name}/reportedToday"] = {
                    "n": int(own.sum()),
                    "before": E.level_metrics(y[own], E.decide(probabilities[own], thresholds)),
                    "after": E.level_metrics(y[own], E.decide(evening[own], thresholds)),
                }
        if first is None:
            # Baselines and segments from what is known at that horizon too (persistence of the lagged history).
            first = oof_frame(probabilities, horizon_test, "", trees)
    return settings, horizons, first


def walkforward(args) -> None:
    output_dir = Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)
    base, histories, observations = load(Path(args.dataset_dir))
    lagged = load_lagged(Path(args.dataset_dir))
    report = {
        "models": args.models,
        "folds": {},
        "params": {k: v for k, v in PARAMS.items() if k != "class_names"},
        "network": {"hidden": list(N.HIDDEN), "epochs": N.EPOCHS, "members": len(N.SEEDS), "weight": N.WEIGHT},
    }
    oof: dict[str, list[pd.DataFrame]] = {name: [] for name in args.models}
    for name, start, end in FOLDS:
        started = time.time()
        cutoff = day(start)
        data = with_history(base, histories, observations, cutoff)
        train_all = data[data["day"] < cutoff]
        test = data[(data["day"] >= cutoff) & (data["day"] < day(end))]
        validation_start = cutoff - VALIDATION_DAYS
        train = train_all[train_all["day"] < validation_start]
        validation = train_all[train_all["day"] >= validation_start]
        print(f"fold {name}: train={len(train)} validation={len(validation)} test={len(test)}", flush=True)
        block, today = {}, None
        if "today" in args.models:
            block, predictions, today = today_block(train, validation, test)
            oof["today"].append(predictions.assign(fold=name))
        block["horizons"] = {}
        for model_name in MODEL_LAGS:
            if model_name in args.models:
                settings, horizons, predictions = lagged_block(model_name, train, validation, test, lagged, histories, observations, cutoff, today)
                block[f"{model_name}Model"] = settings
                block["horizons"].update(horizons)
                oof[model_name].append(predictions.assign(fold=name))
        block["seconds"] = round(time.time() - started)
        report["folds"][name] = block
        print(json.dumps({"fold": name, **{key: block[key] for key in ("model", "persistence", "horizons") if key in block}}, indent=1), flush=True)
        (output_dir / "report.json").write_text(json.dumps(report, indent=1, default=str))

    pooled = {}
    for model_name, frames in oof.items():
        frame = pd.concat(frames, ignore_index=True)
        frame.to_pickle(output_dir / f"oof_{model_name}.pkl")
        probabilities = frame[[f"p{k}" for k in range(6)]].to_numpy()
        y = frame["rank"].to_numpy()
        fold_thresholds = [(report["folds"][n] if model_name == "today" else report["folds"][n][f"{model_name}Model"])["thresholds"] for n, _, _ in FOLDS]
        thresholds = np.mean(fold_thresholds, axis=0)
        pooled[model_name] = {
            "thresholds": thresholds.tolist(),
            "model": {**E.level_metrics(y, E.decide(probabilities, thresholds)), **E.probabilistic_metrics(y, probabilities)},
            "treesOnly": E.probabilistic_metrics(y, frame[[f"t{k}" for k in range(6)]].to_numpy()),
            "persistence": E.level_metrics(y, frame["persistence"].to_numpy()),
            "recentPersistenceElseSeason": E.level_metrics(y, frame["recentPersistenceElseSeason"].to_numpy()),
            "seasonalClimatology": E.level_metrics(y, frame["seasonalClimatology"].to_numpy()),
        }
    for model_name, key in (("today", "pooled"), ("horizon", "pooledHorizonJ1"), ("later", "pooledLaterJ3")):
        if model_name in pooled:
            report[key] = pooled[model_name]
    (output_dir / "report.json").write_text(json.dumps(report, indent=1, default=str))
    print(json.dumps(pooled, indent=1))


def final(args) -> None:
    output_dir = Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)
    walk = json.loads((Path(args.walkforward_dir) / "report.json").read_text())
    base, histories, observations = load(Path(args.dataset_dir))
    lagged = load_lagged(Path(args.dataset_dir))
    data = with_history(base, histories, observations, None)
    summary_path = output_dir / "summary.json"
    # The models already there are kept (--models).
    summary = json.loads(summary_path.read_text()) if summary_path.exists() and set(args.models) != set(MODELS) else {}
    summary.update({"rowCount": int(len(data)), "firstDay": str(F.from_epoch_day(int(data["day"].min()))), "lastDay": str(F.from_epoch_day(int(data["day"].max())))})
    for model_name in args.models:
        rows = data if model_name == "today" else lagged_rows(model_name, data, 47, lagged, histories, observations, None)
        best_iterations = [(b if model_name == "today" else b[f"{model_name}Model"])["bestIteration"] for b in walk["folds"].values()]
        iterations = int(np.mean(best_iterations) * 1.15) + 1
        print(f"final {model_name} fit on {len(rows)} rows, {iterations} iterations", flush=True)
        model = fit(rows, None, iterations=iterations)
        model.save_model(str(output_dir / f"model_{model_name}.cbm"))
        network = fit_network(rows)
        network.write(output_dir / f"network_{model_name}.mlp")
        # Decision thresholds from honest out-of-fold predictions (models that never saw those rows).
        oof = pd.read_pickle(Path(args.walkforward_dir) / f"oof_{model_name}.pkl")
        probabilities = oof[[f"p{k}" for k in range(6)]].to_numpy()
        y = oof["rank"].to_numpy()
        thresholds = E.tune_thresholds(y, probabilities)
        if model_name in MODEL_LAGS:
            thresholds[E.HIGH_RANK - 1] = min(thresholds[E.HIGH_RANK - 1], MAX_HORIZON_HIGH_THRESHOLD)
        importances = model.get_feature_importance()
        summary[model_name] = {
            "iterations": iterations,
            "network": {"members": len(network.members), "widths": network.widths, "weight": N.WEIGHT, "maxDiffVsTorch": network.max_diff_vs_torch},
            "thresholds": thresholds.tolist(),
            "riskThresholds": E.risk_thresholds(y, probabilities),
            "oofWithFinalThresholds": E.level_metrics(y, E.decide(probabilities, thresholds)),
            "topFeatures": sorted(zip(F.FEATURE_NAMES, importances.tolist()), key=lambda item: -item[1])[:40],
        }
        rows[["observationId", "canyonId", "day", "rank"] + F.FEATURE_NAMES].head(2000).to_pickle(output_dir / f"sample_rows_{model_name}.pkl")
    summary_path.write_text(json.dumps(summary, indent=1))
    print(json.dumps({k: (v if not isinstance(v, dict) else {kk: vv for kk, vv in v.items() if kk != "topFeatures"}) for k, v in summary.items()}, indent=1))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=["walkforward", "final"])
    parser.add_argument("--dataset-dir", default="build/debit-model/dataset")
    parser.add_argument("--walkforward-dir", default="build/debit-model/walkforward")
    parser.add_argument("--output-dir", required=True)
    parser.add_argument("--models", default=",".join(MODELS), help="comma-separated, among " + ", ".join(MODELS))
    args = parser.parse_args()
    args.models = [name for name in MODELS if name in {part.strip() for part in args.models.split(",")}]
    if args.mode == "walkforward":
        walkforward(args)
    else:
        final(args)


if __name__ == "__main__":
    main()
