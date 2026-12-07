"""Rain gauges of ARPAL (Liguria), public data without a key.

* OMIRL, the real-time observatory (``https://omirl.regione.liguria.it/Omirl/rest/``):
  ``stations/Pluvio`` (the gauges: code, position, time of the last value) and
  ``charts/<code>/Pluvio`` / ``Pluvio7`` (hourly, 3 / 7 days) / ``Pluvio30`` (daily, 30 days), what
  the server would read;
* the ARPAL archive (``https://ambientepub.regione.liguria.it/SiraQualMeteo/``, old ASP forms):
  daily rain per station, years of history up to yesterday. One extraction is three requests (a
  request id, the station attached to it, the extraction) and the text file it links to.

Only the gauges of the OMIRL feed that the archive knows by the same code are kept (173 of 199 in
December 2026; most of the others are in Tuscany).

The day of both sources is the UTC day (00-24 UTC: 01:00 to 01:00 local time in winter, 02:00 to
02:00 in summer): the ``Pluvio30`` value stamped J+1 00:00 is the day J.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<code>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_arpal_liguria.py
"""
from __future__ import annotations

import argparse
import json
import re
import time
import urllib.parse
import urllib.request
from datetime import date, datetime, timedelta
from pathlib import Path

from http_json import USER_AGENT, get_json

REALTIME_API = "https://omirl.regione.liguria.it/Omirl/rest"
ARCHIVE = "https://ambientepub.regione.liguria.it/SiraQualMeteo/script"
RAIN_PARAMETER = "PRECPBIWC1"
# Liguria has real days above 400 mm (autumn storms): only drop what no gauge can have measured.
MAX_DAY_MM = 1000.0
STALE_DAYS = 30


def get_text(url: str, form: dict | None = None, retries: int = 5, pause_s: float = 10.0) -> str:
    """The archive answers HTML and text in Latin-1: ``get_json`` without the JSON."""
    data = None if form is None else urllib.parse.urlencode(form).encode("ascii")
    for attempt in range(retries):
        try:
            request = urllib.request.Request(url, data=data, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=600) as response:
                return response.read().decode("latin-1")
        except Exception as error:  # noqa: BLE001 - network errors of every kind are retried
            print(f"error {error!r} {url[:140]}", flush=True)
        time.sleep(pause_s * (attempt + 1))
    raise RuntimeError(url[:300])


def request_id(theme: str) -> str:
    page = get_text(f"{ARCHIVE}/PubAccessoDatiMeteo12.asp?CodTema={theme}")
    return re.search(r"NAME=IdRichiesta VALUE=(\d+)", page, re.IGNORECASE).group(1)


def archive_stations() -> dict[str, dict]:
    """The stations of the archive by their code (the OMIRL one)."""
    page = get_text(f"{ARCHIVE}/ListaStazioni.asp?id_richiesta={request_id('REGIONE')}&id_richiesta_carto=")
    rows = re.findall(r'stazione=(\w+)"[^>]*>([^<]*)</a></TD><TD[^>]*>([^<]*)</TD><TD[^>]*>([^<]*)</TD>',
                      page, re.IGNORECASE)
    return {code.strip(): {"id": station, "name": name.strip(), "province": province.strip()}
            for station, code, name, province in rows}


def daily(station: dict, start: date, end: date) -> dict[str, float]:
    rid = request_id("STAZIONE")
    get_text(f"{ARCHIVE}/PubAccessoDatiMeteo12.asp", {
        "CodTema": "STAZIONE", "CodUbic": station["id"], "Azione": "INSERISCI_TEMA", "IdRichiesta": rid,
        "IdRichiestaCarto": "", "Frequenza": "GG", "CodBacino": "", "CodProv": "",
    })
    # The form limits a daily extraction to one calendar year; the server does not.
    query = urllib.parse.urlencode({
        "CodParam": RAIN_PARAMETER, "CodTema": "STAZIONE", "IdEstraz": "DE", "Frequenza": "GG",
        "TipoOutput": "ASCII", "Separatore": ";", "IdRichiesta": rid, "IdRichiestaCarto": "",
        "DataIniz": f"{start:%d/%m/%Y}", "InizOra": "00:00", "DataFine": f"{end:%d/%m/%Y}", "FineOra": "23:59",
    }, safe="/:;")
    page = get_text(f"{ARCHIVE}/PubAccessoDatiMeteoPost.asp?{query}")
    link = re.search(r'https://[^"]*/report/\d+\.txt', page)
    if link is None:
        raise RuntimeError(f"no file for {station['name']} ({station['id']})")
    report = get_text(link.group(0))
    names = [name.strip() for name in re.findall(r"^Stazione;(.*)$", report, re.MULTILINE)]
    if names != [station["name"]]:
        raise RuntimeError(f"asked {station['name']}, got {names[:5]}")
    values = {}
    # "dd/mm/yyyy;dd/mm/yyyy;mm;dataset;Sì" (values like ".2")
    for day, mm, valid in re.findall(r"^(\d\d/\d\d/\d{4});[^;]*;([^;]*);[^;]*;(\w+)", report, re.MULTILINE):
        if valid.startswith("S") and mm and 0.0 <= float(mm) <= MAX_DAY_MM:
            values[datetime.strptime(day, "%d/%m/%Y").date().isoformat()] = round(float(mm), 1)
    return values


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/arpal")
    parser.add_argument("--start", default="2005-01-01")
    parser.add_argument("--delay-s", type=float, default=1.0)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    known = archive_stations()
    feed = get_json(f"{REALTIME_API}/stations/Pluvio", timeout=120)
    oldest = (date.today() - timedelta(days=STALE_DAYS)).isoformat()
    sites = [{"code": s["shortCode"], "latitude": s["lat"], "longitude": s["lon"], "altitude": s.get("alt"),
              "label": s["name"], "station": known[s["shortCode"]]["id"],
              "province": known[s["shortCode"]]["province"]}
             for s in sorted(feed, key=lambda s: s["shortCode"])
             if s["shortCode"] in known and (s.get("refDate") or "") >= oldest]
    print(f"{len(sites)} rain gauges of the real-time feed in the archive ({len(feed)} in the feed, "
          f"{len(known)} stations in the archive)", flush=True)
    yesterday = date.today() - timedelta(days=1)
    for number, site in enumerate(sites, start=1):
        target = out / "rain" / f"{site['code']}.json"
        if not target.exists():
            values = daily(known[site["code"]], date.fromisoformat(args.start), yesterday)
            days = sorted(values)
            target.write_text(json.dumps({"code": site["code"], "dates": days, "mm": [values[d] for d in days]}))
            time.sleep(args.delay_s)
        if number % 25 == 0:
            print(f"[{number}/{len(sites)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
