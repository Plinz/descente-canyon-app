"""Rain gauges of GeoSphere Austria (``https://dataset.api.hub.geosphere.at``, open API, no key,
CC BY 4.0; 5 requests a second and 240 an hour at most).

* ``station/historical/klima-v2-1d``: daily values per station (``rr``: rain from 06:00 UTC of the
  day to 06:00 UTC of the next, -1 = none), up to yesterday;
* ``station/historical/klima-v2-10min``: the same stations every 10 minutes up to now, what the
  server would read.

Only the stations in service with both a daily value over the last days and 10-minute rain over the
last 24 hours are kept, each once (the combined series rather than the instrument it repeats). The
day is the 06-06 UTC one, dated by its first morning, like Météo-France and MeteoSwiss.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<station>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_geosphere.py
"""
from __future__ import annotations

import argparse
import json
import time
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

from http_json import get_json

API = "https://dataset.api.hub.geosphere.at/v1/station/historical"
DAILY = f"{API}/klima-v2-1d"
LIVE = f"{API}/klima-v2-10min"
# Stations per history request (a request is limited to about a million values).
BATCH = 50
LIVE_DAYS = 3
# Many stations send their 10-minute values a few hours late: look back a whole day.
LIVE_HOURS = 24
MAX_DAY_MM = 1000.0


def rain(url: str, stations: list[str], start: str, end: str) -> tuple[list[str], dict[str, list]]:
    """Time stamps and the ``rr`` values of each station."""
    answer = get_json(url, {"parameters": "rr", "station_ids": ",".join(stations), "start": start, "end": end},
                      timeout=600, pause_s=30.0)
    values = {str(f["properties"]["station"]): f["properties"]["parameters"]["rr"]["data"] for f in answer["features"]}
    return answer["timestamps"], values


def live_sites() -> list[dict]:
    stations = {str(s["id"]): s for s in get_json(f"{DAILY}/metadata", timeout=120)["stations"] if s["is_active"]}
    live_meta = get_json(f"{LIVE}/metadata", timeout=120)["stations"]
    codes = sorted(set(stations) & {str(s["id"]) for s in live_meta if s["is_active"]}, key=int)
    now = datetime.now(timezone.utc)
    yesterday = date.today() - timedelta(days=1)
    _, days = rain(DAILY, codes, (yesterday - timedelta(days=LIVE_DAYS - 1)).isoformat(), yesterday.isoformat())
    _, minutes = rain(LIVE, codes, f"{now - timedelta(hours=LIVE_HOURS):%Y-%m-%dT%H:%M}", f"{now:%Y-%m-%dT%H:%M}")
    kept = [code for code in codes
            if any(v is not None for v in days.get(code, [])) and any(v is not None for v in minutes.get(code, []))]
    # A station is published twice, as its combined series and as the instrument now in it
    # (``group_id``), with the same values: only the combined one is kept.
    real_time = set(kept)
    kept = [code for code in kept if str(stations[code].get("group_id")) not in real_time]
    print(f"{len(kept)} rain gauges in real time ({len(real_time) - len(kept)} double entries left out, "
          f"{len(codes)} stations in service)", flush=True)
    return [{"code": code, "latitude": stations[code]["lat"], "longitude": stations[code]["lon"],
             "altitude": stations[code].get("altitude"), "label": stations[code]["name"],
             "province": stations[code].get("state")} for code in kept]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/gsa")
    parser.add_argument("--start", default="2005-01-01")
    parser.add_argument("--delay-s", type=float, default=2.0)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    sites = live_sites()
    todo = [s["code"] for s in sites if not (out / "rain" / f"{s['code']}.json").exists()]
    yesterday = (date.today() - timedelta(days=1)).isoformat()
    for first in range(0, len(todo), BATCH):
        batch = todo[first:first + BATCH]
        stamps, values = rain(DAILY, batch, args.start, yesterday)
        for code in batch:
            series = {stamp[:10]: round(max(float(v), 0.0), 1)
                      for stamp, v in zip(stamps, values.get(code, []))
                      if v is not None and (v == -1 or 0.0 <= v <= MAX_DAY_MM)}
            days = sorted(series)
            (out / "rain" / f"{code}.json").write_text(
                json.dumps({"code": code, "dates": days, "mm": [series[d] for d in days]}))
        print(f"[{first + len(batch)}/{len(todo)}] rain gauges", flush=True)
        time.sleep(args.delay_s)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
