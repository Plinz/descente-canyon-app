"""Rain of the ARPAS rain gauges (Sardinia, use authorised by e-mail, no key), calendar days.

One layer, ``Letture_centraline``: for every station the last 7 days up to yesterday (``day1``..
``day7``, midnight UTC of the day, and ``pcg1``..``pcg7``, mm), updated each morning. Whether the day
is the local or the UTC one is not known; the training's history (yearly tables, up to 2023) has
no day in common with it.
"""
from __future__ import annotations

from datetime import datetime, timezone
from typing import Iterator
from zoneinfo import ZoneInfo

from ..days import epoch_day
from . import Day, Read

PREFIX = "SAR_"
ZONE = ZoneInfo("Europe/Rome")
URL = "https://services6.arcgis.com/VdOe78ROZ6pyB2c8/arcgis/rest/services/Letture_centraline/FeatureServer/0/query"
FIELDS = ",".join(["Cod_Staz", *(f"{name}{i}" for i in range(1, 8) for name in ("day", "pcg"))])
PAGE = 1000
MAX_PAGES = 5
MAX_DAY_MM = 1000.0


def read(ctx: Read) -> Iterator[Day]:
    offset = 0
    for _ in range(MAX_PAGES):
        answer = ctx.net.get_json(URL, {"where": "1=1", "outFields": FIELDS, "returnGeometry": "false", "f": "json",
                                        "resultOffset": offset, "resultRecordCount": PAGE})
        if "error" in answer:
            raise RuntimeError(f"ArcGIS: {answer['error']}")
        features = answer["features"]
        for feature in features:
            row = {key.lower(): value for key, value in feature["attributes"].items()}
            code = PREFIX + str(row.get("cod_staz"))
            if code not in ctx.stations:
                continue
            for i in range(1, 8):
                stamp, mm = row.get(f"day{i}"), row.get(f"pcg{i}")
                if stamp is None or mm is None or not 0 <= mm <= MAX_DAY_MM:
                    continue
                day = epoch_day(datetime.fromtimestamp(stamp / 1000, timezone.utc).date())
                if ctx.first_day <= day < ctx.today:
                    yield Day(code, day, round(float(mm), 1))
        offset += len(features)
        if not features or not answer.get("exceededTransferLimit"):
            return
