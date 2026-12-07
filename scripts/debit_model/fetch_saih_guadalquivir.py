"""River and rain gauges of SAIH Guadalquivir (Confederación Hidrográfica del Guadalquivir), no
account. Its legal notice allows reproduction with the source cited: "SAIH Guadalquivir, C.H.
Guadalquivir". The history is published as "not validated".

* history: the web form ``https://www.chguadalquivir.es/saih/DatosHistoricos.aspx`` (ASP.NET):
  choose a point (post back), add one of its signals, repeat, then list. A daily list holds at most
  170 days; many signals fit in one list. Daily discharge is the mean of the day (m³/s), daily rain
  the sum of the hours 00:00 to 23:00 of the local day;
* river gauges: the signals "CAUDAL RIO|ARROYO …" (releases, canals and intakes are left out); rain
  gauges: the signals ``<point>_202``;
* positions: the PDF list of the control points (UTM 30N, ETRS89);
* basin areas: SAIH gives none; the CEDEX Anuario de Aforos page of the gauging station of the same
  river within ``AREA_MATCH_M`` (station numbers 5xxx). The six without one get an area computed
  from the relief (``DEM_AREAS``, ``areaSource: "dem"``; ``gauge_areas.py`` and
  ``gauge_areas_burned.py``). The computed areas contradict the CEDEX one by more than half at
  A22, A39, A41, A45, A51, A63 and A70: the CEDEX value is kept, to be watched.

The series are raw. A daily discharge is dropped when it is above ``MAX_SPECIFIC_Q`` m³/s per km²
of the basin, or above five times the 99.9th percentile of its station and 50 m³/s (sensor faults
reach millions of m³/s). Rain: ``BROKEN_RAIN`` points are left out (B02, no relation with its
neighbours), and the months a gauge reads nothing while its neighbours collect rain are dropped
(``fetch_lrec.silent_months``). Watch A44 (Aguascebas Grande): odd values from 2010 to 2013.

Outputs (``--output-dir``): ``sites.json`` + ``series/<point>.json`` (same format as
``fetch_hubeau.py``: dates and litres per second), ``rain_sites.json`` + ``rain/<point>.json``
(dates, mm). Resumable: the blocks of 170 days already read are kept in ``raw/``, the recent ones
are read again.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_saih_guadalquivir.py
"""
from __future__ import annotations

import argparse
import hashlib
import html
import http.cookiejar
import json
import math
import re
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
import zlib
from collections import defaultdict
from datetime import date, datetime, timedelta
from pathlib import Path

from rasterio.warp import transform

from fetch_lrec import silent_months
from http_json import USER_AGENT

SITE = "https://www.chguadalquivir.es/saih"
FORM = f"{SITE}/DatosHistoricos.aspx"
POINT_LIST = f"{SITE}/Doc/Listado_puntos_de_control.pdf"
CEDEX = "https://ceh.cedex.es/anuarioaforos/afo/estaf-datos.asp?indroea={}"
CEDEX_NUMBERS = range(5001, 5251)
PREFIX = "ctl00$ContentPlaceHolder1$"
BLOCK_DAYS = 170
BATCH = 24
MAX_DAY_MM = 400.0
AREA_MATCH_M = 2000.0
MAX_SPECIFIC_Q = 3.0  # m³/s per km², mean of a day
BROKEN_RAIN = {"B02"}
DEM_AREAS = {"A18": 1748, "A25": 926, "A38": 13, "A47": 69, "I11": 30174, "I50": 1662}  # km²
RIVER_SIGNAL = re.compile(r"CAUDAL (?:RIO|RÍO|ARROYO) (.+?) \(m")


def fetch(url: str, retries: int = 5) -> bytes | None:
    for attempt in range(retries):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=120) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            if error.code in (404, 500):
                return None
            print(f"HTTP {error.code} {url}", flush=True)
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {url}", flush=True)
        time.sleep(10.0 * (attempt + 1))
    raise RuntimeError(url)


class Form:
    """The history form and the state of its last page."""

    def __init__(self, delay_s: float) -> None:
        self.delay_s = delay_s
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.opener.addheaders = [("User-Agent", USER_AGENT)]
        self.page = self.opener.open(FORM, timeout=120).read().decode("utf-8", "replace")

    def options(self, name: str, page: str | None = None) -> list[tuple[str, str]]:
        found = re.search(rf'(?s)<select[^>]*name="ctl00\$ContentPlaceHolder1\${name}"[^>]*>(.*?)</select>',
                          page or self.page)
        if found is None:
            return []
        return [(html.unescape(value), html.unescape(text).strip())
                for value, text in re.findall(r'<option[^>]*value="([^"]*)"[^>]*>([^<]*)', found.group(1))]

    def post(self, point: str, signal: str, extra: dict, start: date | None = None, end: date | None = None) -> str:
        """The answer to the form; does not change the state."""
        data = dict(re.findall(r'<input type="hidden" name="(__\w+)" id="\w+" value="([^"]*)"', self.page))
        data.update({"__EVENTTARGET": "", "__EVENTARGUMENT": "",
                     PREFIX + "FechaInicial": f"{start or date.today():%d/%m/%Y}",
                     PREFIX + "FechaFinal": f"{end or date.today():%d/%m/%Y}", PREFIX + "Periodo": "2",
                     PREFIX + "Formato": "lista", PREFIX + "ListaRemotas": point, PREFIX + "ListaSen": signal,
                     PREFIX + "ListaTipoDato": "1", PREFIX + "HFrtu": point}, **extra)
        time.sleep(self.delay_s)
        body = urllib.parse.urlencode(data).encode()
        return self.opener.open(FORM, body, timeout=180).read().decode("utf-8", "replace")

    def choose(self, point: str) -> None:
        self.page = self.post(point, "", {"__EVENTTARGET": PREFIX + "ListaRemotas"})

    def add(self, point: str, code: str) -> None:
        self.choose(point)
        signal = next(value for value, _ in self.options("ListaSen") if value.split(",")[0] == code)
        self.page = self.post(point, signal, {PREFIX + "AgregarSeñal": "Agregar Señal"})

    def daily(self, point: str, start: date, end: date) -> dict[str, dict[str, float]]:
        """{signal: {day: value}} of the added signals."""
        page = self.post(point, "", {PREFIX + "Visualizar": "Visualizar"}, start, end)
        page = re.sub(r"(?s)<(script|style|select)\b.*?</\1>", " ", page)
        values: dict[str, dict[str, float]] = defaultdict(dict)
        for table in re.findall(r"(?s)<table\b(?:(?!<table\b).)*?</table>", page):
            rows = [[re.sub(r"<[^>]+>|\s+", " ", html.unescape(cell)).strip()
                     for cell in re.findall(r"(?s)<t[dh][^>]*>(.*?)</t[dh]>", row)]
                    for row in re.findall(r"(?s)<tr[^>]*>(.*?)</tr>", table)]
            data = [row for row in rows if row and re.fullmatch(r"\d\d/\d\d/\d\d", row[0])]
            if not data:
                continue
            for row in data:
                day = datetime.strptime(row[0], "%d/%m/%y").date().isoformat()
                for code, cell in zip(rows[0][1:], row[1:]):
                    if re.fullmatch(r"-?[\d.]+(,\d+)?", cell):
                        values[code][day] = float(cell.replace(".", "").replace(",", "."))
        return values


def positions(content: bytes) -> dict[str, dict]:
    """{point code: name, latitude, longitude, municipality} of the PDF list of control points."""
    points = {}
    for found in re.finditer(rb"stream\r?\n(.*?)\r?\nendstream", content, re.S):
        try:
            stream = zlib.decompress(found.group(1))
        except zlib.error:
            continue
        lines: dict[float, list[tuple[float, str]]] = defaultdict(list)
        for x, y, body in re.findall(rb"1 0 0 1 ([\d.]+) ([\d.]+) Tm.*?(\[.*?\] TJ|\(.*?\) Tj)", stream, re.S):
            text = "".join(t.decode("cp1252") for t in re.findall(rb"\(((?:\\.|[^\\)])*)\)", body))
            lines[round(float(y), 1)].append((float(x), re.sub(r"\\(.)", r"\1", text)))
        for cells in lines.values():
            texts = [text for _, text in sorted(cells)]
            named = re.match(r"([A-Z]\d\d)\s+(.*)", texts[0])
            utm = [int(t) for t in texts[1:] if re.fullmatch(r"\d{6,7}", t)]
            if named and len(utm) == 2:
                points[named.group(1)] = {"label": named.group(2), "x": utm[0], "y": utm[1],
                                          "municipality": texts[1]}
    longitudes, latitudes = transform("EPSG:25830", "EPSG:4326", [p["x"] for p in points.values()],
                                      [p["y"] for p in points.values()])
    for point, longitude, latitude in zip(points.values(), longitudes, latitudes):
        point["longitude"], point["latitude"] = round(longitude, 6), round(latitude, 6)
    return points


def plain(text: str) -> str:
    return unicodedata.normalize("NFKD", text).encode("ascii", "ignore").decode().upper()


def cedex_stations(raw: Path, numbers: range = CEDEX_NUMBERS) -> list[dict]:
    """River, UTM position and basin area of the CEDEX gauging stations of a basin."""
    stations = []
    for number in numbers:
        cache = raw / f"cedex-{number}.html"
        if not cache.exists():
            cache.write_bytes(fetch(CEDEX.format(number)) or b"")
            time.sleep(0.5)
        text = re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", html.unescape(cache.read_bytes().decode("latin-1"))))
        river = re.search(r"Corriente : (.+?) \(", text)
        utm = re.search(r"Longitud Latitud \d+ \d+ (\d{6}) (\d{7})", text)
        area = re.search(r"Sup\. cuenca estación: ([\d.,]+) km", text)
        if river and utm and area:
            stations.append({"number": number, "river": plain(river.group(1)), "x": int(utm.group(1)),
                             "y": int(utm.group(2)), "areaKm2": float(area.group(1).replace(".", "").replace(",", "."))})
    return stations


def basin_area(point: dict, river: str, stations: list[dict]) -> tuple[float | None, int | None]:
    """(km², CEDEX number) of the nearest CEDEX station of the same river, (None, None) without one."""
    words = {w for w in plain(river).split() if len(w) > 3}
    near = [(math.dist((point["x"], point["y"]), (s["x"], s["y"])), s) for s in stations
            if words & set(s["river"].split())]
    if not near:
        return None, None
    distance, station = min(near, key=lambda found: found[0])
    return (station["areaKm2"], station["number"]) if distance <= AREA_MATCH_M else (None, None)


def inventory(raw: Path, delay_s: float) -> dict[str, dict]:
    """{form id: point name and signals} of every point (kept in ``raw/signals.json``)."""
    cache = raw / "signals.json"
    if cache.exists():
        return json.loads(cache.read_text())
    form = Form(delay_s)
    found = {}
    for number, (point, name) in enumerate(form.options("ListaRemotas")):
        if number:
            form.choose(point)
        found[point] = {"name": name, "signals": form.options("ListaSen")}
        if number % 50 == 0:
            print(f"signals of point {number}", flush=True)
    cache.write_text(json.dumps(found, ensure_ascii=False))
    return found


def history(signals: list[tuple[str, str]], raw: Path, start: date, delay_s: float) -> dict[str, dict[str, float]]:
    """{signal: {day: value}} of [signals] (form point, signal code), up to yesterday."""
    yesterday = date.today() - timedelta(days=1)
    blocks = []
    first = start
    while first <= yesterday:
        blocks.append((first, min(first + timedelta(days=BLOCK_DAYS - 1), yesterday)))
        first += timedelta(days=BLOCK_DAYS)
    series: dict[str, dict[str, float]] = defaultdict(dict)
    batches = [signals[i:i + BATCH] for i in range(0, len(signals), BATCH)]
    for number, batch in enumerate(batches, start=1):
        key = hashlib.sha1(",".join(code for _, code in batch).encode()).hexdigest()[:10]
        form = None
        for first, last in blocks:
            cache = raw / f"{key}-{first.isoformat()}-{last.isoformat()}.json"
            # A block that ended long enough ago does not change any more.
            if cache.exists() and last < yesterday - timedelta(days=30):
                read = json.loads(cache.read_text())
            else:
                read = {}
                for attempt in range(3):
                    try:
                        if form is None:
                            form = Form(delay_s)
                            for point, code in batch:
                                form.add(point, code)
                        read = form.daily(batch[-1][0], first, last)
                        break
                    except Exception as error:  # noqa: BLE001 - a new session, then left for a later run
                        print(f"batch {number}, {first}: {error!r}"[:200], flush=True)
                        form = None
                        time.sleep(30.0 * (attempt + 1))
                if read:
                    cache.write_text(json.dumps(read))
                else:
                    print(f"nothing for batch {number}, {first} to {last}", flush=True)
            today = date.today().isoformat()
            for code, values in read.items():  # the list adds today's partial value: left out
                series[code].update({day: v for day, v in values.items() if day < today})
        print(f"[{number}/{len(batches)}] batches", flush=True)
    return series


def plausible(values: dict[str, float], area: float | None) -> dict[str, float]:
    """{day: m³/s} without the negative values and the sensor faults."""
    kept = {day: v for day, v in values.items() if v >= 0.0 and (area is None or v <= MAX_SPECIFIC_Q * area)}
    if not kept:
        return kept
    ordered = sorted(kept.values())
    limit = max(5.0 * ordered[int(0.999 * (len(ordered) - 1))], 50.0)
    return {day: v for day, v in kept.items() if v <= limit}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/saih-guadalquivir")
    parser.add_argument("--start", default="2000-01-01")
    parser.add_argument("--delay-s", type=float, default=0.5)
    args = parser.parse_args()
    out = Path(args.output_dir)
    for folder in ("raw", "series", "rain"):
        (out / folder).mkdir(parents=True, exist_ok=True)
    raw = out / "raw"

    points = positions(fetch(POINT_LIST))
    signals = inventory(raw, args.delay_s)
    rivers, rains = [], []
    for form_id, found in signals.items():
        code = found["name"].split("_")[0]
        for value, text in found["signals"]:
            signal = value.split(",")[0]
            river = RIVER_SIGNAL.match(text)
            if river is None and not signal.endswith("_202"):
                continue
            if code not in points:
                print(f"no position: {found['name']} ({signal})", flush=True)
            elif river is None:
                rains.append((form_id, signal, code))
            elif code not in {c for _, _, c, _ in rivers}:  # the first discharge of a point
                rivers.append((form_id, signal, code, river.group(1)))
    print(f"{len(points)} points listed, {len(rivers)} river gauges, {len(rains)} rain gauges", flush=True)

    stations = cedex_stations(raw)
    print(f"{len(stations)} CEDEX stations with a basin area", flush=True)
    wanted = [(r[0], r[1]) for r in rivers] + [(r[0], r[1]) for r in rains]
    series = history(wanted, raw, date.fromisoformat(args.start), args.delay_s)

    sites = []
    for _, signal, code, river in rivers:
        area, cedex = basin_area(points[code], river, stations)
        computed = area is None and code in DEM_AREAS
        area = DEM_AREAS[code] if computed else area
        values = {day: round(v * 1000.0, 1) for day, v in plausible(series.get(signal, {}), area).items()}
        if not values:
            continue
        days = sorted(values)
        (out / "series" / f"{code}.json").write_text(
            json.dumps({"code_site": code, "dates": days, "q": [values[d] for d in days]}))
        point = points[code]
        sites.append({"code": code, "latitude": point["latitude"], "longitude": point["longitude"],
                      "label": point["label"], "river": river.title(), "areaKm2": area, "cedex": cedex,
                      "signal": signal, **({"areaSource": "dem"} if computed else {})})
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))

    rain = {}
    for _, signal, code in rains:
        values = {day: round(v, 1) for day, v in series.get(signal, {}).items() if 0.0 <= v <= MAX_DAY_MM}
        if values and code not in BROKEN_RAIN:
            rain[code] = values
    gauges = [{"code": code, "latitude": points[code]["latitude"], "longitude": points[code]["longitude"],
               "altitude": None, "label": points[code]["label"], "signal": signal}
              for _, signal, code in rains if code in rain]
    silent = silent_months(rain, gauges)
    for code, values in rain.items():
        days = sorted(day for day in values if (code, day[:7]) not in silent)
        (out / "rain" / f"{code}.json").write_text(
            json.dumps({"code": code, "dates": days, "mm": [values[d] for d in days]}))
    for stale in (out / "rain").glob("*.json"):
        if stale.stem not in rain:
            stale.unlink()
    print(f"{len(silent)} silent station-months dropped", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(gauges, ensure_ascii=False, indent=0))
    print(f"done: {len(sites)} river gauges ({sum(1 for s in sites if s['areaKm2'])} with a basin area), "
          f"{len(gauges)} rain gauges", flush=True)


if __name__ == "__main__":
    main()
