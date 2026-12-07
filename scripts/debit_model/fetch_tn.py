"""Rain gauges of Meteotrentino (Autonomous Province of Trento), public data without a key.

* Real time, ``https://dati.meteotrentino.it/service.asmx/``: ``listaStazioni`` (positions),
  ``getValoriAggregatiGiornoJson`` (daily totals of the last 6 days, every station; what makes a
  gauge part of the real-time feed), ``datiRealtimeUnaStazione`` (the measures of the last 168 h);
* history, the Hydstra portal ``http://storico.meteotrentino.it/``: variable ``10.00`` (rain),
  daily totals from the first measure to yesterday, one zipped CSV per station.

The daily total is stamped 00:00 at the END of the period (the portal's note on rain extraction):
the row of J+1 is the day J, midnight to midnight. Quality codes kept: [KEPT_QUALITIES] (1 good,
145 telemetry not yet validated); left out: 90 (snow, melted later), 140 (uncertain or faulty
station), 255 (no data) and any other.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<station>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_tn.py
"""
from __future__ import annotations

import argparse
import io
import json
import re
import time
import urllib.parse
import xml.etree.ElementTree as ET
import zipfile
from collections import Counter
from datetime import date, datetime, timedelta
from pathlib import Path

from http_json import get_json
from http_session import Session

REALTIME_API = "https://dati.meteotrentino.it/service.asmx"
HISTORY = "http://storico.meteotrentino.it"
NAMESPACE = "{http://www.meteotrentino.it/}"
KEPT_QUALITIES = {1, 145}
# Real days above 400 mm happen in the eastern Alps: only drop what no gauge can have measured.
MAX_DAY_MM = 700.0


def stations(session: Session) -> dict[str, dict]:
    root = ET.fromstring(session.get_bytes(f"{REALTIME_API}/listaStazioni"))
    found = {}
    for node in root.iter(f"{NAMESPACE}anagrafica"):
        row = {child.tag.removeprefix(NAMESPACE): (child.text or "").strip() for child in node}
        # A code can be listed once per period of the station: the open one (no end) wins.
        if row["codice"] not in found or not row.get("fine"):
            found[row["codice"]] = row
    return found


def daily(session: Session, station: str, start: date, qualities: Counter) -> dict[str, float]:
    query = urllib.parse.urlencode({
        "co": station, "v": "10.00_10.00", "vn": "Pioggia", "p": "Tutti i dati,01/01/1800,01/01/1800,period,1",
        "o": "Download,download", "i": "Giornaliera,Day,1", "cat": "rs",
    }, safe=",/")
    page = session.get_text(f"{HISTORY}/cgi/webhyd.pl?{query}", encoding="latin-1")
    link = re.search(r"wgen/users/[^\"'?\\]*\.zip", page)
    if link is None:
        raise RuntimeError(f"no file for {station}")
    with zipfile.ZipFile(io.BytesIO(session.get_bytes(f"{HISTORY}/{link.group(0)}"))) as archive:
        report = archive.read(f"{station}.csv").decode("latin-1")
    values = {}
    # "00:00:00 dd/mm/yyyy,      0.2,    145[,legend]"
    for stamp, mm, quality in re.findall(r"^00:00:00 (\d\d/\d\d/\d{4}),\s*([\d.]*|\"\"),\s*(\d+)", report,
                                         re.MULTILINE):
        day = datetime.strptime(stamp, "%d/%m/%Y").date() - timedelta(days=1)
        if day < start or day >= date.today():
            continue
        qualities[int(quality)] += 1
        if int(quality) in KEPT_QUALITIES and mm.strip('"') and float(mm) <= MAX_DAY_MM:
            values[day.isoformat()] = round(float(mm), 1)
    return values


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/tn")
    parser.add_argument("--start", default="2005-01-01")
    parser.add_argument("--delay-s", type=float, default=1.0)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    session = Session()
    known = stations(session)
    recent = get_json(f"{REALTIME_API}/getValoriAggregatiGiornoJson", timeout=300)["valoriAggregati"]
    live = {row["idstaz"] for row in recent if row.get("PrecTotale") is not None}
    sites = [{"code": code, "latitude": float(known[code]["latitudine"]),
              "longitude": float(known[code]["longitudine"]),
              "altitude": float(known[code]["quota"]) if known[code].get("quota") else None,
              "label": known[code]["nome"]}
             for code in sorted(live) if code in known]
    print(f"{len(sites)} rain gauges in the real-time feed ({len(live)} with rain, {len(known)} stations)",
          flush=True)
    qualities: Counter = Counter()
    for number, site in enumerate(sites, start=1):
        target = out / "rain" / f"{site['code']}.json"
        if not target.exists():
            values = daily(session, site["code"], date.fromisoformat(args.start), qualities)
            days = sorted(values)
            target.write_text(json.dumps({"code": site["code"], "dates": days, "mm": [values[d] for d in days]}))
            time.sleep(args.delay_s)
        if number % 25 == 0:
            print(f"[{number}/{len(sites)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"quality codes of the days read: {dict(sorted(qualities.items()))}", flush=True)
    print("done", flush=True)


if __name__ == "__main__":
    main()
