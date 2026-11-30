"""ERA5 soil moisture of the model's weather cells, read from Open-Meteo's open data on AWS.

Open-Meteo publishes its whole database on AWS Open Data (s3://openmeteo, anonymous, no API quota):
ERA5 0.25 degrees, hourly, one .om file per year until 2021 (data/copernicus_era5/<variable>/year_YYYY.om,
shape latitude x longitude x hour, latitude from -90 northwards, longitude from -180 eastwards),
then one file per 504 hours (chunk_N.om, hours N*504 .. N*504+503 since 1970-01-01T00Z). The
files are chunked by 1 latitude x 6 longitudes x 1,095 hours, so the 629 cells of the training
weather (build/debit-model/weather/era5_daily-*.npz) are read as 276 blocks, a few MB per year.

Same cells as the training precipitation: the cell Open-Meteo answered for each target (checked:
the 2019 precipitation of the cell 45.5, 6.0 read here sums to the API's 1,732 mm).

Writes build/debit-model/soil-moisture/cache/<variable>/<file>.npy (cells x days, UTC daily mean;
a stopped run resumes), then build/debit-model/weather/era5_soil_moisture.npz: latitudes,
longitudes (the cells), first_day (epoch day of column 0), and one cells x days float32 array per
layer (m3/m3).

    .venv/bin/python scripts/debit_model/research/soil_moisture_fetch.py [--workers 24]
Needs omfiles and s3fs (pip install omfiles s3fs).
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[3]
WEATHER = ROOT / "build/debit-model/weather/era5_daily-2026-10-29.npz"
OUT_DIR = ROOT / "build/debit-model/soil-moisture"
OUTPUT = ROOT / "build/debit-model/weather/era5_soil_moisture.npz"
BUCKET = "openmeteo/data/copernicus_era5"
VARIABLES = ("soil_moisture_0_to_7cm", "soil_moisture_7_to_28cm", "soil_moisture_28_to_100cm", "soil_moisture_100_to_255cm")
FIRST_YEAR = 1986
LAST_YEAR_FILE = 2021
CHUNK_HOURS = 504
EPOCH = dt.date(1970, 1, 1)


def cells() -> tuple[np.ndarray, np.ndarray]:
    weather = np.load(WEATHER, allow_pickle=True)
    unique = sorted(set(zip(weather["latitudes"].tolist(), weather["longitudes"].tolist())))
    return np.array([c[0] for c in unique]), np.array([c[1] for c in unique])


def blocks(latitudes: np.ndarray, longitudes: np.ndarray) -> dict[tuple[int, int], list[tuple[int, int]]]:
    """(row, first column of a 6-longitude block) -> [(cell index, column offset in the block)]."""
    found: dict[tuple[int, int], list[tuple[int, int]]] = {}
    for index, (lat, lon) in enumerate(zip(latitudes, longitudes)):
        row, col = int(round((lat + 90) / 0.25)), int(round((lon + 180) / 0.25))
        found.setdefault((row, col // 6 * 6), []).append((index, col % 6))
    return found


def files(fs) -> list[tuple[str, int]]:
    """(file name, epoch hour of its first hour) from FIRST_YEAR to the latest chunk."""
    out = [(f"year_{year}", (dt.date(year, 1, 1) - EPOCH).days * 24) for year in range(FIRST_YEAR, LAST_YEAR_FILE + 1)]
    first_chunk_hour = (dt.date(LAST_YEAR_FILE + 1, 1, 1) - EPOCH).days * 24
    names = fs.ls(f"{BUCKET}/{VARIABLES[0]}/", detail=False)
    chunks = sorted(int(Path(n).stem.split("_")[1]) for n in names if Path(n).stem.startswith("chunk_"))
    out += [(f"chunk_{n}", n * CHUNK_HOURS) for n in chunks if (n + 1) * CHUNK_HOURS > first_chunk_hour]
    return out


_local = threading.local()


def read_file(fs, variable: str, name: str, block_map, count: int) -> np.ndarray:
    """Hourly values of every cell in one file: cells x hours (NaN where the file has none)."""
    import omfiles

    reader = omfiles.OmFileReader.from_fsspec(fs, f"{BUCKET}/{variable}/{name}.om")
    try:
        hours = reader.shape[2]
        values = np.full((count, hours), np.nan, dtype=np.float32)
        for (row, col0), members in block_map.items():
            block = None
            for attempt in range(5):
                try:
                    block = reader[row, col0:col0 + 6, :]
                    break
                except Exception:  # noqa: BLE001 - S3 hiccups: retry
                    time.sleep(2 * (attempt + 1))
            if block is None:
                raise RuntimeError(f"{variable}/{name}: block {row},{col0} unreadable")
            for index, offset in members:
                values[index] = block[offset]
        return values
    finally:
        reader.close()


def daily(hourly: np.ndarray, first_hour: int) -> tuple[int, np.ndarray]:
    """UTC daily means (a day needs at least 20 hours), from the first whole day."""
    skip = (-first_hour) % 24
    usable = (hourly.shape[1] - skip) // 24
    cube = hourly[:, skip:skip + usable * 24].reshape(hourly.shape[0], usable, 24)
    valid = np.isfinite(cube).sum(axis=2)
    with np.errstate(invalid="ignore"):
        means = np.where(valid >= 20, np.nanmean(np.where(np.isfinite(cube), cube, np.nan), axis=2), np.nan)
    return (first_hour + skip) // 24, means.astype(np.float32)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--workers", type=int, default=24)
    parser.add_argument("--fill-gaps", action="store_true", help="fill the days missing on AWS from the archive API (then stop)")
    args = parser.parse_args()
    if args.fill_gaps:
        return fill_gaps()
    import s3fs

    # The default pool (10 connections) caps the reads at ~3 per second, whatever the workers.
    fs = s3fs.S3FileSystem(anon=True, default_block_size=65536, default_cache_type="none", config_kwargs={"max_pool_connections": args.workers * 2})
    latitudes, longitudes = cells()
    block_map = blocks(latitudes, longitudes)
    listing = files(fs)
    print(f"{len(latitudes)} cells, {len(block_map)} blocks, {len(listing)} files x {len(VARIABLES)} layers", flush=True)
    tasks = []
    for variable in VARIABLES:
        (OUT_DIR / "cache" / variable).mkdir(parents=True, exist_ok=True)
        for name, first_hour in listing:
            target = OUT_DIR / "cache" / variable / f"{name}.npy"
            if not target.exists():
                tasks.append((variable, name, first_hour, target))
    print(f"{len(tasks)} files to read", flush=True)
    started = time.time()

    def work(task):
        variable, name, first_hour, target = task
        first_day, means = daily(read_file(fs, variable, name, block_map, len(latitudes)), first_hour)
        np.save(target.with_suffix(".part.npy"), means)
        target.with_suffix(".part.npy").rename(target)
        (target.with_suffix(".json")).write_text(json.dumps({"firstDay": first_day, "days": means.shape[1]}))
        return task

    failures = 0
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = [pool.submit(work, task) for task in tasks]
        for done, future in enumerate(as_completed(futures), 1):
            try:
                variable, name, _, _ = future.result()
                print(f"[{done}/{len(tasks)}] {variable} {name} ({(time.time() - started) / 60:.1f} min)", flush=True)
            except Exception as error:  # noqa: BLE001
                failures += 1
                print(f"[{done}/{len(tasks)}] FAILED {error!r}"[:300], flush=True)
    if failures:
        print(f"{failures} files failed: run again to resume", flush=True)
        return 1
    assemble(latitudes, longitudes, listing)
    return 0


def assemble(latitudes, longitudes, listing) -> None:
    layers = {}
    first_day = None
    for variable in VARIABLES:
        parts = []
        for name, _ in listing:
            target = OUT_DIR / "cache" / variable / f"{name}.npy"
            meta = json.loads(target.with_suffix(".json").read_text())
            parts.append((meta["firstDay"], np.load(target)))
        start = min(p[0] for p in parts)
        end = max(p[0] + p[1].shape[1] for p in parts)
        series = np.full((len(latitudes), end - start), np.nan, dtype=np.float32)
        # Later files win on overlapping days (none expected, except the chunks after the year files).
        for day0, values in parts:
            span = slice(day0 - start, day0 - start + values.shape[1])
            filled = np.isfinite(values)
            series[:, span] = np.where(filled, values, series[:, span])
        layers[variable] = series
        first_day = start if first_day is None else min(first_day, start)
    width = max(v.shape[1] for v in layers.values())
    for key, values in layers.items():
        if values.shape[1] < width:
            layers[key] = np.pad(values, ((0, 0), (0, width - values.shape[1])), constant_values=np.nan)
    last = int(np.max(np.where(np.isfinite(layers[VARIABLES[0]]).any(axis=0))[0]))
    np.savez_compressed(OUTPUT, latitudes=latitudes, longitudes=longitudes, first_day=np.int64(first_day), **{k: v[:, : last + 1] for k, v in layers.items()})
    print(f"wrote {OUTPUT}: {len(latitudes)} cells, days {EPOCH + dt.timedelta(days=int(first_day))} .. {EPOCH + dt.timedelta(days=int(first_day) + last)}", flush=True)


def fill_gaps(seconds_per_request: float = 1.0) -> int:
    """Days missing for every cell in the assembled file (2023-09-12 and 2023-09-14 .. 2023-12-06:
    chunk_934..937 are absent from the bucket for the soil layers) read from Open-Meteo's archive
    API, one request per cell (about 6 weighted calls each, ~4,000 in all: within the free plan's
    hourly and daily limits at one request a second). The API answers the same ERA5 values (checked
    on the days both have)."""
    import urllib.parse
    import urllib.request

    data = dict(np.load(OUTPUT))
    first_day = int(data["first_day"])
    missing = np.where(np.isnan(data[VARIABLES[0]]).all(axis=0))[0]
    if not len(missing):
        print("no missing day", flush=True)
        return 0
    start, end = EPOCH + dt.timedelta(days=first_day + int(missing.min()) - 1), EPOCH + dt.timedelta(days=first_day + int(missing.max()) + 1)
    days = (end - start).days + 1
    print(f"filling {len(missing)} days ({start} .. {end}) for {len(data['latitudes'])} cells", flush=True)
    mismatches = 0
    for index, (lat, lon) in enumerate(zip(data["latitudes"], data["longitudes"])):
        params = {"latitude": float(lat), "longitude": float(lon), "start_date": start.isoformat(), "end_date": end.isoformat(),
                  "hourly": ",".join(VARIABLES), "models": "era5", "timezone": "GMT"}
        request = urllib.request.Request("https://archive-api.open-meteo.com/v1/archive?" + urllib.parse.urlencode(params), headers={"User-Agent": "dc-research-soil-moisture"})
        for attempt in range(5):
            try:
                answer = json.load(urllib.request.urlopen(request, timeout=60))
                break
            except Exception:  # noqa: BLE001
                time.sleep(10 * (attempt + 1))
        else:
            raise RuntimeError(f"cell {lat},{lon}: no answer")
        if abs(answer["latitude"] - lat) > 1e-3 or abs(answer["longitude"] - lon) > 1e-3:
            mismatches += 1
        else:
            for variable in VARIABLES:
                hourly = np.array([np.nan if v is None else v for v in answer["hourly"][variable]], dtype=np.float32)[: days * 24]
                _, means = daily(hourly[None, :], (start - EPOCH).days * 24)
                column0 = (start - EPOCH).days - first_day
                target = data[variable][index, column0:column0 + means.shape[1]]
                gap = np.isnan(target)
                target[gap] = means[0, : len(target)][gap]
        if index % 50 == 0:
            print(f"{index}/{len(data['latitudes'])}", flush=True)
        time.sleep(seconds_per_request)
    np.savez_compressed(OUTPUT, **data)
    left = int(np.isnan(data[VARIABLES[0]]).all(axis=0).sum())
    print(f"filled; {mismatches} cells answered by another grid point (left missing); {left} days still missing for every cell", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
