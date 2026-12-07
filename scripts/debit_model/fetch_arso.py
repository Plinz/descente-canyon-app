"""Rain gauges of the automatic stations of ARSO (Slovenian Environment Agency), public without a key.

* archive (``https://meteo.arso.gov.si/webmet/archive/``): ``locations.xml`` (the stations,
  ``type=4`` = automatic) and ``data.xml`` (half-hourly rain, parameter 26), a JavaScript object in
  an XML envelope, one station and one year a request (longer ones time out);
* real time (``.../observ/surface/text/sl/``): ``observationAms_si_latest.xml`` (every station now)
  and ``recent/observationAms_<id>history.xml`` (48 hours), what the server would read.

Only the archive stations found in the real-time file (same position, with a rain value) are kept.
The manual precipitation stations have no real-time access and are left out.

The archive stamps are the end of the half hour in CET (UTC+1 all year). A day here is 06:00 UTC to
06:00 UTC the next morning (07:00 CET), dated by its first morning, like Météo-France, MeteoSwiss and
GeoSphere; it is kept with [MIN_SLOTS] of its 48 half hours at least.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<id>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_arso.py
"""
from __future__ import annotations

import argparse
import json
import math
import re
import time
import urllib.request
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor
from datetime import date, datetime, timedelta
from pathlib import Path

from http_json import USER_AGENT

ARCHIVE = "https://meteo.arso.gov.si/webmet/archive"
LATEST = "https://meteo.arso.gov.si/uploads/probase/www/observ/surface/text/sl/observationAms_si_latest.xml"
RAIN_PARAMETER = 26
# The archive counts minutes from this instant.
EPOCH = datetime(1800, 1, 1)
# From a CET stamp to the day: one hour back to UTC, six more to the 06 UTC start of the day.
DAY_SHIFT = timedelta(hours=7)
MIN_SLOTS = 44
MAX_DAY_MM = 1000.0
MATCH_KM = 0.5


def get_text(url: str, retries: int = 5, pause_s: float = 10.0) -> str:
    """``get_json`` without the JSON."""
    for attempt in range(retries):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=120) as response:
                return response.read().decode("utf-8")
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {url[:160]}", flush=True)
        time.sleep(pause_s * (attempt + 1))
    raise RuntimeError(url[:300])


def automatic_stations(start: str, end: str) -> list[dict]:
    page = get_text(f"{ARCHIVE}/locations.xml?lang=en&type=4&d1={start}&d2={end}")
    return [{"id": station, "name": name, "lon": float(lon), "lat": float(lat), "alt": float(alt)}
            for station, name, lon, lat, alt in re.findall(
                r'_(\d+):\{ name:"([^"]*)", lon:([-\d.]+), lat:([-\d.]+), alt:([-\d.]+)', page)]


def live_sites(archive: list[dict]) -> list[dict]:
    """The real-time stations with a rain value, under their archive number."""
    sites: dict[str, dict] = {}
    feed = ET.fromstring(get_text(LATEST).encode("utf-8")).findall("metData")
    for station in feed:
        if not (station.findtext("rr_val") or "").strip():
            continue
        lat, lon = float(station.findtext("domain_lat")), float(station.findtext("domain_lon"))

        def km(other: dict) -> float:
            return math.hypot((other["lat"] - lat) * 111.2,
                              (other["lon"] - lon) * 111.2 * math.cos(math.radians(lat)))

        nearest = min(archive, key=km)
        if km(nearest) <= MATCH_KM:
            sites[nearest["id"]] = {
                "code": nearest["id"], "latitude": nearest["lat"], "longitude": nearest["lon"],
                "altitude": nearest["alt"], "label": nearest["name"],
                "station": station.findtext("domain_meteosiId"),
            }
    print(f"{len(sites)} rain gauges in real time ({len(feed)} stations in the feed, "
          f"{len(archive)} automatic stations in the archive)", flush=True)
    return [sites[code] for code in sorted(sites, key=int)]


def half_hours(station: str, start: date, end: date) -> list[tuple[datetime, float]]:
    page = get_text(f"{ARCHIVE}/data.xml?lang=en&vars={RAIN_PARAMETER}&group=halfhourlyData0&type=halfhourly"
                    f"&id={station}&d1={start.isoformat()}&d2={end.isoformat()}")
    if "AcademaPUJS.set" not in page:
        raise RuntimeError(f"unexpected answer for station {station}: {page[:200]}")
    return [(EPOCH + timedelta(minutes=int(stamp)), float(mm))
            for stamp, mm in re.findall(r'_(\d+):\{p0:"([\d.]+)"\}', page)]


def daily(station: str, start: date, end: date, delay_s: float) -> dict[str, float]:
    sums: dict[date, float] = {}
    slots: dict[date, int] = {}
    for year in range(start.year, end.year + 1):
        for stamp, mm in half_hours(station, max(start, date(year, 1, 1)), min(end, date(year, 12, 31))):
            # The stamp ends the slot: the one ending at 07:00 CET still belongs to the day before.
            day = (stamp - DAY_SHIFT - timedelta(minutes=1)).date()
            sums[day] = sums.get(day, 0.0) + mm
            slots[day] = slots.get(day, 0) + 1
        time.sleep(delay_s)
    return {day.isoformat(): round(sums[day], 1) for day in sums
            if slots[day] >= MIN_SLOTS and sums[day] <= MAX_DAY_MM}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/arso")
    parser.add_argument("--start", default="2015-01-01")
    parser.add_argument("--delay-s", type=float, default=0.5)
    parser.add_argument("--workers", type=int, default=3)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    start, today = date.fromisoformat(args.start), date.today()
    sites = live_sites(automatic_stations(args.start, today.isoformat()))
    todo = [s["code"] for s in sites if not (out / "rain" / f"{s['code']}.json").exists()]

    def fetch(code: str) -> str:
        values = daily(code, start, today - timedelta(days=1), args.delay_s)
        days = sorted(values)
        (out / "rain" / f"{code}.json").write_text(
            json.dumps({"code": code, "dates": days, "mm": [values[d] for d in days]}))
        return code

    with ThreadPoolExecutor(args.workers) as pool:
        for number, _ in enumerate(pool.map(fetch, todo), start=1):
            if number % 10 == 0:
                print(f"[{number}/{len(todo)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
