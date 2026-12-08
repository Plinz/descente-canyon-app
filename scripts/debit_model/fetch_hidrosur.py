"""River and rain gauges of the Red Hidrosur (Mediterranean basins of Andalusia, Junta de
Andalucía), no account. Its legal notice states no licence; reuse was cleared with them as long as
the app is free (2026-12-07). Credit "Red Hidrosur, Junta de Andalucía".

Source: ``https://www.redhidrosurmedioambiente.es/saih/``.

* ``listado/estaciones``: the stations and their positions (ETRS89, UTM 30N);
* ``datos/a/la/carta`` (POST): daily values of every station of one sensor family (``tipo`` ``P``
  rain, ``R`` river) for up to about a year, one row per sensor and day. A longer period answers an
  empty table;
* rain (mm): hours stamped 01:00 to 24:00, the local calendar day;
* the answer also holds the day before the period asked, cut short: left out;
* river: the column named "Caudal Medio (m3/s)" holds in fact the **volume of the day in m³** (the
  sum of the hourly mean discharges times 3600; checked against the hourly table). Mean discharge =
  value / 86400. A day with more than ``MAX_ERROR`` % of errors is left out;
* **basin areas**: neither the station sheets nor the CEDEX Anuario de Aforos give one, so
  ``RIVERS`` holds areas computed from the relief (``areaSource: "dem"``), reviewed station by
  station: ``gauge_areas.py`` and ``gauge_areas_burned.py`` (OpenStreetMap rivers burned in, gauge
  snapped to its river's line) on GLO-90, December 2026. The two agree within 20 % for most
  stations; the river-named value is kept when they do not. None: Paredones (a canal), Jerez (tidal
  reach, three times the flow of the gauge upstream), Malagón (flow impossible for its basin) and
  Álamo (no matching stream). On the Guadalquivir gauges of known area the method is off by 4 %
  (median), 79 % within 20 %, 94 % within a factor 2.

Rain is **zero-filled** by the site before a station existed and during outages: runs of more than
``MAX_DRY_DAYS`` days of zeros are dropped, then the months a gauge reads nothing while its
neighbours collect rain (``fetch_lrec.silent_months``). Implausible discharges are dropped as in
``fetch_saih_guadalquivir.py`` (``plausible``); a river that always reads 0 is left out.

Outputs (``--output-dir``): ``sites.json`` + ``series/<station>.json`` (same format as
``fetch_hubeau.py``: dates and litres per second), ``rain_sites.json`` + ``rain/<station>.json``
(dates, mm). Resumable: the past years already read are kept in ``raw/``.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_hidrosur.py
"""
from __future__ import annotations

import argparse
import html
import http.cookiejar
import json
import re
import time
import urllib.parse
import urllib.request
from collections import defaultdict
from datetime import date, datetime
from pathlib import Path

from rasterio.warp import transform

from fetch_lrec import silent_months
from fetch_saih_guadalquivir import plausible
from http_json import USER_AGENT

SITE = "https://www.redhidrosurmedioambiente.es/saih"
FORM = f"{SITE}/datos/a/la/carta"
MAX_DAY_MM = 400.0
MAX_ERROR = 10.0
MAX_DRY_DAYS = 150
# station: (river, basin area in km² or None), see the module docstring.
RIVERS = {
    "9": ("Hozgarganta", 227), "11": ("Guadiaro", 612), "13": ("Genal", 162), "34": ("Canal de Paredones", None),
    "38": ("Guadalhorce", 2829), "43": ("Benamargosa", 181), "46": ("Guadalhorce", 2726), "58": ("Adra", 525),
    "69": ("Guadalfeo", 179), "73": ("Guadalfeo", 531), "74": ("Ízbor", 289), "85": ("Almanzora", 1079),
    "86": ("Almanzora", 245), "90": ("Andarax", 504), "103": ("Guadiaro", 473), "104": ("Grande", 78),
    "106": ("Campanillas", 161), "127": ("Guadalhorce", 748), "128": ("Turón", 222), "129": ("Guadalteba", 201),
    "130": ("Guadalhorce", 337), "167": ("Trevélez", 77), "212": ("Guadalete", None), "214": ("Álamo", None),
    "219": ("Guadalete", 2420), "220": ("Guadalete", 2513), "224": ("Ubrique", 118), "302": ("Chanza", 322),
    "303": ("Albahacar", 119), "304": ("Malagón", None), "305": ("Cobica", 101), "308": ("Odiel", 890),
    "309": ("Oraque", 266), "310": ("Odiel", 2066), "312": ("Tinto", 770), "314": ("Jarrama", 170),
}


def number(text: str) -> float | None:
    """"1.720,80" = 1720.8."""
    return float(text.replace(".", "").replace(",", ".")) if re.fullmatch(r"-?[\d.]+(,\d+)?", text) else None


def coordinate(text: str) -> float | None:
    """The list writes both "357340,00" and "324643.00"."""
    value = number(text) if "," in text else (float(text) if re.fullmatch(r"\d+(\.\d+)?", text) else None)
    return value if value is not None and 1e5 < value < 5e6 else None


def table_rows(page: str) -> list[list[str]]:
    return [[re.sub(r"<[^>]+>|\s+", " ", html.unescape(cell)).strip()
             for cell in re.findall(r"(?s)<t[dh][^>]*>(.*?)</t[dh]>", row)]
            for row in re.findall(r"(?s)<tr[^>]*>(.*?)</tr>", page)]


def open_url(opener, url: str, form: dict | None = None, retries: int = 5) -> str:
    data = urllib.parse.urlencode(form).encode() if form else None
    for attempt in range(retries):
        try:
            with opener.open(url, data, timeout=300) as response:
                return response.read().decode("utf-8", "replace")
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {url}", flush=True)
            time.sleep(20.0 * (attempt + 1))
    raise RuntimeError(url)


def stations(opener) -> dict[str, dict]:
    """{station number: label, province, position} of the station list."""
    found = {}
    for row in table_rows(open_url(opener, f"{SITE}/listado/estaciones")):
        if len(row) > 6 and row[0].isdigit() and coordinate(row[4]) and coordinate(row[5]):
            found[row[0]] = {"label": row[1], "province": row[2], "x": coordinate(row[4]), "y": coordinate(row[5]),
                             "altitude": number(row[6])}
    longitudes, latitudes = transform("EPSG:25830", "EPSG:4326", [s["x"] for s in found.values()],
                                      [s["y"] for s in found.values()])
    for station, longitude, latitude in zip(found.values(), longitudes, latitudes):
        station["longitude"], station["latitude"] = round(longitude, 6), round(latitude, 6)
    return found


def year_rows(opener, kind: str, year: int) -> list[list[str]]:
    """The data rows of every station of sensor family [kind] over [year]."""
    def ask(first: str, last: str) -> list[list[str]]:
        form = {"datepickerini": f"{first} 00:00", "datepickerfin": f"{last} 00:00", "agrupacion": "1",
                "provincia": "", "subsistema": "", "tipoestacion": "", "estacion": "", "tipo": kind, "sensor": ""}
        return [row for row in table_rows(open_url(opener, FORM, form)) if len(row) >= 6 and row[0].isdigit()]

    # The end date is left out of the answer. Two halves when a whole year is refused.
    rows = ask(f"01/01/{year}", f"01/01/{year + 1}")
    return rows or ask(f"01/01/{year}", f"01/07/{year}") + ask(f"01/07/{year}", f"01/01/{year + 1}")


def history(opener, kind: str, raw: Path, start_year: int, delay_s: float) -> dict[str, dict[str, dict[str, float]]]:
    """{station: {sensor: {day: value}}}; river days with too many errors are left out."""
    series: dict[str, dict[str, dict[str, float]]] = defaultdict(lambda: defaultdict(dict))
    today = date.today()
    for year in range(start_year, today.year + 1):
        cache = raw / f"{kind}-{year}.json"
        if cache.exists() and year < today.year - (1 if today.month == 1 else 0):
            rows = json.loads(cache.read_text())
        else:
            rows = year_rows(opener, kind, year)
            if rows:
                cache.write_text(json.dumps(rows, ensure_ascii=False))
            time.sleep(delay_s)
        for row in rows:
            day = datetime.strptime(row[3], "%d/%m/%y").date()
            # The table also holds the day before the period asked, cut short: it is the full day of
            # the year before's answer that counts.
            if day.year != year:
                continue
            if kind == "P":  # station, name, sensor, day, sensor name, mm
                value = number(row[5]) if re.match(r"PLUVI|PRECIPITACI[OÓ]N$", row[4]) else None
            else:  # station, name, sensor, day, volume (m³), % of errors
                error = number(row[5])
                value = number(row[4]) if error is None or error <= MAX_ERROR else None
            if value is not None and day < today:
                series[row[0]][row[2]][day.isoformat()] = value
        print(f"{kind} {year}: {len(rows)} rows", flush=True)
    # The sensor with the longest series stands for the station.
    return {station: max(sensors.items(), key=lambda item: len(item[1])) for station, sensors in series.items()}


def without_long_zeros(values: dict[str, float]) -> dict[str, float]:
    """[values] without the runs of more than ``MAX_DRY_DAYS`` consecutive zeros."""
    kept: dict[str, float] = {}
    run: list[str] = []
    for day in [*sorted(values), None]:
        if day is not None and values[day] == 0.0:
            run.append(day)
            continue
        if len(run) <= MAX_DRY_DAYS:
            kept.update(dict.fromkeys(run, 0.0))
        run = []
        if day is not None:
            kept[day] = values[day]
    return kept


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/hidrosur")
    parser.add_argument("--start-year", type=int, default=1995)
    parser.add_argument("--delay-s", type=float, default=2.0)
    args = parser.parse_args()
    out = Path(args.output_dir)
    for folder in ("raw", "series", "rain"):
        (out / folder).mkdir(parents=True, exist_ok=True)

    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    opener.addheaders = [("User-Agent", USER_AGENT)]
    found = stations(opener)
    print(f"{len(found)} stations listed", flush=True)
    open_url(opener, FORM)

    rain = {}
    for code, (_, values) in history(opener, "P", out / "raw", args.start_year, args.delay_s).items():
        kept = without_long_zeros({day: round(v, 1) for day, v in values.items() if 0.0 <= v <= MAX_DAY_MM})
        if code in found and kept:
            rain[code] = kept
    gauges = [{"code": code, "latitude": s["latitude"], "longitude": s["longitude"], "altitude": s["altitude"],
               "label": s["label"]} for code, s in found.items() if code in rain]
    silent = silent_months(rain, gauges)
    for code, values in rain.items():
        days = sorted(day for day in values if (code, day[:7]) not in silent)
        (out / "rain" / f"{code}.json").write_text(
            json.dumps({"code": code, "dates": days, "mm": [values[d] for d in days]}))
    (out / "rain_sites.json").write_text(json.dumps(gauges, ensure_ascii=False, indent=0))
    print(f"{len(gauges)} rain gauges, {len(silent)} silent station-months dropped", flush=True)

    sites = []
    for code, (sensor, volumes) in history(opener, "R", out / "raw", args.start_year, args.delay_s).items():
        if code not in found:
            continue
        station = found[code]
        river, area = RIVERS.get(code, (re.sub(r"\(.*?\)", " ", station["label"]).strip().title(), None))
        values = plausible({day: v / 86400.0 for day, v in volumes.items()}, area)
        if not values or max(values.values()) == 0.0:  # nothing, or a sensor that never moved
            continue
        days = sorted(values)
        (out / "series" / f"{code}.json").write_text(
            json.dumps({"code_site": code, "dates": days, "q": [round(values[d] * 1000.0, 1) for d in days]}))
        sites.append({"code": code, "latitude": station["latitude"], "longitude": station["longitude"],
                      "label": station["label"], "river": river, "areaKm2": area,
                      **({"areaSource": "dem"} if area else {}), "signal": sensor})
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"done: {len(sites)} river gauges ({sum(1 for s in sites if s['areaKm2'])} with a basin area), "
          f"{len(gauges)} rain gauges", flush=True)


if __name__ == "__main__":
    main()
