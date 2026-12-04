"""Download the river gauges of SAIH Ebro (Confederación Hidrográfica del Ebro) for the river gauge links.

SAIH Ebro (www.saihebro.com) measures the discharge (``QRIO`` signals) of about 250 river gauges of
the Ebro basin every 15 minutes. Its daily statistics (min, mean, max since 1997, up to yesterday)
are downloaded from the "Datos a la carta" pages of a registered account; the server reads the
recent days from the Open Data API (``dcserver/predictions/river_gauges.py``, API key of the same
account). Reuse under Spanish law 18/2015: cite "SAIH Ebro, Confederación Hidrográfica del Ebro".

1. stations: the gauges with a daily ``QRIO`` series, their position and river (public station
   page), their quarter-hour signal (Open Data code) and their basin area (CEDEX Anuario de Aforos
   station page, ROEA code 9xxx for SAIH Axxx: SAIH gives none);
2. daily mean discharge of each gauge since ``--start``.

Outputs (``--output-dir``): ``sites.json``, ``series/<code>.json`` (same format as
``fetch_hubeau.py``: dates and litres per second), raw downloads under ``raw-*``. Resumable.

The account comes from ``SAIH_USER`` / ``SAIH_PASSWORD`` (or ``--env-file`` with ``SAIHUSER=`` /
``SAIHPASS=`` lines); it is never printed.

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_saih.py --env-file .env-dc
"""
from __future__ import annotations

import argparse
import csv
import html
import http.cookiejar
import io
import json
import os
import re
import time
import urllib.parse
import urllib.request
import zipfile
from datetime import date, datetime, timedelta
from pathlib import Path

BASE = "https://www.saihebro.com"
CEDEX = "https://ceh.cedex.es/anuarioaforos/afo/estaf-datos.asp?indroea={}"
USER_AGENT = "DescenteCanyonDebitModel/3"
# Signals per history download (the site accepts 100; smaller answers stay fast).
CHUNK = 10


class Session:
    """A logged-in SAIH Ebro session (cookies in memory)."""

    def __init__(self, user: str, password: str) -> None:
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.opener.addheaders = [("User-Agent", USER_AGENT), ("X-Requested-With", "XMLHttpRequest")]
        self.user, self.password = user, password
        self.login()

    def login(self) -> None:
        self.opener.open(f"{BASE}/usuarios/login", timeout=60).read()
        body = json.dumps({"formUsuario": self.user, "formContrasena": self.password, "formRecordar": "on"}).encode()
        request = urllib.request.Request(f"{BASE}/api/usuarios/login", data=body, headers={"Content-Type": "application/json"})
        with self.opener.open(request, timeout=60) as response:
            if not json.loads(response.read()).get("success"):
                raise SystemExit("SAIH Ebro login refused")

    def get(self, path: str, timeout: float = 120) -> bytes:
        with self.opener.open(BASE + path, timeout=timeout) as response:
            return response.read()

    def json(self, path: str):
        return json.loads(self.get(path))


def account(env_file: str | None) -> tuple[str, str]:
    user, password = os.environ.get("SAIH_USER"), os.environ.get("SAIH_PASSWORD")
    if env_file:
        values = dict(line.split("=", 1) for line in Path(env_file).read_text().splitlines() if "=" in line)
        user, password = user or values.get("SAIHUSER", "").strip(), password or values.get("SAIHPASS", "").strip()
    if not user or not password:
        raise SystemExit("SAIH_USER / SAIH_PASSWORD (or --env-file) needed")
    return user, password


def public_get(url: str, path: Path, delay_s: float) -> bytes:
    """``url``'s body, kept in ``path`` (read from it when already there)."""
    if path.exists():
        return path.read_bytes()
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "X-Requested-With": "XMLHttpRequest"})
    with urllib.request.urlopen(request, timeout=60) as response:
        body = response.read()
    path.write_bytes(body)
    time.sleep(delay_s)
    return body


def page_text(raw: str) -> str:
    raw = re.sub(r"<(script|style).*?</\1>", "", raw, flags=re.S | re.I)
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", raw)))


def station_info(code: str, raw_dir: Path, delay_s: float) -> dict:
    """Position, name and river of a gauge (public station page)."""
    body = public_get(f"{BASE}/api/ficha/procesarTablaInfoGeneral?estacion={code}", raw_dir / f"{code}.json", delay_s)
    table = json.loads(body).get("INFO_GENERAL", "")
    lat = re.search(r"data-lat='([-0-9.]+)'", table)
    lon = re.search(r"data-lng='([-0-9.]+)'", table)
    cells = [re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", "", c))).strip() for c in re.findall(r"<td>(.*?)</td>", table, flags=re.S)]
    fields = {cells[i]: cells[i + 1] for i in range(len(cells) - 1) if cells[i] in ("Descripción", "Río", "Provincia")}
    return {"latitude": float(lat.group(1)) if lat else None, "longitude": float(lon.group(1)) if lon else None,
            "label": fields.get("Descripción"), "river": fields.get("Río"), "province": fields.get("Provincia")}


def cedex_area(code: str, raw_dir: Path, delay_s: float) -> float | None:
    """Basin area (km²) of the gauge on its CEDEX Anuario de Aforos page, None when unknown."""
    if not re.fullmatch(r"A\d{3}", code):
        return None
    roea = "9" + code[1:]
    text = page_text(public_get(CEDEX.format(roea), raw_dir / f"{roea}.html", delay_s).decode("latin-1"))
    found = re.search(r"Sup\. cuenca estación: ([\d.,]+) km", text)
    return float(found.group(1).replace(".", "").replace(",", ".")) if found else None


def read_daily_csv(data: bytes) -> list[tuple[str, float]]:
    """(ISO date, mean m³/s) of a "Datos a la carta" daily CSV (point decimals), by date: the file
    lists the days with partial statistics after the others."""
    rows = []
    for row in csv.DictReader(io.StringIO(data.decode("utf-8-sig", "replace")), delimiter=";"):
        mean = row.get("MEDIA (m3/s)")
        if mean in (None, "", "-"):
            continue
        day = datetime.strptime(row["FECHA_GRUPO"], "%d/%m/%Y").date().isoformat()
        rows.append((day, float(mean)))
    return sorted(dict(rows).items())


def download_history(session: Session, signals: list[dict], raw_dir: Path, start: str) -> None:
    """Daily CSV of every signal (``raw_dir/<station>_<id>.csv``); one signal of a station per request,
    since the files of a request are named by station."""
    end = (date.today() - timedelta(days=1)).strftime("%d/%m/%Y")
    pending = [s for s in signals if not (raw_dir / f"{s['station']}_{s['id']}.csv").exists()]
    rounds: list[list[dict]] = []
    for s in pending:
        target = next((r for r in rounds if len(r) < CHUNK and all(x["station"] != s["station"] for x in r)), None)
        if target is None:
            rounds.append([s])
        else:
            target.append(s)
    for number, part in enumerate(rounds, start=1):
        query = urllib.parse.urlencode({"tipoConsolidado": "diario", "senalesSeleccionadas": ",".join(str(s["id"]) for s in part),
                                        "fechaIni": start, "fechaFin": end, "formato": "csv-en"})
        for attempt in range(3):
            try:
                archive = zipfile.ZipFile(io.BytesIO(session.get(f"/api/datos-historicos/obtenerDatosHistoricos?{query}", timeout=600)))
                break
            except Exception as error:  # noqa: BLE001 - retried, then the round is left for a later run
                print(f"retry {attempt}: {error!r}"[:200], flush=True)
                time.sleep(30)
                session.login()
        else:
            print("failed:", [s["id"] for s in part], flush=True)
            continue
        names = archive.namelist()
        for s in part:
            match = [n for n in names if re.search(rf"_{s['station']}[A-Z]", n)]
            (raw_dir / f"{s['station']}_{s['id']}.csv").write_bytes(archive.read(match[0]) if len(match) == 1 else b"")
        print(f"[{number}/{len(rounds)}] history downloaded", flush=True)
        time.sleep(5)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output-dir", default="build/debit-model/saih")
    parser.add_argument("--start", default="01/01/2000", help="first day, dd/mm/yyyy")
    parser.add_argument("--env-file", help="file with SAIHUSER= and SAIHPASS= lines")
    parser.add_argument("--delay-s", type=float, default=1.0, help="pause after each public page")
    args = parser.parse_args()

    out = Path(args.output_dir)
    for name in ("raw-info", "raw-cedex", "raw-history", "series"):
        (out / name).mkdir(parents=True, exist_ok=True)
    session = Session(*account(args.env_file))
    codes = [s["id"] for s in session.json("/api/datos-historicos/getEstaciones?tipoConsolidado=diario&tiposSenal=QRIO")]
    daily, quarter = [], []
    for i in range(0, len(codes), 50):
        stations = ",".join(codes[i:i + 50])
        daily += session.json(f"/api/datos-historicos/getSenales?tipoConsolidado=diario&tiposSenal=QRIO&estaciones={stations}")
        quarter += session.json(f"/api/datos-historicos/getSenales?tipoConsolidado=quinceminutal&tiposSenal=QRIO&estaciones={stations}")
    signals = [{"id": s["id"], "station": s["text"].split(" ")[0], "text": s["text"]} for s in daily]
    print(f"{len(codes)} gauges, {len(signals)} daily discharge signals", flush=True)
    download_history(session, signals, out / "raw-history", args.start)

    sites = []
    for code in codes:
        own = [s for s in signals if s["station"] == code]
        recent = (date.today() - timedelta(days=30)).isoformat()
        best, best_rows, best_key = None, [], None
        for s in own:
            path = out / "raw-history" / f"{code}_{s['id']}.csv"
            rows = read_daily_csv(path.read_bytes()) if path.exists() else []
            # A series still running, the station's total (river + canal or power plant: the natural
            # flow there) rather than the river alone, then the longest.
            key = (bool(rows) and rows[-1][0] >= recent, "TOTAL" in s["text"].upper(), len(rows))
            if rows and (best_key is None or key > best_key):
                best, best_rows, best_key = s, rows, key
        if best is None or not best_rows:
            continue
        info = station_info(code, out / "raw-info", args.delay_s)
        live = [q["id"] for q in quarter if q["text"] == best["text"]]
        sites.append({"code": code, **info, "areaKm2": cedex_area(code, out / "raw-cedex", args.delay_s),
                      "signal": live[0] if len(live) == 1 else None, "description": best["text"].split("-> ", 1)[-1]})
        (out / "series" / f"{code}.json").write_text(json.dumps({
            "code_site": code, "dates": [d for d, _ in best_rows], "q": [round(q * 1000.0, 1) for _, q in best_rows]}))
    (out / "sites.json").write_text(json.dumps(sites, ensure_ascii=False, indent=0))
    print(f"{len(sites)} gauges with a series, {sum(1 for s in sites if s['areaKm2'])} with a basin area, "
          f"{sum(1 for s in sites if s['signal'])} with a live signal", flush=True)


if __name__ == "__main__":
    main()
