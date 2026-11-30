"""Exports the journal of the estimates kept for good (data/predictions/journal.sqlite3, see
dcserver/predictions/journal.py): every estimate that received a report, with that report and, for
the published models, the feature values the model read. Writes nothing in the journal.

On the VPS, in the jobs container (it sees /srv/dc/data):
    cd /srv/dc/repo/server/deploy
    docker compose run --rm --no-deps -T --entrypoint python jobs /srv/dc/repo/server/tools/journal_export.py /srv/dc/data/journal-export.npz
then fetch it: scp dc@dc-app.fr:/srv/dc/data/journal-export.npz build/

The .npz holds one row per estimate: canyon_id, day (epoch day of the target day), horizon, slot
(0: 00:20, 1: 06:40, 2: 12:40, 3: 18:40 UTC), shadow, model (version), made_at (Unix time), rank,
level, probabilities (n x 6, NaN for the estimates of the live check before the journal),
report_rank, report_first_seen (when the server first saw the report), feature_set (-1 without
features); and for each feature set: features_<id> (one row per estimate of that set, in the order
of the estimates that have it), feature_rows_<id> (their indexes) and feature_names_<id>.
"""
import json
import os
import sqlite3
import sys
from pathlib import Path

import numpy as np

from dcserver.predictions.journal import JOURNAL, unpack_features, unpack_probabilities


def export(journal_path: Path, output: Path) -> dict:
    connection = sqlite3.connect(f"file:{journal_path}?mode=ro", uri=True)
    try:
        versions = dict(connection.execute("SELECT id, version FROM model"))
        names = {i: json.loads(text) for i, text in connection.execute("SELECT id, names FROM feature_set")}
        rows = connection.execute(
            """SELECT e.canyon_id, e.day, e.horizon, e.slot, e.shadow, e.model, e.made_at, e.rank, e.level, e.probabilities,
                      r.rank, r.first_seen, f.feature_set, f.vals
               FROM estimate e
               JOIN report r ON r.canyon_id = e.canyon_id AND r.day = e.day
               LEFT JOIN features f ON f.canyon_id = e.canyon_id AND f.day = e.day AND f.horizon = e.horizon AND f.slot = e.slot AND e.shadow = 0
               ORDER BY e.day, e.canyon_id, e.horizon, e.slot, e.shadow"""
        ).fetchall()
    finally:
        connection.close()
    arrays: dict[str, np.ndarray] = {
        "canyon_id": np.array([r[0] for r in rows], dtype=np.int32),
        "day": np.array([r[1] for r in rows], dtype=np.int32),
        "horizon": np.array([r[2] for r in rows], dtype=np.int8),
        "slot": np.array([r[3] for r in rows], dtype=np.int8),
        "shadow": np.array([r[4] for r in rows], dtype=bool),
        "model": np.array([versions.get(r[5], "?") for r in rows]),
        "made_at": np.array([r[6] for r in rows], dtype=np.float64),
        "rank": np.array([r[7] for r in rows], dtype=np.int8),
        "level": np.array([r[8] for r in rows]),
        "probabilities": np.array(
            [p if (p := unpack_probabilities(r[9])) is not None else np.full(6, np.nan) for r in rows], dtype=np.float32
        ).reshape(len(rows), 6),
        "report_rank": np.array([r[10] for r in rows], dtype=np.int8),
        "report_first_seen": np.array([r[11] for r in rows], dtype=np.float64),
        "feature_set": np.array([r[12] if r[12] is not None else -1 for r in rows], dtype=np.int32),
    }
    for set_id, set_names in names.items():
        indexes = [i for i, r in enumerate(rows) if r[12] == set_id]
        arrays[f"feature_rows_{set_id}"] = np.array(indexes, dtype=np.int64)
        arrays[f"feature_names_{set_id}"] = np.array(set_names)
        arrays[f"features_{set_id}"] = np.array([unpack_features(rows[i][13]) for i in indexes], dtype=np.float32).reshape(len(indexes), len(set_names))
    output.parent.mkdir(parents=True, exist_ok=True)
    np.savez_compressed(output, **arrays)
    return {"estimates": len(rows), "withFeatures": int((arrays["feature_set"] >= 0).sum()), "output": str(output)}


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print(__doc__)
        return 2
    data = Path(os.environ.get("DC_DATA_DIR", "/srv/dc/data"))
    print(json.dumps(export(data / "predictions" / JOURNAL, Path(argv[1]))))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
