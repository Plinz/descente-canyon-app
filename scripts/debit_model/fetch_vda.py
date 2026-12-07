"""Rain gauges of the Centro Funzionale of Valle d'Aosta (CC BY 4.0).

* History: the zip files of the download form (``str_dataview_download``: daily step, parameter
  "Precipitazione ufficiale", at most 50 stations a request), put in ``<output-dir>/export/``. The
  form asks who is asking (name, e-mail, occupation, reason) and for the acceptance of the licence
  and privacy notice, so this script does not send it;
* real time: the public viewer ``str_dataview`` as its station pages read it,
  ``str_dataview_get_map_stations`` (positions) and ``str_dataview_get_allparams_data`` (daily values
  of the last 30 days, parameter [RAIN_PARAMETER]).

Over the period of an export, its days are the only ones kept: it leaves empty a day measured less
than 90 % of the time, and the winter of the gauges without a heater, where the viewer still shows
a total.

The day is the UTC day (00-24 UTC): the daily value stamped J 00:00 is the sum of the hours stamped
J 00:00 to J 23:00 (GMT in the viewer), and the export gives the viewer's value for the same date.

Outputs (``--output-dir``), the formats of ``fetch_saih.py --rain``: ``rain_sites.json`` +
``rain/<station>.json`` (dates, mm). Each run adds the viewer's 30 days to the files.
``meteoswiss.load_saih_series`` leaves out a gauge with less than 365 days.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_vda.py
"""
from __future__ import annotations

import argparse
import json
import re
import time
import zipfile
from datetime import datetime, timedelta, timezone
from pathlib import Path

from http_session import Session

SITE = "https://presidi2.regione.vda.it"
RAIN_PARAMETER = 93
WINDOW_DAYS = 30
MAX_DAY_MM = 700.0


def open_session() -> Session:
    session = Session(headers={"X-Requested-With": "XMLHttpRequest"})
    page = session.get_text(f"{SITE}/str_dataview")
    session.headers["X-CSRF-Token"] = re.search(r"X-CSRF-Token', '(\w+)'", page).group(1)
    return session


def post(session: Session, path: str, form: dict) -> dict:
    answer = json.loads(session.get_text(f"{SITE}/{path}", form))
    if answer.get("res") != "OK":
        raise RuntimeError(f"{path}: {str(answer)[:200]}")
    return answer


def daily(session: Session, station: int) -> dict[str, float]:
    now = datetime.now(timezone.utc)
    answer = post(session, "str_dataview_get_allparams_data", {
        "id": station, "aggr": "dd",
        "from": f"{now - timedelta(days=WINDOW_DAYS):%Y-%m-%d} 00:00:00", "to": f"{now:%Y-%m-%d %H}:59:59",
    })
    values = {}
    for parameter in answer["data"]:
        if parameter["parameter_id"] != RAIN_PARAMETER:
            continue
        for stamp, mm in parameter["station_param_values"]:
            day = datetime.fromtimestamp(stamp / 1000, timezone.utc).date()
            # Today's value is the hours so far.
            if day < now.date() and mm is not None and 0.0 <= mm <= MAX_DAY_MM:
                values[day.isoformat()] = round(float(mm), 1)
    return values


def read_exports(directory: Path) -> dict[str, list[tuple[str, str, dict[str, float]]]]:
    """Station -> (first day, last day, values) of each of its files in the form's zips."""
    found: dict[str, list[tuple[str, str, dict[str, float]]]] = {}
    for path in sorted(directory.glob("*.zip")):
        with zipfile.ZipFile(path) as archive:
            for name in archive.namelist():
                station = re.match(r"Dati_(\d+)-Precipitazione", name)
                if station is None:
                    continue
                text = archive.read(name).decode("latin-1")
                first, last = (re.search(rf"^{label}: (\S+)", text, re.MULTILINE).group(1)
                               for label in ("Data inizio", "Data fine"))
                # "yyyy-mm-dd 00:00:00;1,20", nothing after the ";" for a day left out
                values = {day: round(float(mm.replace(",", ".")), 1)
                          for day, mm in re.findall(r"^(\d{4}-\d\d-\d\d) 00:00:00;(\d+(?:,\d+)?)", text, re.MULTILINE)
                          if float(mm.replace(",", ".")) <= MAX_DAY_MM}
                found.setdefault(station.group(1), []).append((first, last, values))
    return found


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/vda")
    parser.add_argument("--delay-s", type=float, default=0.5)
    args = parser.parse_args()
    out = Path(args.output_dir)
    (out / "rain").mkdir(parents=True, exist_ok=True)

    exports = read_exports(out / "export")
    print(f"history of {len(exports)} stations in {out / 'export'}", flush=True)
    session = open_session()
    markers = post(session, "str_dataview_get_map_stations", {"params": "[]"})["stations"]
    sites = []
    for number, marker in enumerate(sorted(markers, key=lambda m: m["marker_id"]), start=1):
        values = daily(session, marker["marker_id"])
        time.sleep(args.delay_s)
        if values:
            code = str(marker["marker_id"])
            target = out / "rain" / f"{code}.json"
            if target.exists():
                before = json.loads(target.read_text())
                values = {**dict(zip(before["dates"], before["mm"])), **values}
            for first, last, history in sorted(exports.get(code, []), key=lambda e: e[1]):
                values = {**{d: v for d, v in values.items() if not first <= d <= last}, **history}
            days = sorted(values)
            target.write_text(json.dumps({"code": code, "dates": days, "mm": [values[d] for d in days]}))
            altitude = re.search(r"Quota : </strong>\s*(\d+)", marker["marker_desc"])
            sites.append({"code": code, "latitude": marker["marker_lat"], "longitude": marker["marker_lon"],
                          "altitude": float(altitude.group(1)) if altitude else None, "label": marker["marker_name"],
                          "network": marker["marker_layer"]})
        if number % 25 == 0:
            print(f"[{number}/{len(markers)}] stations", flush=True)
    (out / "rain_sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} rain gauges in the real-time feed ({len(markers)} stations)", flush=True)
    print("done", flush=True)


if __name__ == "__main__":
    main()
