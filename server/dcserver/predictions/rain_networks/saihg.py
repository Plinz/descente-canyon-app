"""Rain of the SAIH Guadalquivir gauges (no account; credit "SAIH Guadalquivir, C.H.
Guadalquivir"), local days (hours 00 to 23).

Two requests a run: the page of the reports, then its "rain of the last seven days" spreadsheet,
every gauge in one file, with the values of the history the training reads
(``fetch_saih_guadalquivir.py``). A day older than seven days at the first run stays missing. A
month a gauge reads nothing while its neighbours collect rain is left out, as in the training.
"""
from __future__ import annotations

import html
import io
import re
import urllib.error
import zipfile
from collections import defaultdict
from datetime import datetime
from typing import Iterator
from xml.etree import ElementTree
from zoneinfo import ZoneInfo

from ..days import epoch_day
from . import Day, Read
from .hidrosur import month_of, silent_months

PREFIX = "SAIHG_"
ZONE = ZoneInfo("Europe/Madrid")
REPORTS = "https://www.chguadalquivir.es/saih/Informes.aspx"
BUTTON = "ctl00$ContentPlaceHolder1$But_Llu7dxls"
MAX_DAY_MM = 400.0
MAX_SHEET_BYTES = 5_000_000
# The site sometimes answers a 404 (seen once on a daily run, fine minutes later; the ASP.NET state
# of the page may have been lost between its two requests): the page and the form are asked again.
ATTEMPTS = 2
RETRY_WAIT_S = 10.0
NS = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"


def read(ctx: Read) -> Iterator[Day]:
    content = _spreadsheet(ctx)
    if not content.startswith(b"PK"):
        raise RuntimeError("no spreadsheet behind the report button")
    series: dict[str, dict[int, float]] = defaultdict(dict)
    for code, day, mm in _report(content):
        code = PREFIX + code
        if code in ctx.stations and 0.0 <= mm <= MAX_DAY_MM and ctx.first_day <= day < ctx.today:
            series[code][day] = mm
    if not series and ctx.first_day < ctx.today:
        ctx.errors.append("no rain in the report")
    silent = silent_months(series, ctx.stations)
    for code, values in series.items():
        for day, mm in sorted(values.items()):
            if (code, month_of(day)) not in silent:
                yield Day(code, day, mm)


def _spreadsheet(ctx: Read) -> bytes:
    """The report: the page, then its form sent back. An HTTP error names the step that failed."""
    for attempt in range(ATTEMPTS):
        step = "page"
        try:
            page = ctx.net.get_text(REPORTS)
            step = "report button"
            # The button is an image: the form is sent with the place clicked.
            return ctx.net.get_bytes(REPORTS, form={**hidden_fields(page), f"{BUTTON}.x": "1", f"{BUTTON}.y": "1"})
        except urllib.error.HTTPError as error:
            if attempt == ATTEMPTS - 1:
                raise RuntimeError(f"HTTP {error.code} on the {step} of the reports") from error
            ctx.net.sleep(RETRY_WAIT_S)
    raise RuntimeError("unreachable")


def hidden_fields(page: str) -> dict[str, str]:
    """The state an ASP.NET page wants back with its form."""
    return {name: html.unescape(value) for name, value in
            re.findall(r'<input type="hidden" name="([^"]+)" id="[^"]*" value="([^"]*)"', page)}


def _report(content: bytes) -> Iterator[tuple[str, int, float]]:
    """(point, epoch day, mm) of the spreadsheet: a column a day ("07/12/26"; the day in progress has
    no date), a row a gauge ("E01 El Tranco de Beas (JA)")."""
    with zipfile.ZipFile(io.BytesIO(content)) as archive:
        def xml(name: str) -> ElementTree.Element:
            if archive.getinfo(name).file_size > MAX_SHEET_BYTES:
                raise RuntimeError(f"{name} too large")
            return ElementTree.fromstring(archive.read(name))

        shared = ["".join(t.text or "" for t in item.iter(f"{NS}t")) for item in xml("xl/sharedStrings.xml")]
        sheet = xml("xl/worksheets/sheet1.xml")
    days: dict[str, int] = {}
    for row in sheet.iter(f"{NS}row"):
        cells = {}
        for cell in row.findall(f"{NS}c"):
            value = cell.findtext(f"{NS}v") or ""
            cells[re.sub(r"\d", "", cell.get("r", ""))] = shared[int(value)] if cell.get("t") == "s" and value else value
        if not days:
            days = {column: epoch_day(datetime.strptime(text, "%d/%m/%y").date())
                    for column, text in cells.items() if re.fullmatch(r"\d\d/\d\d/\d\d", text)}
            continue
        point = re.match(r"([A-Z]\d\d)\b", cells.get("A", ""))
        if point:
            for column, day in days.items():
                if re.fullmatch(r"\d+(\.\d+)?([Ee]-?\d+)?", cells.get(column, "")):
                    yield point.group(1), day, round(float(cells[column]), 1)
