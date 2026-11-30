"""Read-only diagnosis of the debit estimates job: why located canyons are missing from the
published file (no grid cell yet, archive window incomplete...), the Open-Meteo budget and the
last runs. Writes nothing.

On the VPS, in the jobs container (it sees /srv/dc/data, /srv/dc/publish and the repository):
    cd /srv/dc/repo/server/deploy
    docker compose run --rm --no-deps -T --entrypoint python jobs /srv/dc/repo/server/tools/predictions_diag.py [PROBE]
PROBE (default 0): number of incomplete cells to test against Open-Meteo (3 light calls each).
"""
import base64
import collections
import gzip
import json
import os
import sqlite3
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path

from dcserver.predictions import weather as W
from dcserver.predictions.job import load_catalog

DATA = Path(os.environ.get("DC_DATA_DIR", "/srv/dc/data"))
PUBLISH = Path(os.environ.get("DC_PUBLISH_DIR", "/srv/dc/publish"))
PROBE = int(sys.argv[1]) if len(sys.argv) > 1 else 0
UA = os.environ.get("DC_USER_AGENT") or "dcserver-diagnostic"

catalog = load_catalog(DATA / "catalog" / "current.db")
v1 = PUBLISH / "v1"
manifest = json.loads(base64.b64decode(json.loads((v1 / "manifest.json").read_text())["payload"]))
published = json.loads(gzip.decompress((v1 / manifest["predictions"]["path"]).read_bytes()))
estimated = {int(k) for k in published["canyons"]}

db = sqlite3.connect(f"file:{DATA / 'predictions' / 'weather.sqlite3'}?mode=ro", uri=True)
rows = {r[0]: r for r in db.execute("SELECT canyon_id, latitude, longitude, cell, elevation, timezone FROM canyon")}
today = datetime.now(timezone.utc).date()
first = W.epoch_day(today - timedelta(days=W.WINDOW_DAYS))
stable = W.epoch_day(today - timedelta(days=W.ARCHIVE_REFRESH_DAYS + 1))
needed = stable - first + 1
archive_days = dict(db.execute(
    "SELECT cell, COUNT(*) FROM cell_daily WHERE source = 'A' AND precip IS NOT NULL AND temp0 IS NOT NULL "
    "AND day BETWEEN ? AND ? GROUP BY cell", (first, stable),
))

located = {i: c for i, c in catalog.items() if c.target is not None}
print(f"Fichier publié : {published['generatedAt']}, {len(estimated)} canyons estimés")
print(f"Catalogue : {len(catalog)} canyons du site, {len(located)} localisés, {len(catalog) - len(located)} sans point GPS")

causes = collections.defaultdict(list)
incomplete_cells = collections.defaultdict(list)
for canyon_id, canyon in sorted(located.items()):
    if canyon_id in estimated:
        continue
    row = rows.get(canyon_id)
    latitude, longitude, _ = canyon.target
    if row is None:
        causes["1 absent du stock météo"].append(canyon_id)
    elif abs(row[1] - latitude) > 1e-7 or abs(row[2] - longitude) > 1e-7:
        causes["2 point déplacé, à relocaliser"].append(canyon_id)
    elif row[3] is None:
        causes["3 pas encore de maille (localisation)"].append(canyon_id)
    elif row[4] is None:
        causes["4 maille sans altitude"].append(canyon_id)
    elif archive_days.get(row[3], 0) < needed:
        have = archive_days.get(row[3], 0)
        causes["5 archive vide" if have == 0 else "6 archive partielle"].append(canyon_id)
        incomplete_cells[row[3]].append(canyon_id)
    else:
        causes["7 prêt mais pas estimé"].append(canyon_id)

print(f"\nLocalisés sans estimation : {sum(len(v) for v in causes.values())}")
for cause in sorted(causes):
    ids = causes[cause]
    regions = collections.Counter(located[i].canyon.get("region") or "?" for i in ids).most_common(6)
    print(f"  {cause[2:]} : {len(ids)}  ({', '.join(f'{r} {n}' for r, n in regions)})")
    print(f"      ex. {ids[:12]}")

if incomplete_cells:
    print(f"\nMailles à l'archive incomplète : {len(incomplete_cells)} (il faut {needed} jours)")
    for cell, ids in sorted(incomplete_cells.items(), key=lambda kv: -len(kv[1]))[:15]:
        print(f"  {cell}  {archive_days.get(cell, 0):3d} j  canyons {ids[:6]}")

columns = {row[1] for row in db.execute("PRAGMA table_info(cell)")}
if "archive_cell" in columns:
    other = db.execute("SELECT COUNT(*) FROM cell WHERE archive_cell IS NOT NULL AND archive_cell != cell").fetchone()[0]
    print(f"\nMailles dont l'archive ERA5 vient d'un autre point de grille qu'IFS : {other}")

print("\nBudget Open-Meteo (appels comptés par jour) :")
for day, calls in db.execute("SELECT day, calls FROM budget ORDER BY day DESC LIMIT 7"):
    print(f"  {day}  {calls:7.0f}")

reports = sorted((DATA / "reports").glob("predictions-*.json"))[-8:]
print("\nDerniers passages (localisations, prévisions, archives remplies, appels du jour, mailles complètes, refus de maille, erreurs) :")
for path in reports:
    report = json.loads(path.read_text())
    w = report.get("weather", {})
    print(
        f"  {path.name[12:28]}  loc {w.get('locate', 0):3d}  prév {w.get('forecast', 0):4d}  arch {w.get('archiveFill', 0):3d}"
        f"  appels {w.get('callsToday', 0):6.0f}  complètes {w.get('cellsComplete', '?')}/{w.get('cells', '?')}"
        f"  refus {len(w.get('mismatches', []))}  erreurs {len(w.get('errors', []))}  estimés {report.get('estimated', '?')}"
    )
for path in reports[-2:]:
    w = json.loads(path.read_text()).get("weather", {})
    for kind in ("mismatches", "errors"):
        for line in w.get(kind, [])[:8]:
            print(f"  [{path.name[12:28]} {kind}] {line}")


def call(url, **params):
    full = f"{url}?{urllib.parse.urlencode(params)}"
    with urllib.request.urlopen(urllib.request.Request(full, headers={"User-Agent": UA}), timeout=60) as response:
        payload = json.loads(response.read().decode("utf-8"))
    time.sleep(1.5)
    return W.cell_key(payload["latitude"], payload["longitude"]), payload.get("elevation")


if PROBE:
    day = (today - timedelta(days=20)).isoformat()
    print(f"\nTest Open-Meteo de {min(PROBE, len(incomplete_cells))} mailles (prévision IFS / archive ERA5 au point / ERA5 au centre de la maille, cell_selection=nearest) :")
    for cell, ids in sorted(incomplete_cells.items(), key=lambda kv: -len(kv[1]))[:PROBE]:
        point = db.execute(
            "SELECT latitude, longitude FROM canyon WHERE cell = ? AND elevation IS NOT NULL ORDER BY canyon_id LIMIT 1", (cell,)
        ).fetchone()
        if point is None:
            print(f"  {cell}: aucun canyon avec altitude")
            continue
        try:
            ifs = call(W.FORECAST_URL, latitude=point[0], longitude=point[1], daily="precipitation_sum", forecast_days=1,
                       models=W.FORECAST_MODEL, timezone="auto")
            era = call(W.ARCHIVE_URL, latitude=point[0], longitude=point[1], start_date=day, end_date=day,
                       daily="precipitation_sum", models=W.ARCHIVE_MODEL, timezone="auto")
            cell_latitude, cell_longitude = (float(part) for part in cell.split(","))
            nearest = call(W.ARCHIVE_URL, latitude=cell_latitude, longitude=cell_longitude, start_date=day, end_date=day,
                           daily="precipitation_sum", models=W.ARCHIVE_MODEL, timezone="auto", cell_selection="nearest")
        except Exception as error:  # noqa: BLE001
            print(f"  {cell}: {error!r}"[:200])
            continue
        print(f"  {cell}  IFS {ifs[0]} ({ifs[1]} m)  ERA5 {era[0]} ({era[1]} m) {'=' if era[0] == cell else '≠'}"
              f"  ERA5 nearest {nearest[0]} ({nearest[1]} m) {'=' if nearest[0] == cell else '≠'}")
