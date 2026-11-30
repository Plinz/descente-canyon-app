#!/usr/bin/env python3
"""Precomputes the months of every canyon for the app (app/src/main/assets/canyon_seasonality.json).

The canyon page told the season from the reports it reads from the site: nothing offline, nothing
before the page of reports (megabytes for a popular canyon) is read. This file is computed once from
every report of the site (the observations of the debit pipeline, `build_observation_dataset.py`).

Only the reports that say the canyon was descended ("Parcouru") count: a flow only looked at is most
often a canyon given up in flood, which says nothing of the flow it is descended with. Older reports,
which do not say, count as descents. Only the canyon's own reports: the months of the canyons around
say nothing of a glacier-fed or spring-fed one next to them.

"canyons": per canyon with at least one descent with a level, twelve months (January first), each
[SEC, FILET, CORRECT, GROS, TRES_GROS, CRUE]: the descents of the month at each level, or 0 for a
month without any (most of them, for the canyons little descended). The app draws the months from
them, even a single descent, and tells the season from how often each month is descended when they
are enough (DescentSeason).

Run from the repository root:
    python3 scripts/app/generate_canyon_seasonality.py \
        --observations build/debit-pipeline/observations/valid_debit_observations.jsonl
"""

import argparse
import json
from datetime import date
from pathlib import Path

LEVELS = ["SEC", "FILET", "CORRECT", "GROS", "TRES_GROS", "CRUE"]


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--observations", type=Path, default=Path("build/debit-pipeline/observations/valid_debit_observations.jsonl"))
    parser.add_argument("--output", type=Path, default=Path("app/src/main/assets/canyon_seasonality.json"))
    return parser.parse_args()


def read_monthly(path: Path) -> tuple[dict[int, list[list[int]]], date, int]:
    """Canyon id -> 12 months of descents per level, the last day counted, the reports left out."""
    monthly: dict[int, list[list[int]]] = {}
    last = date.min
    looked_only = 0
    with path.open(encoding="utf-8") as lines:
        for line in lines:
            observation = json.loads(line)
            level = observation.get("niveau")
            if level not in LEVELS:
                continue
            if observation.get("isDescended") is False:
                looked_only += 1
                continue
            day = date.fromisoformat(observation["date"])
            last = max(last, day)
            months = monthly.setdefault(int(observation["canyonId"]), [[0] * len(LEVELS) for _ in range(12)])
            months[day.month - 1][LEVELS.index(level)] += 1
    return monthly, last, looked_only


def main() -> None:
    args = parse_args()
    monthly, last, looked_only = read_monthly(args.observations)
    # A month without descents as a bare 0: the file is nearly twice as big otherwise.
    canyons = {str(canyon_id): [counts if any(counts) else 0 for counts in months] for canyon_id, months in sorted(monthly.items())}
    payload = {"version": 2, "until": last.isoformat(), "levels": LEVELS, "canyons": canyons}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(payload, separators=(",", ":")), encoding="utf-8")
    print(f"{len(canyons)} canyons descended, {looked_only} reports only looked at left out, "
          f"reports until {last}, {args.output.stat().st_size / 1024:.0f} KB -> {args.output}")


if __name__ == "__main__":
    main()
