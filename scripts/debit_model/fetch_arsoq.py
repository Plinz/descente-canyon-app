"""Slovenian river gauges (ARSO, Agencija RS za okolje; public data, no key, source to be cited).

* stations: ``https://www.arso.gov.si/xml/vode/hidro_podatki_zadnji.xml`` (code, position, river,
  latest discharge): the stations in service. Closed stations have no published position;
* history: CSV export of the archive ``https://vode.arso.gov.si/hidarhiv/pov_arhiv_tab.php``
  (daily ``pretok``, m³/s), asked by river name and station code. Validated, published a year at a
  time (up to 2024-12-31 in December 2026);
* real time: ``https://www.arso.gov.si/vode/podatki/amp/H<code>_t_30.html``, hourly values of the
  last 30 days; a day is kept with [MIN_HOURS] hourly values. The days between the end of the
  archive and 30 days before the first run of this script are not published.

Outputs (``--output-dir``): ``sites.json`` (code, position, label, river, areaKm2) and
``series/<code>.json`` (same format as ``fetch_hubeau.py``: dates and litres per second). A run
keeps the real-time days of the earlier runs (``realtime-days.json``); the archive wins over them.
Basin areas: ``arso_station_areas.csv``, table 1 of the ARSO publication "Povratne dobe velikih in
malih pretokov" (November 2013), ``areaSource: "arso"``. Its stations with an empty area are karst
ones for which ARSO gives none: they, and [WRONG_DEM], get ``areaSource: "none"``. The stations
absent from the table get one from ``gauge_areas.py --fill`` (karst: the surface catchment can differ
widely from the real one). Resumable.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_arsoq.py
    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/gauge_areas.py \\
        --sites build/debit-model/arsoq/sites.json --work-dir build/debit-model/gauge-areas/slovenia \\
        --output build/debit-model/arsoq/dem-areas.json --fill --series-dir build/debit-model/arsoq/series
"""
from __future__ import annotations

import argparse
import csv
import html
import json
import re
import time
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ElementTree
from collections import defaultdict
from datetime import date
from pathlib import Path

from http_json import USER_AGENT

LIVE = "https://www.arso.gov.si/xml/vode/hidro_podatki_zadnji.xml"
ARCHIVE = "https://vode.arso.gov.si/hidarhiv/pov_arhiv_tab.php"
RECENT = "https://www.arso.gov.si/vode/podatki/amp/H{code}_t_30.html"
MIN_HOURS = 18
AREAS = Path(__file__).with_name("arso_station_areas.csv")
# Sora at Medvode II: the DEM snaps it to the Sava next to it.
WRONG_DEM = {"4209"}


def get_text(url: str, retries: int = 4) -> str | None:
    """Body of [url]; None for a missing page."""
    for attempt in range(retries):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=180) as response:
                return response.read().decode("utf-8-sig", errors="replace")
        except urllib.error.HTTPError as error:
            if error.code == 404:
                return None
            print(f"HTTP {error.code} {url[:140]}", flush=True)
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {url[:140]}", flush=True)
        time.sleep(10.0 * (attempt + 1))
    raise RuntimeError(url)


def archive_days(river: str, code: str, start: int) -> dict[str, float]:
    query = urllib.parse.urlencode({"p_vodotok": river, "p_postaja": code, "p_od_leto": start, "p_do_leto": date.today().year,
                                    "b_oddo_CSV": "Izvoz dnevnih vrednosti v CSV"})
    lines = (get_text(f"{ARCHIVE}?{query}") or "").splitlines()
    if not lines or not lines[0].startswith("Datum;"):
        return {}
    column = next((i for i, name in enumerate(lines[0].split(";")) if name.startswith("pretok")), None)
    if column is None:  # water level only
        return {}
    out = {}
    for line in lines[1:]:
        cells = line.split(";")
        if len(cells) > column and cells[column].strip():
            day, month, year = cells[0].split(".")[:3]
            value = float(cells[column])
            if value >= 0:
                out[f"{year}-{month}-{day}"] = value
    return out


def recent_days(code: str) -> dict[str, float]:
    page = get_text(RECENT.format(code=code))
    table = None if page is None else re.search(r'<table class="podatki">(.*?)</table>', page, re.S)
    if table is None:
        return {}
    rows = [[html.unescape(c).strip() for c in re.findall(r"<t[hd][^>]*>(.*?)</t[hd]>", row, re.S)]
            for row in re.findall(r"<tr[^>]*>(.*?)</tr>", table.group(1), re.S)]
    column = next((i for i, name in enumerate(rows[0]) if name.startswith("Pretok")), None) if rows else None
    if column is None:
        return {}
    hours: dict[str, dict[str, float]] = defaultdict(dict)
    for cells in rows[1:]:
        if len(cells) > column and re.fullmatch(r"\d+(\.\d+)?", cells[column]):
            day, month, rest = cells[0].split(".", 2)
            year, clock = rest.split()
            hours[f"{year}-{month}-{day}"][clock[:2]] = float(cells[column])
    today = date.today().isoformat()
    return {day: sum(v.values()) / len(v) for day, v in hours.items() if day < today and len(v) >= MIN_HOURS}


def area_of(code: str, official: dict[str, str]) -> dict:
    if official.get(code):
        return {"areaKm2": float(official[code]), "areaSource": "arso"}
    if code in official or code in WRONG_DEM:
        return {"areaKm2": None, "areaSource": "none"}
    return {"areaKm2": None}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/arsoq")
    parser.add_argument("--start", type=int, default=2000)
    parser.add_argument("--delay-s", type=float, default=0.7)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "history").mkdir(parents=True, exist_ok=True)
    (out / "series").mkdir(parents=True, exist_ok=True)

    feed = get_text(LIVE)
    (out / "live.xml").write_text(feed, encoding="utf-8")
    stations = ElementTree.fromstring(feed.encode("utf-8")).findall("postaja")
    previous = out / "realtime-days.json"
    live: dict[str, dict[str, float]] = json.loads(previous.read_text()) if previous.exists() else {}
    print(f"{len(stations)} stations in the real-time feed", flush=True)
    with AREAS.open(newline="") as table:
        official = {row["code"]: row["areaKm2"] for row in csv.DictReader(table)}
    sites, no_archive = [], []
    for number, station in enumerate(stations, start=1):
        code = station.get("sifra")
        river, place = (station.findtext("reka") or "").strip(), (station.findtext("merilno_mesto") or "").strip()
        history_file = out / "history" / f"{code}.json"
        if not history_file.exists():
            history_file.write_text(json.dumps(archive_days(river, code, args.start)))
            time.sleep(args.delay_s)
        history = json.loads(history_file.read_text())
        live.setdefault(code, {}).update(recent_days(code))
        time.sleep(args.delay_s)
        values = {**live[code], **history}
        if values:
            days = sorted(values)
            (out / "series" / f"{code}.json").write_text(
                json.dumps({"code_site": code, "dates": days, "q": [round(values[d] * 1000.0, 1) for d in days]}))
            if not history:
                no_archive.append(code)
            sites.append({"code": code, "latitude": float(station.get("wgs84_sirina")), "longitude": float(station.get("wgs84_dolzina")),
                          "label": f"{river} - {place}", "river": river, **area_of(code, official),
                          "historyEnd": max(history) if history else None, "realtime": bool(live[code])})
        if number % 25 == 0:
            print(f"[{number}/{len(stations)}] stations", flush=True)
    previous.write_text(json.dumps(live))
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} river gauges with a discharge series, {sum(1 for s in sites if s['realtime'])} with real-time days, "
          f"no archive for {len(no_archive)}: {','.join(no_archive)}", flush=True)


if __name__ == "__main__":
    main()
