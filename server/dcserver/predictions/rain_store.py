"""The rain of the networks of ``rain_networks``: their assets, the values read and their refresh,
kept in ``predictions/rain-networks.sqlite3`` over the days the features read."""
from __future__ import annotations

import json
import math
from collections import defaultdict
from datetime import datetime, timedelta
from pathlib import Path
from types import ModuleType
from typing import Any

from . import parallel as P
from . import rain_networks as NETWORKS
from .days import epoch_day
from .net import Net
from .rain_limits import MAX_DAY_MM, confirmed

ASSET_DIR = Path("modele_statistique")
# The features read the 30 days before J-2 (meteofrance.features_v2): kept with a margin.
KEPT_DAYS = 40
# The series of a network's gauges do not all end the same day: the days are read from the earliest end,
# leaving out the gauges stopped this long before the latest one.
STOPPED_DAYS = 30
# A sample is only useful until its day is complete.
KEPT_SAMPLE_DAYS = 5
MIN_PART_OF_DAY = 22 / 24
SECONDS_A_DAY = 86400


def asset_path(prefix: str) -> Path:
    return ASSET_DIR / f"{prefix.lower()}rain.json"


class RainStore:
    def __init__(self, repo: Path, path: Path, readers: dict[str, ModuleType] | None = None) -> None:
        self.readers = NETWORKS.readers() if readers is None else readers
        # prefix -> {code: entry}, for the networks with an asset.
        self.stations: dict[str, dict[str, dict]] = {}
        for prefix in self.readers:
            asset = repo / asset_path(prefix)
            if asset.exists():
                self.stations[prefix] = json.loads(asset.read_text(encoding="utf-8"))["stations"]
        path.parent.mkdir(parents=True, exist_ok=True)
        self.db = P.SharedDb(path)
        self.db.executescript(
            """
            CREATE TABLE IF NOT EXISTS rain (code TEXT NOT NULL, day INTEGER NOT NULL, mm REAL NOT NULL, final INTEGER NOT NULL,
                                             PRIMARY KEY (code, day));
            CREATE TABLE IF NOT EXISTS sample (code TEXT NOT NULL, end INTEGER NOT NULL, mm REAL NOT NULL, PRIMARY KEY (code, end));
            """
        )

    def close(self) -> None:
        self.db.close()

    def sampled_codes(self) -> set[str]:
        """The gauges with hours kept (``sample``), whatever their days."""
        return {code for (code,) in self.db.execute("SELECT DISTINCT code FROM sample")}

    def prefix_of(self, code: str) -> str | None:
        return next((prefix for prefix in self.stations if code.startswith(prefix)), None)

    def refresh(self, net: Net, now: float, only: set[str] | None = None) -> dict[str, Any]:
        """Reads every network, or those of the prefixes [only], for the gauges of its asset, at the
        same time (each has its own site). Returns the report, by network."""
        tasks = {}
        for prefix, stations in sorted(self.stations.items()):
            if stations and (only is None or prefix in only):
                tasks[prefix.rstrip("_").lower()] = (
                    lambda prefix=prefix, stations=stations: P.with_own_net(
                        net, lambda mine: self._refresh(self.readers[prefix], stations, mine, now)))
        return P.run_all(tasks)

    def _refresh(self, reader: ModuleType, stations: dict[str, dict], net: Net, now: float) -> dict[str, Any]:
        today = epoch_day(datetime.fromtimestamp(now, reader.ZONE).date())
        ends = [epoch_day(datetime.fromisoformat(s["seriesEnd"]).date()) for s in stations.values()]
        series_end = min(end for end in ends if end >= max(ends) - STOPPED_DAYS)
        context = NETWORKS.Read(net, stations, max(series_end + 1, today - 1 - KEPT_DAYS), today)
        calls = net.calls
        days = samples = 0
        for code, day in self.db.execute("SELECT code, day FROM rain WHERE day >= ? AND code LIKE ? ESCAPE '!'",
                                         (context.first_day, _like(reader.PREFIX))):
            context.kept.setdefault(int(day), set()).add(code)
        try:
            for item in reader.read(context):
                if item.code not in stations or item.mm is None or not 0 <= item.mm <= MAX_DAY_MM:
                    continue
                if isinstance(item, NETWORKS.Sample):
                    self.db.execute("INSERT OR REPLACE INTO sample VALUES (?, ?, ?)", (item.code, int(item.end), float(item.mm)))
                    samples += 1
                elif item.day < today:
                    self._put(item.code, item.day, float(item.mm), item.final)
                    days += 1
        except Exception as error:  # noqa: BLE001 - one network never stops the others
            context.errors.append(repr(error)[:200])
        if samples:
            self._add_up(reader, stations, today, int(now) - KEPT_SAMPLE_DAYS * SECONDS_A_DAY)
        self.db.execute("DELETE FROM rain WHERE day < ? AND code LIKE ? ESCAPE '!'", (today - 1 - KEPT_DAYS, _like(reader.PREFIX)))
        self.db.execute("DELETE FROM sample WHERE end < ? AND code LIKE ? ESCAPE '!'",
                        (int(now) - KEPT_SAMPLE_DAYS * SECONDS_A_DAY, _like(reader.PREFIX)))
        with_yesterday = self.db.execute("SELECT COUNT(*) FROM rain WHERE day = ? AND code LIKE ? ESCAPE '!'",
                                         (today - 1, _like(reader.PREFIX))).fetchone()[0]
        self.db.commit()
        return {"gauges": len(stations), "calls": net.calls - calls, "days": days, "samples": samples,
                "withYesterday": with_yesterday, "errors": context.errors[:5]}

    def _put(self, code: str, day: int, mm: float, final: bool) -> None:
        self.db.execute(
            "INSERT INTO rain VALUES (?, ?, ?, ?) ON CONFLICT(code, day) DO UPDATE SET mm = excluded.mm, final = excluded.final"
            " WHERE excluded.final >= rain.final",
            (code, day, round(mm, 1), int(final)))

    def _add_up(self, reader: ModuleType, stations: dict[str, dict], today: int, dropped_before: int) -> None:
        """The days whose samples are there. A day started before [dropped_before] may have lost its first
        samples: it is only added up when it has no value yet, never over the sum of all of them."""
        per_day = getattr(reader, "SAMPLES_PER_DAY", 24)
        period = SECONDS_A_DAY / per_day
        offset = timedelta(hours=getattr(reader, "DAY_OFFSET_HOURS", 0))
        values: dict[tuple[str, int], list[float]] = defaultdict(list)
        maybe_cut: set[int] = set()
        for code, end, mm in self.db.execute("SELECT code, end, mm FROM sample WHERE code LIKE ? ESCAPE '!'", (_like(reader.PREFIX),)):
            # The period ending at the stamp belongs to the day it started in.
            start = datetime.fromtimestamp(end - period, reader.ZONE) - offset
            day = epoch_day(start.date())
            values[(code, day)].append(mm)
            day_start = datetime.combine(start.date(), datetime.min.time(), reader.ZONE) + offset
            if day_start.timestamp() < dropped_before:
                maybe_cut.add(day)
        for (code, day), found in values.items():
            if code in stations and day < today and len(found) >= math.ceil(per_day * MIN_PART_OF_DAY) and sum(found) <= MAX_DAY_MM:
                if day not in maybe_cut or not self._has(code, day):
                    self._put(code, day, sum(found), final=False)

    def _has(self, code: str, day: int) -> bool:
        return self.db.execute("SELECT 1 FROM rain WHERE code = ? AND day = ?", (code, day)).fetchone() is not None

    def daily(self, codes: list[str]) -> dict[str, dict[int, float]]:
        """Rain by epoch day of the gauges [codes]: the asset's last days, then the days read here."""
        out: dict[str, dict[int, float]] = {}
        for code in codes:
            prefix = self.prefix_of(code)
            if prefix is None or code not in self.stations[prefix]:
                continue
            stations = self.stations[prefix]
            values = confirmed(stations, code, self._values(stations, code), lambda c: self._values(stations, c))
            if values:
                out[code] = values
        return out

    def values(self, code: str) -> dict[int, float]:
        """Rain by epoch day of one gauge as kept, extreme days included (health.py)."""
        return self._values(self.stations[self.prefix_of(code)], code)

    def _values(self, stations: dict[str, dict], code: str) -> dict[int, float]:
        station = stations[code]
        values: dict[int, float] = {}
        start = station.get("recentStart")
        for offset, mm in enumerate(station.get("recent") or []):
            if start is not None and mm is not None:
                values[int(start) + offset] = float(mm)
        for day, mm in self.db.execute("SELECT day, mm FROM rain WHERE code = ?", (code,)):
            values[int(day)] = float(mm)
        return values


def _like(prefix: str) -> str:
    return prefix.replace("_", "!_") + "%"
