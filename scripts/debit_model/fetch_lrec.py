"""Rain gauges of the Laboratório Regional de Engenharia Civil (LREC, Madeira), no key. The site
states no licence; reuse for this free app was cleared by e-mail (2026-12-07). Credit "LREC".

Source: the page ``https://www.lrec.pt/index.php/mapas/DadosMeteorologicos``.

* the station list is its drop-down (``P<n> - <name>``);
* ``POST …/obterSensoresPorEstacaoEAno`` (``estacao_id``, ``ano``): the sensors with data that
  year, ``sp`` is rain;
* ``POST …/obterDadosExportacao`` (``estacao_id``, ``sensor=sp``, ``data_inicial``,
  ``data_final`` as dd-mm-yyyy of the same year): a spreadsheet (Data, Hora, Precipitação in mm),
  10-minute steps recently, hourly ones in the oldest years. A past year asked up to 31-12 is cut
  at the current time of day, so its last day is often lost.

A value is stamped with the end of its step; the days are local calendar days. A day is kept with
at least ``MIN_HOURS`` hours of values, and dropped when one value exceeds ``MAX_STEP_MM`` (the
oldest years hold spikes of about 1000 mm).

Two checks on top, from the data of 2015-2026:

* ``BROKEN`` stations are left out (P49, Parque Ecológico do Funchal: up to five times the rain of
  its neighbours, 48 days above 80 mm while they had less than 8);
* a silent gauge reads 0: a month of a station is dropped when it holds less than
  ``SILENT_SHARE`` of what its ``NEIGHBOURS`` nearest stations collected on the same days (their
  median), if that is at least ``SILENT_FROM_MM``.

The page publishes **no coordinates**: the positions are fitted from where it draws the stations on
its map, on the stations named after a known place (about 1 km of error, marked ``approximate`` in
``rain_sites.json``).

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<station>.json`` (dates, mm). The past years already read are kept in ``years/``: resumable,
and a new run reads the current year only.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_lrec.py
"""
from __future__ import annotations

import argparse
import html
import io
import json
import math
import re
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from collections import defaultdict
from datetime import date, datetime, timedelta
from pathlib import Path
from statistics import median

import numpy as np

from http_json import USER_AGENT

BASE = "https://www.lrec.pt/index.php/mapas"
MIN_HOURS = 22
MAX_STEP_MM = 100.0
MAX_DAY_MM = 400.0
BROKEN = {"73"}
NEIGHBOURS = 6
SILENT_SHARE = 0.03
SILENT_FROM_MM = 40.0
# Station id: rough position of the place it is named after, to place the page's map.
KNOWN_PLACES = {"71": (32.866, -17.170), "69": (32.752, -17.202), "34": (32.797, -17.043),
                "29": (32.823, -17.103), "45": (32.741, -16.739), "16": (32.720, -16.965),
                "65": (32.756, -17.055), "28": (32.833, -16.906), "79": (32.812, -17.253),
                "33": (32.680, -17.100)}


def fetch(url: str, form: dict | None = None, retries: int = 5) -> bytes | None:
    """The answer of [url]; None on a server error, which is how the site says "no data that year"."""
    data = urllib.parse.urlencode(form).encode() if form else None
    for attempt in range(retries):
        try:
            request = urllib.request.Request(url, data=data, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=180) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            if error.code == 500 and form:
                return None
            print(f"HTTP {error.code} {url} {form}", flush=True)
            time.sleep(15.0 * (attempt + 1))
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {url} {form}", flush=True)
            time.sleep(15.0 * (attempt + 1))
    raise RuntimeError(f"{url} {form}")


def sheet_rows(content: bytes) -> list[list[str]]:
    """The cells of the first sheet of a spreadsheet, as texts."""
    with zipfile.ZipFile(io.BytesIO(content)) as book:
        strings = []
        if "xl/sharedStrings.xml" in book.namelist():
            for item in re.findall(r"(?s)<si>(.*?)</si>", book.read("xl/sharedStrings.xml").decode()):
                strings.append(html.unescape("".join(re.findall(r"(?s)<t[^>]*>(.*?)</t>", item))))
        sheet = book.read("xl/worksheets/sheet1.xml").decode()
    rows = []
    for row in re.findall(r"(?s)<row[^>]*>(.*?)</row>", sheet):
        cells = []
        for attributes, body in re.findall(r"(?s)<c ([^>]*?)(?:/>|>(.*?)</c>)", row):
            value = re.search(r"<v>(.*?)</v>", body or "")
            if value is None:
                text = re.search(r"(?s)<t[^>]*>(.*?)</t>", body or "")
                cells.append(html.unescape(text.group(1)) if text else "")
            else:
                cells.append(strings[int(value.group(1))] if 't="s"' in attributes else value.group(1))
        rows.append(cells)
    return rows


def daily(rows: list[list[str]]) -> dict[str, float]:
    """{day: mm} of the complete, plausible days of an export."""
    sums: dict[str, float] = defaultdict(float)
    hours: dict[str, set[int]] = defaultdict(set)
    spikes = set()
    for cells in rows:
        if len(cells) < 3:
            continue
        try:
            end = datetime.fromisoformat(f"{cells[0]} {cells[1]}")
            value = float(cells[2].replace(",", "."))
        except ValueError:
            continue
        # Stamps run a few seconds around the step: 00:00:33 still closes the previous day.
        moment = end - timedelta(minutes=5)
        day = moment.date().isoformat()
        if not 0.0 <= value <= MAX_STEP_MM:
            spikes.add(day)
            continue
        sums[day] += value
        hours[day].add(moment.hour)
    return {day: round(total, 1) for day, total in sums.items()
            if len(hours[day]) >= MIN_HOURS and day not in spikes and total <= MAX_DAY_MM}


def stations() -> list[dict]:
    """The stations of the page that are both in its drop-down and on its map, with a fitted position."""
    page = re.sub(r"(?s)<!--.*?-->", "", fetch(f"{BASE}/DadosMeteorologicos").decode())
    names = {code: html.unescape(name).strip()
             for code, name in re.findall(r'<option value="(\d+)"[^>]*>(P\d+ - [^<]+)', page)}
    drawn = {code: (float(x), float(y)) for x, y, code in re.findall(
        r'left:\s*([\d.]+)%;\s*top:\s*([\d.]+)%;"\s*data-tooltip="[^"]*"\s*data-id="(\d+)"', page)}
    known = [code for code in KNOWN_PLACES if code in drawn]
    if len(known) < 6:
        raise RuntimeError("the map of the page changed: not enough known stations on it")
    fit, *_ = np.linalg.lstsq(np.array([[*drawn[code], 1] for code in known]),
                              np.array([KNOWN_PLACES[code] for code in known]), rcond=None)
    for code in sorted(set(names) - set(drawn), key=int):
        print(f"not on the map, left out: {names[code]}", flush=True)
    result = []
    for code in sorted(set(names) & set(drawn), key=int):
        latitude, longitude = np.array([*drawn[code], 1]) @ fit
        result.append({"code": code, "latitude": round(float(latitude), 4), "longitude": round(float(longitude), 4),
                       "altitude": None, "label": names[code], "approximate": True})
    return result


def year_values(code: str, year: int, delay_s: float) -> dict[str, float]:
    sensors = fetch(f"{BASE}/obterSensoresPorEstacaoEAno", {"estacao_id": code, "ano": year})
    time.sleep(delay_s)
    try:
        if sensors is None or "sp" not in json.loads(sensors):
            return {}
    except ValueError:
        return {}
    end = min(date(year, 12, 31), date.today())
    content = fetch(f"{BASE}/obterDadosExportacao", {"estacao_id": code, "sensor": "sp",
                    "data_inicial": f"01-01-{year}", "data_final": f"{end:%d-%m-%Y}"})
    time.sleep(delay_s)
    if content is None or not content.startswith(b"PK"):  # an HTML page or "Database Error": no data
        print(f"no spreadsheet for station {code} in {year}", flush=True)
        return {}
    today = date.today().isoformat()
    return {day: mm for day, mm in daily(sheet_rows(content)).items() if day < today}


def silent_months(series: dict[str, dict[str, float]], sites: list[dict]) -> set[tuple[str, str]]:
    """(station, "yyyy-mm") of the months a station reads nothing while its neighbours collect rain."""
    position = {s["code"]: (s["latitude"], s["longitude"] * 0.84) for s in sites}  # 0.84 = cos(32.75°)
    found = set()
    for code, values in series.items():
        near = sorted((other for other in series if other != code),
                      key=lambda other: math.dist(position[code], position[other]))[:NEIGHBOURS]
        months: dict[str, list[float]] = defaultdict(lambda: [0.0, 0.0])
        for day, value in values.items():
            around = [series[other][day] for other in near if day in series[other]]
            if around:
                months[day[:7]][0] += value
                months[day[:7]][1] += median(around)
        found.update((code, month) for month, (own, around) in months.items()
                     if around >= SILENT_FROM_MM and own < SILENT_SHARE * around)
    return found


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/lrec")
    parser.add_argument("--start-year", type=int, default=2015)
    parser.add_argument("--delay-s", type=float, default=1.0)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "years").mkdir(parents=True, exist_ok=True)
    (out / "rain").mkdir(exist_ok=True)

    found = [site for site in stations() if site["code"] not in BROKEN]
    print(f"{len(found)} stations", flush=True)
    series: dict[str, dict[str, float]] = {}
    for number, site in enumerate(found, start=1):
        code = site["code"]
        values: dict[str, float] = {}
        for year in range(args.start_year, date.today().year + 1):
            cache = out / "years" / f"{code}-{year}.json"
            if year < date.today().year and cache.exists():
                values.update(json.loads(cache.read_text()))
                continue
            read = year_values(code, year, args.delay_s)
            if read:  # an empty year is asked again: it may have been a passing failure
                cache.write_text(json.dumps(read))
            values.update(read)
        if values:
            series[code] = values
        print(f"[{number}/{len(found)}] {site['label']}: {len(values)} days", flush=True)

    silent = silent_months(series, found)
    for code, values in series.items():
        days = sorted(day for day in values if (code, day[:7]) not in silent)
        (out / "rain" / f"{code}.json").write_text(
            json.dumps({"code": code, "dates": days, "mm": [values[d] for d in days]}))
    for stale in (out / "rain").glob("*.json"):
        if stale.stem not in series:
            stale.unlink()
    sites = [site for site in found if site["code"] in series]
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"done: {len(sites)} gauges, {len(silent)} silent station-months dropped", flush=True)


if __name__ == "__main__":
    main()
