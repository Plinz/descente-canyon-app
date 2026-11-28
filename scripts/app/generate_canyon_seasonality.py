#!/usr/bin/env python3
"""Precomputes the season of every canyon for the app (app/src/main/assets/canyon_seasonality.json).

The canyon page told the season from the reports it reads from the site: nothing offline, nothing
before the page of reports (megabytes for a popular canyon) is read, and nothing for the canyons
with few reports. This file is computed once from every report of the site (the observations of the
debit pipeline, `build_observation_dataset.py`):

- "own": per canyon with at least MIN_OWN_REPORTS reports with a level, twelve months (January
  first), each [descents, SEC, FILET, CORRECT, GROS, TRES_GROS, CRUE]: the reports of the month that
  say the canyon was descended (older ones, which do not say, count as descents) and the reports at
  each level, descended or only looked at.
- "near": per canyon with fewer than MIN_SEASON_DESCENTS descents, the months its neighbours are
  descended in: canyons within NEIGHBOR_RADIUS_KM, starting at most NEIGHBOR_ALTITUDE_M higher or
  lower (the altitude moves the season more than the distance), each with a season of its own. Their
  monthly shares are averaged (each neighbour weighs the same) and kept in per mille, with the
  number of neighbours.

Run from the repository root:
    python3 scripts/app/generate_canyon_seasonality.py \
        --observations build/debit-pipeline/observations/valid_debit_observations.jsonl
"""

import argparse
import json
import math
from datetime import date
from pathlib import Path

LEVELS = ["SEC", "FILET", "CORRECT", "GROS", "TRES_GROS", "CRUE"]

# The app draws the monthly chart from 12 reports with a level (DebitSeasonalityCard).
MIN_OWN_REPORTS = 12
# The app tells a season from 20 descents (SeasonCheck.MIN_REPORTS); below, the neighbours tell it.
MIN_SEASON_DESCENTS = 20
NEIGHBOR_RADIUS_KM = 25.0
NEIGHBOR_ALTITUDE_M = 400
MAX_NEIGHBORS = 8
MIN_NEIGHBORS = 3


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--observations", type=Path, default=Path("build/debit-pipeline/observations/valid_debit_observations.jsonl"))
    parser.add_argument("--catalog-dir", type=Path, default=Path("offline-data/full"))
    parser.add_argument("--output", type=Path, default=Path("app/src/main/assets/canyon_seasonality.json"))
    return parser.parse_args()


def read_monthly(path: Path) -> tuple[dict[int, list[list[int]]], date]:
    monthly: dict[int, list[list[int]]] = {}
    last = date.min
    with path.open(encoding="utf-8") as lines:
        for line in lines:
            observation = json.loads(line)
            level = observation.get("niveau")
            if level not in LEVELS:
                continue
            day = date.fromisoformat(observation["date"])
            last = max(last, day)
            months = monthly.setdefault(int(observation["canyonId"]), [[0] * (1 + len(LEVELS)) for _ in range(12)])
            counts = months[day.month - 1]
            if observation.get("isDescended") is not False:
                counts[0] += 1
            counts[1 + LEVELS.index(level)] += 1
    return monthly, last


def read_places(catalog_dir: Path) -> dict[int, tuple[float, float, int | None]]:
    """Canyon id -> (latitude, longitude, start altitude) for the canyons with a point."""
    index = json.loads((catalog_dir / "index.json").read_text(encoding="utf-8"))
    places: dict[int, tuple[float, float, int | None]] = {}
    for entry in index["canyons"]:
        point = entry.get("representativePoint")
        if not point:
            continue
        canyon_id = int(entry["id"])
        altitude = None
        sheet = catalog_dir / "canyons" / f"{canyon_id}.json"
        if sheet.exists():
            metrics = json.loads(sheet.read_text(encoding="utf-8")).get("canyon", {}).get("metrics") or {}
            altitude = metrics.get("altitudeDepartM")
        places[canyon_id] = (float(point["latitude"]), float(point["longitude"]), altitude)
    return places


def distance_km(a: tuple[float, float, int | None], b: tuple[float, float, int | None]) -> float:
    lat1, lon1, lat2, lon2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((lat2 - lat1) / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin((lon2 - lon1) / 2) ** 2
    return 2 * 6371.0 * math.asin(math.sqrt(h))


def descents(months: list[list[int]] | None) -> list[int]:
    return [month[0] for month in months] if months else [0] * 12


def neighbor_seasons(monthly: dict[int, list[list[int]]], places: dict[int, tuple[float, float, int | None]]) -> dict[str, dict]:
    with_season = {
        canyon_id: [count / total for count in counts]
        for canyon_id, counts in ((canyon_id, descents(months)) for canyon_id, months in monthly.items())
        if (total := sum(counts)) >= MIN_SEASON_DESCENTS and canyon_id in places
    }
    near: dict[str, dict] = {}
    for canyon_id, place in places.items():
        if sum(descents(monthly.get(canyon_id))) >= MIN_SEASON_DESCENTS:
            continue
        candidates = []
        for other_id, shares in with_season.items():
            other = places[other_id]
            if place[2] is not None and other[2] is not None and abs(place[2] - other[2]) > NEIGHBOR_ALTITUDE_M:
                continue
            # A cheap box first: 0.25° of latitude is about 28 km.
            if abs(place[0] - other[0]) > 0.25 or abs(place[1] - other[1]) > 0.4:
                continue
            distance = distance_km(place, other)
            if distance <= NEIGHBOR_RADIUS_KM:
                candidates.append((distance, other_id, shares))
        if len(candidates) < MIN_NEIGHBORS:
            continue
        candidates.sort()
        chosen = candidates[:MAX_NEIGHBORS]
        averaged = [sum(shares[month] for _, _, shares in chosen) / len(chosen) for month in range(12)]
        near[str(canyon_id)] = {"n": len(chosen), "s": [round(share * 1000) for share in averaged]}
    return near


def main() -> None:
    args = parse_args()
    monthly, last = read_monthly(args.observations)
    places = read_places(args.catalog_dir)
    own = {
        str(canyon_id): months
        for canyon_id, months in sorted(monthly.items())
        if sum(sum(month[1:]) for month in months) >= MIN_OWN_REPORTS
    }
    near = neighbor_seasons(monthly, places)
    payload = {"version": 1, "until": last.isoformat(), "levels": LEVELS, "own": own, "near": dict(sorted(near.items(), key=lambda item: int(item[0])))}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(payload, separators=(",", ":")), encoding="utf-8")
    print(f"{len(own)} canyons with their own months, {len(near)} told by their neighbours, reports until {last}, "
          f"{args.output.stat().st_size / 1024:.0f} KB -> {args.output}")


if __name__ == "__main__":
    main()
