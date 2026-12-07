"""Rain gauges of AEMET (Balearics, Andalusia and Canaries by default), without an API key.
AEMET allows reuse with the credit "© AEMET".

* history: the public mirror of the AEMET OpenData daily climate values
  ``https://huggingface.co/datasets/datania/aemet`` (``valores-climatologicos/<Y>/<m>/<d>.json``,
  all stations of a day, 3 to 4 days behind; ``estaciones/<code>.json``: positions). With an
  OpenData key the same values come from AEMET itself (``valores/climatologicos/diarios``);
* the days after it, what the server would read: the archive linked from AEMET's observation page
  (``/es/geojson/download/udat/udat_descarga_<stamp>.tar.gz``, the last 8 days of all stations,
  rebuilt during the day): ``diarios/pre6``, 6-hour sums stamped with the **start** of the period,
  and ``horarios/prec``, the hours of the last day stamped with their end (peninsula and Canaries
  each in local time).

The day of the climate values runs from 07 UTC to 07 UTC of the next day. A recent day is rebuilt
as 06:00 to 06:00 local time: the 6-hour sums stamped 06:00, 12:00 and 18:00 of the day and 00:00
of the next one, or, while that last one is not published, the hours 01:00 to 06:00
(2026-12-01 to 03: 24 of 25 wet station-days within 1 mm of the climate value).

"Ip" (a trace) is 0 mm; "Acum" (a total of several days) is left out. The mirror has no file for
115 days between 2025-09-16 and 2026-05-06: with an OpenData key (free, asked for at
``https://opendata.aemet.es/centrodedescargas/altaUsuario``) the missing days are read from AEMET
itself, ``valores/climatologicos/diarios/.../todasestaciones``, ``API_DAYS`` days at a time. The key
comes from ``AEMET_API_KEY`` (or ``--env-file`` with an ``AEMETKEY=`` line); it is sent as a header
and never printed.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<code>.json`` (dates, mm). The days of the mirror already read are kept in ``days/``:
resumable, and a new run reads the new days only.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_aemet.py [--env-file .env-dc]
"""
from __future__ import annotations

import argparse
import io
import json
import os
import re
import tarfile
import time
import urllib.error
import urllib.request
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from datetime import date, timedelta
from pathlib import Path

from http_json import USER_AGENT

MIRROR = "https://huggingface.co/datasets/datania/aemet/resolve/main"
AEMET = "https://www.aemet.es"
API = "https://opendata.aemet.es/opendata/api"
API_DAYS = 15  # the longest period of one request for all stations
OBSERVATIONS = f"{AEMET}/es/eltiempo/observacion/ultimosdatos?k=bal&w=2&datos=det&x=d01&f=pre_0024"
# The same province is spelt in several ways.
PROVINCES = ["ILLES BALEARS", "BALEARES", "LAS PALMAS", "SANTA CRUZ DE TENERIFE", "STA. CRUZ DE TENERIFE",
             "ALMERIA", "CADIZ", "CORDOBA", "GRANADA", "HUELVA", "JAEN", "MALAGA", "SEVILLA"]
# Real days above 400 mm happen: only drop what no gauge can have measured (the rest is checked
# against the neighbours, ``meteoswiss._saih_quality``).
MAX_DAY_MM = 1000.0
# The three 6-hour sums of a day that start on it; the fourth starts at 00:00 of the next one.
DAY_STAMPS = ("06", "12", "18")
NIGHT_HOURS = ("01", "02", "03", "04", "05", "06")


def fetch(url: str, retries: int = 6) -> bytes | None:
    """The content of [url]; None when it does not exist."""
    for attempt in range(retries):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=120) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            if error.code == 404:
                return None
            print(f"HTTP {error.code} {url[:140]}", flush=True)
            if error.code == 429:
                time.sleep(120)
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {url[:140]}", flush=True)
        time.sleep(10.0 * (attempt + 1))
    raise RuntimeError(url[:300])


def amount(text) -> float | None:
    if text == "Ip":
        return 0.0
    try:
        value = float(str(text).replace(",", "."))
    except ValueError:
        return None
    return round(value, 1) if 0.0 <= value <= MAX_DAY_MM else None


def mirror_day(day: date, provinces: set[str], folder: Path) -> None:
    target = folder / f"{day.isoformat()}.json"
    if target.exists():
        return
    content = fetch(f"{MIRROR}/valores-climatologicos/{day:%Y/%m/%d}.json")
    if content is None:  # not published yet
        return
    values = {}
    for row in json.loads(content):
        if row.get("provincia") in provinces:
            value = amount(row.get("prec"))
            if value is not None:
                values[row["indicativo"]] = value
    target.write_text(json.dumps(values))


def api_key(env_file: str | None) -> str | None:
    if env_file:
        for line in Path(env_file).read_text().splitlines():
            name, _, value = line.partition("=")
            if name.strip() == "AEMETKEY":
                return value.strip().strip("\"'") or None
    return os.environ.get("AEMET_API_KEY")


def api_json(url: str, key: str | None, retries: int = 5) -> object:
    """The JSON of an OpenData answer (served as ISO-8859-15)."""
    headers = {"User-Agent": USER_AGENT, **({"api_key": key} if key else {})}
    for attempt in range(retries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=120) as response:
                content = response.read()
            try:
                return json.loads(content.decode("utf-8"))
            except UnicodeDecodeError:
                return json.loads(content.decode("iso-8859-15"))
        except urllib.error.HTTPError as error:
            if error.code == 401:
                raise SystemExit("AEMET refuses the API key") from None
            print(f"HTTP {error.code} {url[:140]}", flush=True)
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {url[:140]}", flush=True)
        time.sleep(30.0 * (attempt + 1))
    raise RuntimeError(url[:200])


def fill_from_opendata(missing: list[date], key: str, provinces: set[str], folder: Path) -> None:
    """Write the days of [missing] the way [mirror_day] does, from AEMET itself."""
    pending = sorted(missing)
    filled = 0
    while pending:
        first = pending[0]
        period = [d for d in pending if (d - first).days < API_DAYS]
        pending = pending[len(period):]
        answer = api_json(f"{API}/valores/climatologicos/diarios/datos/fechaini/{first}T00%3A00%3A00UTC"
                          f"/fechafin/{period[-1]}T23%3A59%3A59UTC/todasestaciones", key)
        if answer.get("estado") == 401:
            raise SystemExit("AEMET refuses the API key")
        if answer.get("estado") != 200:
            print(f"{first} to {period[-1]}: {answer.get('estado')} {answer.get('descripcion')}", flush=True)
        else:
            days: dict[str, dict[str, float]] = defaultdict(dict)
            for row in api_json(answer["datos"], None):
                value = amount(row.get("prec")) if row.get("provincia") in provinces else None
                if value is not None:
                    days[row["fecha"]][row["indicativo"]] = value
            for day in period:
                if days.get(day.isoformat()):
                    (folder / f"{day.isoformat()}.json").write_text(json.dumps(days[day.isoformat()]))
                    filled += 1
        time.sleep(3.0)
    print(f"{filled} of {len(missing)} missing days read from AEMET OpenData", flush=True)


def total(parts: list[dict[str, float] | None]) -> dict[str, float] | None:
    """{station: sum} of the stations present in every part; None when a part is missing."""
    if any(part is None for part in parts):
        return None
    return {code: round(sum(part[code] for part in parts), 1) for code in set(parts[0]).intersection(*parts[1:])}


def recent_days() -> dict[str, dict[str, float]]:
    """{day: {station: mm}} of the complete days of AEMET's archive of the last observations."""
    page = fetch(OBSERVATIONS).decode("latin-1")
    link = re.search(r"/es/geojson/download/udat/udat_descarga_\d+\.tar\.gz", page)
    if link is None:
        raise RuntimeError("no download link on the observation page")
    six: dict[tuple[str, str], dict[str, float]] = defaultdict(dict)
    hourly: dict[tuple[str, str], dict[str, float]] = defaultdict(dict)
    with tarfile.open(fileobj=io.BytesIO(fetch(AEMET + link.group(0))), mode="r:gz") as archive:
        for member in archive:
            found = re.search(r"(diarios/pre6|horarios/prec)/[^/]*_(\d{8})T(\d\d)\d{4}[+-]\d{4}_\d+\.geojson$",
                              member.name)
            if found is None or not member.isfile():
                continue
            kind, day, hour = found.groups()
            parts, name = (six, "pre6") if kind == "diarios/pre6" else (hourly, "PREC")
            for feature in json.load(archive.extractfile(member))["features"]:
                value = feature["properties"].get(name)
                if isinstance(value, (int, float)) and value >= 0:
                    parts[day, hour][feature["properties"]["IDEMA"]] = value
    result = {}
    for stamp in sorted({day for day, _ in six}):
        day = date(int(stamp[:4]), int(stamp[4:6]), int(stamp[6:]))
        following = f"{day + timedelta(days=1):%Y%m%d}"
        night = six.get((following, "00")) or total([hourly.get((following, hour)) for hour in NIGHT_HOURS])
        values = total([six.get((stamp, hour)) for hour in DAY_STAMPS] + [night])
        if values:
            result[day.isoformat()] = {code: mm for code, mm in values.items() if mm <= MAX_DAY_MM}
    return result


def degrees(text: str) -> float:
    """"405729N" = 40° 57' 29" north."""
    found = re.fullmatch(r"(\d{2,3})(\d\d)(\d\d)([NSEW])", text)
    if found is None:
        raise ValueError(f"coordinate {text!r}")
    whole, minutes, seconds, side = found.groups()
    value = int(whole) + int(minutes) / 60 + int(seconds) / 3600
    return round(-value if side in "SW" else value, 6)


def station(code: str) -> dict | None:
    content = fetch(f"{MIRROR}/estaciones/{code}.json")
    if content is None:
        return None
    found = json.loads(content)
    found = found[0] if isinstance(found, list) else found
    return {"code": code, "latitude": degrees(found["latitud"]), "longitude": degrees(found["longitud"]),
            "altitude": float(found["altitud"]) if found.get("altitud") else None, "label": found["nombre"],
            "province": found.get("provincia")}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/aemet")
    parser.add_argument("--start", default="2015-01-01")
    parser.add_argument("--provinces", nargs="+", default=PROVINCES)
    parser.add_argument("--workers", type=int, default=4)
    parser.add_argument("--env-file", help="file with an AEMETKEY= line (see the module docstring)")
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "days").mkdir(parents=True, exist_ok=True)
    (out / "rain").mkdir(exist_ok=True)

    start = date.fromisoformat(args.start)
    days = [start + timedelta(days=n) for n in range((date.today() - start).days)]
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        for number, _ in enumerate(pool.map(lambda d: mirror_day(d, set(args.provinces), out / "days"), days), start=1):
            if number % 250 == 0:
                print(f"[{number}/{len(days)}] days", flush=True)

    key = api_key(args.env_file)
    if key:
        latest = max(path.stem for path in (out / "days").glob("*.json"))
        missing = [d for d in days if d.isoformat() < latest and not (out / "days" / f"{d.isoformat()}.json").exists()]
        fill_from_opendata(missing, key, set(args.provinces), out / "days")

    series: dict[str, dict[str, float]] = defaultdict(dict)
    for path in sorted((out / "days").glob("*.json")):
        for code, value in json.loads(path.read_text()).items():
            series[code][path.stem] = value
    history_end = max(path.stem for path in (out / "days").glob("*.json"))
    recent = recent_days()
    for day, values in recent.items():
        for code, value in values.items():
            if code in series and day > history_end and day < date.today().isoformat():
                series[code][day] = value
    print(f"history up to {history_end}, recent days {sorted(recent)[:1]} to {sorted(recent)[-1:]}", flush=True)

    sites = []
    for code, values in sorted(series.items()):
        site = station(code)
        if site is None:
            print(f"no position for {code}", flush=True)
            continue
        found = sorted(values)
        (out / "rain" / f"{code}.json").write_text(
            json.dumps({"code": code, "dates": found, "mm": [values[d] for d in found]}))
        sites.append(site)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"done: {len(sites)} gauges", flush=True)


if __name__ == "__main__":
    main()
