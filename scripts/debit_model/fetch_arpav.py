"""Rain gauges of ARPA Veneto, the open REST API of its website (``https://api.arpa.veneto.it/REST/v1/``,
no key).

* ``meteo_storici?coordcd=23&anno=Y``: the rain gauges of a year (23 = rain), positions and the
  sensor id ``codseq``; ``meteo_storici_tabella?codseq=…&anno=Y``: its daily totals (from 2010);
  the current year stops weeks before today;
* ``meteo_60gg?coordcd=23`` + ``meteo_60gg_tabella?codseqst=…``: the daily totals of the last 60
  days up to yesterday (here ``codseqst`` is the station); fills what the archive does not have yet;
* ``meteo_ultime24ore``: today's totals, what makes a gauge part of the real-time feed.

The stations are matched across the three by ``codice_stazione``.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<station>.json`` (dates, mm). Resumable (delete ``rain/`` to read the days since again).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_arpav.py
"""
from __future__ import annotations

import argparse
import json
import time
from datetime import date
from pathlib import Path

from http_json import get_json

API = "https://api.arpa.veneto.it/REST/v1"
RAIN = 23
# Real days above 400 mm happen in the eastern Alps: only drop what no gauge can have measured.
MAX_DAY_MM = 700.0


def rows(path: str, params: dict | None = None) -> list[dict]:
    return get_json(f"{API}/{path}", params, timeout=120)["data"]


def days_of(measures: list[dict]) -> dict[str, float]:
    values = {}
    for row in measures:
        if row.get("tipo") != "PREC":
            continue
        try:
            mm = float(row["valore"])
        except (TypeError, ValueError):
            continue
        if 0.0 <= mm <= MAX_DAY_MM:
            values[row["dataora"][:10]] = round(mm, 1)
    return values


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/arpav")
    parser.add_argument("--first-year", type=int, default=2010)
    parser.add_argument("--delay-s", type=float, default=0.3)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    live = {r["codice_stazione"] for r in rows("meteo_ultime24ore") if r.get("precipitazione") is not None}
    # A gauge once kept stays: the feed of the last 24 hours holds only a part of them at some hours.
    if (out / "rain_sites.json").exists():
        live |= {int(site["code"]) for site in json.loads((out / "rain_sites.json").read_text())}
    recent = {r["codice_stazione"]: r["codseqst"] for r in rows("meteo_60gg", {"coordcd": RAIN})}
    # year -> station -> its row (position, sensor id)
    years = {}
    for year in range(args.first_year, date.today().year + 1):
        years[year] = {r["codice_stazione"]: r for r in rows("meteo_storici", {"coordcd": RAIN, "anno": year})}
    latest = {code: station for year in sorted(years) for code, station in years[year].items()}
    sites = [{"code": str(code), "latitude": latest[code]["latitudine"], "longitude": latest[code]["longitudine"],
              "altitude": latest[code].get("altitude"), "label": latest[code]["nome_stazione"],
              "province": latest[code].get("provincia"), "station": recent[code]}
             for code in sorted(live & set(recent) & set(latest))]
    print(f"{len(sites)} rain gauges in the real-time feed ({len(live)} today, {len(recent)} in the 60 days)",
          flush=True)
    today = date.today().isoformat()
    for number, site in enumerate(sites, start=1):
        target = out / "rain" / f"{site['code']}.json"
        if not target.exists():
            code = int(site["code"])
            values = days_of(rows("meteo_60gg_tabella", {"codseqst": site["station"]}))
            for year, stations in years.items():
                if code in stations:
                    # The archive overwrites the 60 days where both have the day.
                    values.update(days_of(rows("meteo_storici_tabella",
                                               {"codseq": stations[code]["codseq"], "anno": year})))
                    time.sleep(args.delay_s)
            days = sorted(d for d in values if d < today)
            target.write_text(json.dumps({"code": site["code"], "dates": days, "mm": [values[d] for d in days]}))
        if number % 25 == 0:
            print(f"[{number}/{len(sites)}] rain gauges", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print("done", flush=True)


if __name__ == "__main__":
    main()
