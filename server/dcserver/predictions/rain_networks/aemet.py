"""Rain of the AEMET stations (all Spain; reuse with the credit "© AEMET").

Each run reads:

* the archive linked from AEMET's observation page (no key; the last 8 days of all stations):
  provisional days rebuilt from 06:00 to 06:00 local time, as the training does for the days its
  history does not have yet (``fetch_aemet.recent_days``);
* with ``AEMET_API_KEY``, the daily climate values (07 to 07 UTC) of AEMET OpenData, about 4 days
  late, [API_DAYS] days a request: they replace the rebuilt days.

Without the key only the archive is read: the days older than it at the first run stay missing.
"""
from __future__ import annotations

import io
import json
import re
import tarfile
import urllib.error
from collections import defaultdict
from datetime import date, timedelta
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day
from . import Day, Read

PREFIX = "AEMET_"
ZONE = ZoneInfo("Europe/Madrid")
SITE = "https://www.aemet.es"
OBSERVATIONS = f"{SITE}/es/eltiempo/observacion/ultimosdatos"
OBSERVATIONS_QUERY = {"k": "bal", "w": 2, "datos": "det", "x": "d01", "f": "pre_0024"}
OPENDATA = "https://opendata.aemet.es/"
API = f"{OPENDATA}opendata/api/valores/climatologicos/diarios/datos"
KEY = "AEMET_API_KEY"
API_DAYS = 15  # the longest period of one request for all stations
MAX_DAY_MM = 1000.0
# The three 6-hour sums of a day that start on it; the fourth starts at 00:00 of the next one.
DAY_STAMPS = ("06", "12", "18")
NIGHT_HOURS = ("01", "02", "03", "04", "05", "06")
MEMBER = re.compile(r"(diarios/pre6|horarios/prec)/[^/]*_(\d{8})T(\d\d)\d{4}[+-]\d{4}_\d+\.geojson$")


def read(ctx: Read) -> Iterator[Day]:
    try:
        yield from _recent(ctx)
    except Exception as error:  # noqa: BLE001 - the climate values are still read
        ctx.errors.append(f"archive: {error!r}"[:200])
    key = ctx.net.key(KEY)
    if key:
        yield from _climate(ctx, key)


def _recent(ctx: Read) -> Iterator[Day]:
    page = ctx.net.get_text(OBSERVATIONS, OBSERVATIONS_QUERY, encoding="latin-1")
    link = re.search(r"/es/geojson/download/udat/udat_descarga_\d+\.tar\.gz", page)
    if link is None:
        raise RuntimeError("no download link on the observation page")
    for day, values in rebuild(ctx.net.get_bytes(SITE + link.group(0))).items():
        for station, mm in values.items():
            code = PREFIX + station
            if code in ctx.stations and ctx.first_day <= day < ctx.today:
                yield Day(code, day, mm, final=False)


def rebuild(content: bytes) -> dict[int, dict[str, float]]:
    """{epoch day: {station: mm}} of the complete days of the archive [content], read in memory."""
    six: dict[tuple[str, str], dict[str, float]] = defaultdict(dict)
    hourly: dict[tuple[str, str], dict[str, float]] = defaultdict(dict)
    with tarfile.open(fileobj=io.BytesIO(content), mode="r:gz") as archive:
        for member in archive:
            found = MEMBER.search(member.name)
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
        night = six.get((following, "00")) or _total([hourly.get((following, hour)) for hour in NIGHT_HOURS])
        values = _total([six.get((stamp, hour)) for hour in DAY_STAMPS] + [night])
        if values:
            result[epoch_day(day)] = {station: mm for station, mm in values.items() if mm <= MAX_DAY_MM}
    return result


def _total(parts: list[dict[str, float] | None]) -> dict[str, float] | None:
    """{station: sum} of the stations present in every part; None when a part is missing."""
    if any(part is None for part in parts):
        return None
    return {code: round(sum(part[code] for part in parts), 1) for code in set(parts[0]).intersection(*parts[1:])}


def _climate(ctx: Read, key: str) -> Iterator[Day]:
    for start in range(ctx.first_day, ctx.today, API_DAYS):
        end = min(start + API_DAYS, ctx.today) - 1
        try:
            try:
                answer = _decoded(ctx.net.get_bytes(
                    f"{API}/fechaini/{day_of(start)}T00%3A00%3A00UTC/fechafin/{day_of(end)}T23%3A59%3A59UTC/todasestaciones",
                    headers={"api_key": key}))
            except urllib.error.HTTPError as error:
                if error.code == 404:  # "No hay datos que satisfagan esos criterios": nothing published yet
                    continue
                raise
            if answer.get("estado") == 404:  # the same answer in the body of a 200
                continue
            if answer.get("estado") != 200 or not str(answer.get("datos", "")).startswith(OPENDATA):
                raise RuntimeError(f"{answer.get('estado')} {answer.get('descripcion')}")
            rows = _decoded(ctx.net.get_bytes(answer["datos"]))
        except Exception as error:  # noqa: BLE001 - a refused key or a server down: no further period
            ctx.errors.append(f"opendata: {error!r}"[:200])
            return
        for row in rows:
            code, mm = PREFIX + str(row.get("indicativo")), _amount(row.get("prec"))
            if code in ctx.stations and mm is not None:
                yield Day(code, epoch_day(date.fromisoformat(row["fecha"])), mm)


def _decoded(content: bytes):
    """The JSON of an OpenData answer (served as ISO-8859-15)."""
    try:
        return json.loads(content.decode("utf-8"))
    except UnicodeDecodeError:
        return json.loads(content.decode("iso-8859-15"))


def _amount(text) -> float | None:
    """"Ip" (a trace) is 0 mm; "Acum" (a total of several days) is left out."""
    if text == "Ip":
        return 0.0
    try:
        value = float(str(text).replace(",", "."))
    except ValueError:
        return None
    return round(value, 1) if 0.0 <= value <= MAX_DAY_MM else None
