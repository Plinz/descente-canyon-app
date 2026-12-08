"""River gauges of SAIH Guadalquivir (no account; credit "SAIH Guadalquivir, C.H. Guadalquivir"):
daily mean, m³/s, local day, up to yesterday.

The history form the training reads (``fetch_saih_guadalquivir.py``): its page, two posts per gauge
(choose its point, add its ``signal``), then one list of all of them. No report gives these gauges
at once. The form keeps its state in the page, no cookie needed.
"""
from __future__ import annotations

import html
import re
from datetime import date, datetime
from typing import TYPE_CHECKING, Any, Iterator
from zoneinfo import ZoneInfo

from ..days import day_of, epoch_day
from ..net import Net
from ..rain_networks.saihg import hidden_fields

if TYPE_CHECKING:
    from ..river_gauges import RiverGauges

PROVIDER = "guadalquivir"
CODE_PREFIX = "SAIHGQ_"
ZONE = ZoneInfo("Europe/Madrid")
FORM = "https://www.chguadalquivir.es/saih/DatosHistoricos.aspx"
FIELD = "ctl00$ContentPlaceHolder1$"
BLOCK_DAYS = 170  # the longest daily list
MAX_SPECIFIC_Q = 3.0  # m³/s per km², mean of a day: above, a sensor fault


def refresh(store: RiverGauges, net: Net, now: float) -> dict[str, Any]:
    stations = store.stations_of(PROVIDER)
    report: dict[str, Any] = {"gauges": len(stations), "values": 0, "errors": []}
    if not stations:
        return report
    calls = net.calls
    today = epoch_day(datetime.fromtimestamp(now, ZONE).date())
    starts = store.start_days(stations, PROVIDER)
    form = _Form(net, day_of(max(today - BLOCK_DAYS + 1, min(starts.values()))), day_of(today))
    added: dict[str, str] = {}  # signal -> gauge code
    point = ""
    for code, station in sorted(stations.items()):
        try:
            point = form.add(code.removeprefix(CODE_PREFIX), station["signal"])
            added[station["signal"]] = code
        except Exception as error:  # noqa: BLE001 - the other gauges are still listed
            report["errors"].append(f"{code}: {error!r}"[:200])
    if added:
        for signal, day, q in form.daily(point):
            code = added.get(signal)
            if code is None or not starts[code] <= day < today:  # the list also holds today's partial mean
                continue
            area = stations[code].get("areaKm2")
            if q >= 0 and (area is None or q <= MAX_SPECIFIC_Q * area):
                store.put_daily(code, day, q, PROVIDER)
                report["values"] += 1
        if not report["values"]:
            report["errors"].append("no value in the list")
    report["calls"] = net.calls - calls
    report["withYesterday"] = store.with_value(today - 1, PROVIDER)
    return report


class _Form:
    """The history form: the state of its last page."""

    def __init__(self, net: Net, first: date, last: date) -> None:
        self.net = net
        self.dates = {f"{FIELD}FechaInicial": f"{first:%d/%m/%Y}", f"{FIELD}FechaFinal": f"{last:%d/%m/%Y}"}
        self.page = net.get_text(FORM)
        # The points are named "A15_...".
        self.points = {text.split("_")[0]: value for value, text in _options(self.page, "ListaRemotas")}

    def _post(self, point: str, signal: str, extra: dict) -> str:
        data = {**hidden_fields(self.page), "__EVENTTARGET": "", "__EVENTARGUMENT": "", **self.dates,
                f"{FIELD}Periodo": "2", f"{FIELD}Formato": "lista", f"{FIELD}ListaRemotas": point, f"{FIELD}ListaSen": signal,
                f"{FIELD}ListaTipoDato": "1", f"{FIELD}HFrtu": point, **extra}
        return self.net.get_text(FORM, form=data)

    def add(self, name: str, signal: str) -> str:
        """Adds [signal] of the point [name] to the list; returns the point's id in the form."""
        point = self.points[name]
        self.page = self._post(point, "", {"__EVENTTARGET": f"{FIELD}ListaRemotas"})
        value = next((v for v, _ in _options(self.page, "ListaSen") if v.split(",")[0] == signal), None)
        if value is None:
            raise LookupError(f"no signal {signal}")
        self.page = self._post(point, value, {f"{FIELD}AgregarSeñal": "Agregar Señal"})
        return point

    def daily(self, point: str) -> Iterator[tuple[str, int, float]]:
        """(signal, epoch day, value) of the list of the added signals."""
        page = self._post(point, "", {f"{FIELD}Visualizar": "Visualizar"})
        page = re.sub(r"(?s)<(script|style|select)\b.*?</\1>", " ", page)
        for table in re.findall(r"(?s)<table\b(?:(?!<table\b).)*?</table>", page):
            rows = [[re.sub(r"<[^>]+>|\s+", " ", html.unescape(cell)).strip()
                     for cell in re.findall(r"(?s)<t[dh][^>]*>(.*?)</t[dh]>", row)]
                    for row in re.findall(r"(?s)<tr[^>]*>(.*?)</tr>", table)]
            for row in rows:
                if not row or not re.fullmatch(r"\d\d/\d\d/\d\d", row[0]):
                    continue
                day = epoch_day(datetime.strptime(row[0], "%d/%m/%y").date())
                for signal, cell in zip(rows[0][1:], row[1:]):
                    if re.fullmatch(r"-?[\d.]+(,\d+)?", cell):
                        yield signal, day, float(cell.replace(".", "").replace(",", "."))


def _options(page: str, name: str) -> list[tuple[str, str]]:
    found = re.search(rf'(?s)<select[^>]*name="ctl00\$ContentPlaceHolder1\${name}"[^>]*>(.*?)</select>', page)
    if found is None:
        return []
    return [(html.unescape(value), html.unescape(text).strip())
            for value, text in re.findall(r'<option[^>]*value="([^"]*)"[^>]*>([^<]*)', found.group(1))]
