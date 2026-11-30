"""Does ERA5 soil moisture add anything to the production model? (November 2026)

Same harness as the LSTM study (``lstm_baselines.run``: experiment.py settings, folds 2023, 2024 and
2025-2026, compared with ``lstm_compare.py``, paired bootstrap over canyons). The soil moisture of
the row's weather cell comes from ``soil_moisture_fetch.py`` (build/debit-model/weather/era5_soil_moisture.npz).

Sets (on top of every production feature, ``cb_full``):
* ``cb_full+sm``: what the server could know: ERA5 reaches Open-Meteo about 5 days late, so the
  values of J - 6 (the target day minus SM_LAG_DAYS);
* ``cb_full+sm0``: the values of the target day itself, an upper bound (unknowable in the morning).

Per layer (0-7, 7-28, 28-100, 100-255 cm): the value and its anomaly (z-score against the cell's
1991-2020 mean and spread for the calendar month); plus the 7-day change of the two upper layers.

    PYTHONPATH=scripts/debit_model:scripts/debit_model/research .venv/bin/python \\
        scripts/debit_model/research/soil_moisture_experiment.py --fold 2024 --sets cb_full,cb_full+sm,cb_full+sm0 --seeds 0,1
"""
from __future__ import annotations

import argparse
import datetime as dt
from pathlib import Path

import numpy as np
import pandas as pd

import lstm_baselines as LB
import lstm_data as D

SOIL = Path("build/debit-model/weather/era5_soil_moisture.npz")
LAYERS = ("soil_moisture_0_to_7cm", "soil_moisture_7_to_28cm", "soil_moisture_28_to_100cm", "soil_moisture_100_to_255cm")
SHORT = ("smL1", "smL2", "smL3", "smL4")
SM_LAG_DAYS = 6
CLIMATE = (dt.date(1991, 1, 1), dt.date(2021, 1, 1))
EPOCH = dt.date(1970, 1, 1)


class Soil:
    def __init__(self, path: Path = SOIL) -> None:
        data = np.load(path)
        self.first_day = int(data["first_day"])
        self.cells = {(float(a), float(b)): i for i, (a, b) in enumerate(zip(data["latitudes"], data["longitudes"]))}
        self.layers = [data[name] for name in LAYERS]
        days = self.first_day + np.arange(self.layers[0].shape[1])
        months = np.array([(EPOCH + dt.timedelta(days=int(d))).month for d in days])
        in_climate = (days >= (CLIMATE[0] - EPOCH).days) & (days < (CLIMATE[1] - EPOCH).days)
        # Per cell x month mean and spread (index month - 1).
        self.mean, self.std = [], []
        for values in self.layers:
            mean = np.full((values.shape[0], 12), np.nan, dtype=np.float32)
            std = np.full((values.shape[0], 12), np.nan, dtype=np.float32)
            for month in range(1, 13):
                part = values[:, in_climate & (months == month)]
                mean[:, month - 1] = np.nanmean(part, axis=1)
                std[:, month - 1] = np.nanstd(part, axis=1)
            self.mean.append(mean)
            self.std.append(np.maximum(std, 1e-3))

    def columns(self, frame: pd.DataFrame, lag: int, suffix: str) -> tuple[pd.DataFrame, list[str]]:
        cell = np.array([self.cells.get((float(a), float(b)), -1) for a, b in zip(frame["weatherLatitude"], frame["weatherLongitude"])])
        day = frame["day"].to_numpy() - lag
        index = day - self.first_day
        width = self.layers[0].shape[1]
        valid = (cell >= 0) & (index >= 7) & (index < width)
        month = np.array([(EPOCH + dt.timedelta(days=int(d))).month for d in day]) - 1
        out: dict[str, np.ndarray] = {}
        for short, values, mean, std in zip(SHORT, self.layers, self.mean, self.std):
            value = np.full(len(frame), np.nan, dtype=np.float32)
            before = np.full(len(frame), np.nan, dtype=np.float32)
            value[valid] = values[cell[valid], index[valid]]
            before[valid] = values[cell[valid], index[valid] - 7]
            anomaly = np.full(len(frame), np.nan, dtype=np.float32)
            anomaly[valid] = (value[valid] - mean[cell[valid], month[valid]]) / std[cell[valid], month[valid]]
            out[f"{short}{suffix}"] = value
            out[f"{short}Anom{suffix}"] = anomaly
            if short in ("smL1", "smL2"):
                out[f"{short}Delta7{suffix}"] = value - before
        table = pd.DataFrame(out, index=frame.index)
        return pd.concat([frame, table], axis=1), list(out)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--fold", required=True, choices=list(D.FOLDS))
    parser.add_argument("--sets", default="cb_full,cb_full+sm,cb_full+sm0")
    parser.add_argument("--seeds", default="0,1")
    parser.add_argument("--threads", type=int, default=8)
    args = parser.parse_args()
    base_frame = D.fold(D.day(D.FOLDS[args.fold][0]))
    weather = D.weather(base_frame["canyonId"].unique())
    base_frame = base_frame[base_frame["canyonId"].isin(weather["targetOf"].keys())]
    soil = Soil()
    for name in args.sets.split(","):
        stem, _, tag = name.partition("+")
        feature_names, cold = LB.SETS[stem]
        frame = base_frame
        if tag:
            lag = {"sm": SM_LAG_DAYS, "sm0": 0}[tag]
            frame, extra = soil.columns(base_frame, lag, "")
            covered = np.isfinite(frame[extra[0]].to_numpy()).mean()
            print(f"{name}: {len(extra)} soil features, {covered:.1%} of the rows covered", flush=True)
            # The cold-canyon copies keep them: they describe the weather cell, not the canyon's history.
            feature_names = feature_names + extra
        for seed in (int(s) for s in args.seeds.split(",")):
            LB.run(name, args.fold, seed, feature_names, cold, frame, args.threads)


if __name__ == "__main__":
    main()
