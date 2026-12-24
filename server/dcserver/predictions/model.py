"""The debit model, run on the server: the only place where the estimates are computed.

Everything comes from the app repository: the feature path (scripts/debit_model/runtime_reference.py,
checked against the exported models by modele_statistique/golden_vectors.json), the model files and
the lookups (modele_statistique/). A model retrained and pushed to the repository is used at the next
run, without an app release.
"""
from __future__ import annotations

import hashlib
import json
import sys
from dataclasses import dataclass, field
from datetime import date, timedelta
from pathlib import Path
from typing import Any

import numpy as np

DEBIT_MODEL_DIR = Path("scripts/debit_model")
ASSETS_DIR = Path("modele_statistique")
HIGH_RANK = 3
LOW_RANK = 1
HORIZONS = (0, 1, 2, 3, 4)
# Days beyond this one are published apart (job.entry_of).
NEAR_HORIZON = 2

# Fields of the J0 feature values the app shows in "Sur quoi repose l'estimation" (ServerPredictionStore.basisOf).
BASIS_FEATURES = (
    "histDaysSinceLast",
    "histLastRank",
    "histCount30d",
    "nb7Count",
    "nb7MeanAnom",
    "wPrecip3d",
    "wPrecipDay0",
    "mfCount",
    "mfAutoRain1",
    "hSwe",
    "hMelt7d",
)


@dataclass
class CanyonInputs:
    """Everything the feature path reads for one canyon."""

    canyon_id: int
    canyon: dict[str, Any]
    weather: dict[date, tuple[float | None, float | None]]
    grid_latitude: float | None
    grid_longitude: float | None
    grid_elevation: float | None
    static: dict[str, float]
    lookup: dict[str, float]
    history: list[tuple[int, int]]
    neighbors: list[tuple[int, float]] = field(default_factory=list)
    cell_aggregates: dict[int, tuple[list[float], list[float]]] = field(default_factory=dict)
    recent_cells: list[tuple[int, int, int]] = field(default_factory=list)
    rain_stations: list[tuple[str, float]] = field(default_factory=list)
    rain_values: dict[str, dict[int, float]] = field(default_factory=dict)
    automatic_rain: dict[str, float] = field(default_factory=dict)
    # Gauge on the canyon's stream: (link of river_gauges.json, river_gauges.Station, log flow by epoch day).
    river_gauge: tuple | None = None


@dataclass
class DayEstimate:
    date: date
    horizon: int
    probabilities: list[float]  # SEC..CRUE
    rank: int
    score: float
    high_probability: float
    high_threshold: float
    level: str  # LOW / MEDIUM / HIGH


@dataclass
class FeatureRow:
    """The feature values of one canyon and target day, shared by every model run on them."""

    item: int  # index of the canyon in the items estimated together
    horizon: int
    target: date
    values: dict[str, Any]


def group_of(horizon: int) -> int:
    """The model of a horizon: 0 today, 1 for J+1 and J+2, 2 beyond."""
    return 0 if horizon == 0 else 1 if horizon <= NEAR_HORIZON else 2


class ModelRunner:
    """Loads the repository's model once and estimates any number of canyons.

    [models_dir] holds the model files, thresholds.json and, optionally, feature_spec.json (the
    published model: modele_statistique/; a shadow model: its own folder). The lookups and the
    static features always come from modele_statistique/; [share] reuses those of a runner already
    loaded."""

    def __init__(self, repo: Path, models_dir: Path | None = None, share: ModelRunner | None = None) -> None:
        module_dir = str((repo / DEBIT_MODEL_DIR).resolve())
        if module_dir not in sys.path:
            sys.path.insert(0, module_dir)
        import evaluation
        import features
        import label_quality
        import network
        import runtime_inputs
        import runtime_reference
        import tree_model

        self.F, self.R, self.E, self.RI, self.LQ = features, runtime_reference, evaluation, runtime_inputs, label_quality
        assets = repo / ASSETS_DIR
        models_dir = models_dir or assets
        spec_path = models_dir / "feature_spec.json"
        spec = json.loads((spec_path if spec_path.exists() else assets / "feature_spec.json").read_text(encoding="utf-8"))
        self.feature_names = [feature["name"] for feature in spec["features"]]
        thresholds = json.loads((models_dir / "thresholds.json").read_text(encoding="utf-8"))
        self.policy = thresholds["defaultPolicy"]
        self.ordinal_cutpoints = list(thresholds.get("ordinalCutpoints", {}).values())
        horizon = thresholds["horizonModel"]
        self.models = {
            0: self._load(models_dir, tree_model, network, "model.trees", thresholds.get("network")),
        }
        self.cumulative = {0: np.array(thresholds["cumulativeThresholds"])}
        self.high_threshold = {0: thresholds["policies"][self.policy]["highThreshold"]}
        # J+1 and J+2, then J+3 and J+4 (a model without this last one stops at J+2).
        for group, entry in enumerate((horizon, thresholds.get("laterModel")), start=1):
            if entry is not None:
                self.models[group] = self._load(models_dir, tree_model, network, entry["modelAsset"], entry.get("network"))
                self.cumulative[group] = np.array(entry["cumulativeThresholds"])
                self.high_threshold[group] = entry["policies"][self.policy]["highThreshold"]
        self.horizons = tuple(h for h in HORIZONS if group_of(h) in self.models)
        if share is not None:
            self.static, self.lookups = share.static, share.lookups
        else:
            self.static = json.loads((assets / "canyon_static_features.json").read_text(encoding="utf-8"))
            self.lookups = json.loads((assets / "runtime_feature_lookups.json").read_text(encoding="utf-8"))
        serving = assets / "serving_rain_gauges.json"
        found = json.loads(serving.read_text(encoding="utf-8"))["canyons"] if serving.exists() else {}
        self.serving_gauges = {int(canyon): [(code, km) for code, km in gauges] for canyon, gauges in found.items()}
        digest = hashlib.sha256()
        for name in sorted(p.name for p in models_dir.iterdir() if p.suffix in {".trees", ".mlp"} or p.name == "thresholds.json"):
            digest.update((models_dir / name).read_bytes())
        self.version = digest.hexdigest()[:12]

    @staticmethod
    def _load(assets: Path, tree_model, network, trees_name: str, network_entry: dict | None):
        trees = tree_model.read(assets / trees_name)
        net = network.Network.read(assets / network_entry["asset"]) if network_entry else None
        weight = network_entry.get("weight", 0.5) if network_entry else None
        return trees, net, weight, network

    # Inputs read from the lookups (EmbeddedDebitRuntimeLookupStore twins)

    def static_values(self, canyon_id: int) -> dict[str, float]:
        return self.static.get(str(canyon_id), {})

    def lookup_values(self, canyon_id: int, canyon: dict) -> dict[str, float]:
        return self.RI.resolve_lookup(self.lookups, canyon_id, canyon)

    def lookup_source(self, canyon_id: int, canyon: dict) -> str:
        if str(canyon_id) in self.lookups["canyons"]:
            return "CANYON"
        if canyon.get("massif") and canyon["massif"] in self.lookups["massifs"]:
            return "MASSIF"
        if canyon.get("region") and canyon["region"] in self.lookups["regions"]:
            return "REGION"
        return "GLOBAL"

    def neighbors(self, canyon_id: int) -> tuple[list[tuple[int, float]], dict[int, tuple[list[float], list[float]]]]:
        return self.RI.neighbor_inputs(self.lookups, canyon_id)

    def rain_stations(self, canyon_id: int) -> list[tuple[str, float]]:
        """The model's gauges of the canyon, else those that only serve it (serving_gauges.py)."""
        return self.RI.rain_inputs(self.lookups, canyon_id) or self.serving_gauges.get(canyon_id, [])

    def shipped_history(self, lookup_values: dict[str, float]) -> list[tuple[int, int]]:
        return self.RI.decode_history(lookup_values)

    # Estimate

    def estimate(self, inputs: CanyonInputs, today: date) -> tuple[list[DayEstimate], dict[str, float | None] | None]:
        """J0, J+1, J+2 estimates of one canyon (fewer when the weather window is short), with the
        J0 feature values (the basis shown with the estimate)."""
        return self.estimate_many([(inputs, today)])[0]

    def estimate_many(self, items: list[tuple[CanyonInputs, date]]) -> list[tuple[list[DayEstimate], dict[str, float | None] | None]]:
        """[estimate] of several canyons: the models run once per horizon group on all of them (a
        tree pass costs the same for one row or a thousand)."""
        rows, bases = self.feature_rows(items)
        return list(zip(self.group(rows, self.decide_rows(rows), len(items)), bases))

    def feature_rows(self, items: list[tuple[CanyonInputs, date]]) -> tuple[list[FeatureRow], list[dict[str, float | None] | None]]:
        """The feature values of each canyon for today and the next days (fewer when its weather
        window is short), with its J0 basis (the values shown with the estimate)."""
        asked = [(index, horizon, today + timedelta(days=horizon)) for index, (_, today) in enumerate(items) for horizon in self.horizons]
        prepared = []
        for index, horizon, target in asked:
            inputs = items[index][0]
            prepared.append(self.R.prepare(
                target, inputs.weather, inputs.grid_latitude, inputs.grid_longitude, inputs.grid_elevation,
                inputs.static, inputs.canyon, inputs.history, inputs.lookup,
                canyon_id=inputs.canyon_id, neighbor_list=inputs.neighbors, recent_cells=inputs.recent_cells,
                cell_aggregates=inputs.cell_aggregates, rain_stations=inputs.rain_stations, rain_values=inputs.rain_values,
                horizon=horizon, automatic_rain=inputs.automatic_rain, river_gauge=inputs.river_gauge,
            ))
        rows: list[FeatureRow] = []
        bases: list[dict[str, float | None] | None] = [None] * len(items)
        for (index, horizon, target), values in zip(asked, self.R.compute_batch(prepared)):
            if values is None:
                continue
            if bases[index] is None:
                bases[index] = {name: values.get(name) for name in BASIS_FEATURES}
            rows.append(FeatureRow(index, horizon, target, values))
        return rows, bases

    def matrix(self, rows: list[FeatureRow]) -> np.ndarray:
        """The model inputs of [rows], in this model's feature order."""
        return np.array([[self.F.finalize_value(row.values.get(n)) for n in self.feature_names] for row in rows], dtype=np.float32).reshape(
            len(rows), len(self.feature_names)
        )

    def missing_features(self, rows: list[FeatureRow]) -> list[str]:
        """Features of this model the feature path does not compute (a shadow model ahead of it)."""
        return [n for n in self.feature_names if rows and n not in rows[0].values]

    def decide_rows(self, rows: list[FeatureRow], matrix: np.ndarray | None = None) -> list[DayEstimate]:
        """One estimate per row, in the order of [rows], each by the model of its horizon (the last
        one this runner has)."""
        matrix = self.matrix(rows) if matrix is None else matrix
        out: list[DayEstimate | None] = [None] * len(rows)
        for group in self.models:
            indexes = [i for i, row in enumerate(rows) if min(group_of(row.horizon), max(self.models)) == group]
            if not indexes:
                continue
            decided = self._decide(group, [(rows[i].horizon, rows[i].target, None) for i in indexes], self.probabilities(group, matrix[indexes]))
            for i, estimate in zip(indexes, decided):
                out[i] = estimate
        return out  # type: ignore[return-value]

    @staticmethod
    def group(rows: list[FeatureRow], estimates: list[DayEstimate], count: int) -> list[list[DayEstimate]]:
        """[estimates] of [rows] gathered by canyon (the index of its item), by horizon."""
        found: list[list[DayEstimate]] = [[] for _ in range(count)]
        for row, estimate in zip(rows, estimates):
            found[row.item].append(estimate)
        for estimates_of in found:
            estimates_of.sort(key=lambda e: e.horizon)
        return found

    def probabilities(self, group: int, matrix: np.ndarray) -> np.ndarray:
        trees, net, weight, network = self.models[group]
        probabilities = trees.predict_proba(matrix)
        if net is not None:
            probabilities = network.blend(probabilities, net.predict_proba(matrix), weight)
        return probabilities

    def _decide(self, group: int, rows: list, probabilities: np.ndarray) -> list[DayEstimate]:
        tau = self.cumulative[group]
        ranks = self.E.decide(probabilities, tau)
        scores = self.E.display_score(probabilities, tau)
        threshold = self.high_threshold[group]
        out = []
        for (horizon, target, _), p, rank, score in zip(rows, probabilities, ranks, scores):
            high = float(p[HIGH_RANK:].sum())
            rank = int(rank)
            if rank >= HIGH_RANK or high >= threshold:
                level = "HIGH"
            elif rank <= LOW_RANK:
                level = "LOW"
            else:
                level = "MEDIUM"
            out.append(DayEstimate(target, horizon, [float(x) for x in p], rank, float(score), high, float(threshold), level))
        return out


def weather_target(canyon_id: int, watershed_bbox: tuple[float, float, float, float] | None, points: list[tuple[str, float, float]]) -> tuple[float, float, str] | None:
    """WeatherTargetResolver: the watershed's centre, else the best point of the sheet."""
    if watershed_bbox is not None:
        min_lon, min_lat, max_lon, max_lat = watershed_bbox
        return (min_lat + max_lat) / 2.0, (min_lon + max_lon) / 2.0, "WATERSHED_CENTER"
    priority = {"ENTREE": 0, "PARKING_AMONT": 1, "SORTIE": 2, "PARKING_AVAL": 3, "POINT_REMARQUABLE": 4, "ECHAPPATOIRE": 5}
    source = {
        "ENTREE": "ENTRY",
        "PARKING_AMONT": "UPSTREAM_PARKING",
        "SORTIE": "EXIT",
        "PARKING_AVAL": "DOWNSTREAM_PARKING",
        "POINT_REMARQUABLE": "REMARKABLE_POINT",
        "ECHAPPATOIRE": "ESCAPE",
    }
    if not points:
        return None
    kind, latitude, longitude = min(points, key=lambda p: priority.get(p[0], 6))
    return latitude, longitude, source.get(kind, "UNKNOWN")
