"""Rain gauges of ARPA FVG - OSMER (Friuli-Venezia Giulia), CC BY-SA 3.0 IT, no key.

Terms (``https://www.meteo.fvg.it/note-legali.php``): cite "ARPA FVG - OSMER e GRN" and the site,
redistribute under the same licence, and do NOT republish real-time data less than 24 h old.

* Archive, ``https://www.meteo.fvg.it/archivio.php?p=dati``: the stations (code, position, first
  year) and, by ``ajax/getStationData.php``, an HTML table of the daily values of one station and
  year, up to yesterday. The site answers "Bad Request" without its session and cookie-notice
  cookies; the form's "I accept the terms" box is the terms above;
* real time, ``https://dev.meteo.fvg.it/``: ``xml/stazioni/<id>_week.xml``, the daily rain of the
  last 7 days.

Only the archive stations also in the real-time list (same name, altitude within
[MAX_ALTITUDE_GAP] m) are kept: the real-time list is longer (civil protection gauges without a
history here). A replaced station ("name (fino al …)", same place) fills the days its successor
does not have.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<code>.json`` (dates, mm); ``realtime`` in a site is the id of its XML. Resumable (delete
``rain/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_fvg.py
"""
from __future__ import annotations

import argparse
import html
import json
import math
import re
import time
import xml.etree.ElementTree as ET
from datetime import date, timedelta
from http.cookiejar import Cookie
from pathlib import Path

from http_session import Session

SITE = "https://www.meteo.fvg.it"
REALTIME = "https://dev.meteo.fvg.it"
# Real days above 400 mm happen in the Julian Prealps: only drop what no gauge can have measured.
MAX_DAY_MM = 700.0
MAX_ALTITUDE_GAP = 50.0
MAX_PREDECESSOR_KM = 0.5
STALE_DAYS = 30


def open_session() -> Session:
    session = Session()
    session.get_bytes(f"{SITE}/archivio.php?ln=&p=dati")
    session.cookies.set_cookie(Cookie(
        0, "meteofvg_cookie", "1", None, False, "www.meteo.fvg.it", False, False, "/", False, True, None, True,
        None, None, {}))
    return session


def plain(name: str) -> str:
    """The name as both lists write it, give or take spaces, case, notes in parentheses and a "sm"."""
    name = re.sub(r"\(.*?\)", "", html.unescape(name)).strip().lower()
    return re.sub(r"[^a-z0-9]", "", re.sub(r"\ssm$", "", name))


def place(name: str) -> str:
    """[plain] without the "Meteo" that a successor station can add to its name."""
    return plain(name).removesuffix("meteo")


def archive_stations(session: Session) -> list[dict]:
    page = session.get_text(f"{SITE}/archivio.php?ln=&p=dati")
    found = []
    for first_year, value in re.findall(r'<option data-start="(\d{4})" value="([^"]+)"', page):
        code, name, _, latitude, longitude, altitude = value.split("@")
        found.append({"code": code, "name": name, "latitude": float(latitude), "longitude": float(longitude),
                      "altitude": float(altitude), "first_year": int(first_year), "value": value,
                      "closed": "fino al" in name})
    return found


def week(ident: str) -> tuple[float, dict[str, float]]:
    """Altitude and daily rain of the last 7 days of a real-time station; nothing when the list links
    to a file that is not there."""
    try:
        content = Session(retries=2, pause_s=2.0).get_bytes(f"{REALTIME}/xml/stazioni/{ident}_week.xml")
    except RuntimeError:
        return float("nan"), {}
    root = ET.fromstring(content)
    values = {}
    for day in root.iter("day"):
        mm = (day.findtext("rr") or "").strip()
        if re.fullmatch(r"\d+(\.\d+)?", mm):
            values[day.get("ymd")] = float(mm)
    return float(root.findtext("station_altitude") or "nan"), values


def realtime_stations(session: Session) -> dict[str, list[str]]:
    page = session.get_text(f"{REALTIME}/")
    found: dict[str, list[str]] = {}
    for name, ident in re.findall(r'>\s*([^<>]+?)\s*<br>\s*<a target="_blank" href="xml/stazioni/(\w+)\.xml"', page):
        found.setdefault(plain(name), []).append(ident)
    return found


def year_values(session: Session, station: dict, year: int) -> dict[str, float]:
    answer = session.get_text(f"{SITE}/ajax/getStationData.php", {
        "a": year, "m": 99, "g": 1, "s": station["value"], "t": "H_3", "ln": "", "o": "visualizza",
    }, headers={"X-Requested-With": "XMLHttpRequest"})
    table = json.loads(answer)
    values = {}
    # month, day, rain, then the other variables ("-" when missing)
    for month, day, mm in re.findall(r"<tr[^>]*>\s*<td[^>]*>\s*(\d{1,2})\s*</td>\s*<td[^>]*>\s*(\d{1,2})\s*</td>"
                                     r"\s*<td[^>]*>\s*([^<]*?)\s*</td>", table):
        if re.fullmatch(r"\d+(\.\d+)?", mm) and float(mm) <= MAX_DAY_MM:
            values[date(year, int(month), int(day)).isoformat()] = float(mm)
    return values


def distance_km(a: dict, b: dict) -> float:
    return 111.2 * math.hypot(a["latitude"] - b["latitude"],
                              (a["longitude"] - b["longitude"]) * math.cos(math.radians(a["latitude"])))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/fvg")
    parser.add_argument("--first-year", type=int, default=2005)
    parser.add_argument("--delay-s", type=float, default=0.5)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    session = open_session()
    stations = archive_stations(session)
    feed = realtime_stations(session)
    oldest = (date.today() - timedelta(days=STALE_DAYS)).isoformat()
    sites, kept = [], []
    for station in sorted((s for s in stations if not s["closed"]), key=lambda s: s["code"]):
        for ident in feed.get(plain(station["name"]), []):
            altitude, recent = week(ident)
            if abs(altitude - station["altitude"]) <= MAX_ALTITUDE_GAP and recent and max(recent) >= oldest:
                sites.append({"code": station["code"], "latitude": station["latitude"],
                              "longitude": station["longitude"], "altitude": station["altitude"],
                              "label": html.unescape(station["name"]), "realtime": ident})
                kept.append((station, recent))
                break
        else:
            print(f"not in the real-time feed: {station['name']}", flush=True)
    print(f"{len(sites)} rain gauges of the archive in the real-time feed "
          f"({len(stations)} archive entries, {len(feed)} real-time names)", flush=True)
    for number, (station, recent) in enumerate(kept, start=1):
        target = out / "rain" / f"{station['code']}.json"
        if not target.exists():
            predecessors = [s for s in stations if s["closed"] and place(s["name"]) == place(station["name"])
                            and distance_km(s, station) <= MAX_PREDECESSOR_KM]
            values = dict(recent)
            # Predecessors first: the station itself overwrites the days both have.
            for source in predecessors + [station]:
                for year in range(max(args.first_year, source["first_year"]), date.today().year + 1):
                    values.update(year_values(session, source, year))
                    time.sleep(args.delay_s)
            days = sorted(d for d in values if d < date.today().isoformat())
            target.write_text(json.dumps({"code": station["code"], "dates": days, "mm": [values[d] for d in days]}))
        if number % 10 == 0:
            print(f"[{number}/{len(kept)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
