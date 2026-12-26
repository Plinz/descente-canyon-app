"""Vigilance job: Météo-France's bulletin, read every ten minutes and published when it changes.

Météo-France puts each bulletin of the mainland in an open bucket (no key, Licence Ouverte 2.0) seconds
after it is issued: at 06:00 and 16:00 in Paris, and in between when the weather calls for it. The
bucket's index names the bulletins (asked with its ETag: usually "not modified"); the last one is read
and only what can raise a torrent is kept: storms, rain, floods.

The published file (the manifest's ``vigilance``), gzipped:

    {"schema": 1, "issuedAt": epoch s, "from": epoch s, "until": epoch s,
     "departments": {"74": {"name": "Haute-Savoie", "url": "https://...", "warnings": [["STORM", 2, from, until]]},
                     "974": {"name": "La Réunion", "url": "https://..."}},
     "canyons": {"2146": ["74"]}}

A department without ``warnings`` is not in the bulletin (overseas); an empty list is green. Levels: 2
yellow, 3 orange, 4 red. The app judges by ``issuedAt`` whether a later bulletin should have come since,
so a stopped job, a stopped bucket and a phone without network all show the same way.

Whatever cannot be read leaves the last file as it is.
"""
from __future__ import annotations

import gzip
import json
import time
import urllib.error
from collections.abc import Callable
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from .. import manifest
from ..config import Settings
from ..predictions.net import Net, read_bounded
from ..publish import atomic_write_bytes
from ..util import exclusive_file_lock, iso_utc
from . import departments as D

SCHEMA = 1
ENTRY = "vigilance"
BUCKET = "https://meteofrance.s3.sbg.io.cloud.ovh.net/data/vigilance"
INDEX_URL = f"{BUCKET}/vigilance-hexagone-tree.json"
BULLETIN_FILE = "CDP_CARTE_EXTERNE.json"
STATE = "vigilance.json"
REPORT = "vigilance-latest.json"
INDEX_MAX_BYTES = 20 * 1024 * 1024
BULLETIN_MAX_BYTES = 10 * 1024 * 1024

# Météo-France's phenomenon ids -> the app's names.
PHENOMENA = {"3": "STORM", "2": "RAIN", "4": "FLOOD"}
YELLOW, RED = 2, 4


class BadBulletin(ValueError):
    """An answer that is not a bulletin this job can trust."""


class NotModified(Exception):
    pass


class _Busy(RuntimeError):
    pass


def _epoch(value: str) -> int:
    moment = datetime.fromisoformat(value.replace("Z", "+00:00"))
    if moment.tzinfo is None:
        raise BadBulletin(f"a time without zone: {value}")
    return int(moment.timestamp())


def last_bulletin(index: dict[str, Any]) -> str:
    """Path of the newest bulletin in the bucket's index ({year: {month: {day: {HHMMSS: [files]}}}})."""
    found = [
        f"{year}/{month}/{day}/{moment}"
        for year, months in index.items()
        for month, days in months.items()
        for day, moments in days.items()
        for moment, files in moments.items()
        if BULLETIN_FILE in files
    ]
    if not found:
        raise BadBulletin("no bulletin in the index")
    return f"metropole/{max(found)}/{BULLETIN_FILE}"


def _merged(spans: list[tuple[str, int, int, int]]) -> list[list[Any]]:
    """The spans of a department, those that follow each other at the same level joined (over midnight)."""
    joined: list[list[Any]] = []
    for name, level, start, end in sorted(spans, key=lambda s: (s[0], s[2])):
        last = joined[-1] if joined else None
        if last and last[0] == name and last[1] == level and last[3] >= start:
            last[3] = max(last[3], end)
        else:
            joined.append([name, level, start, end])
    return sorted(joined, key=lambda s: (s[2], -s[1], s[0]))


def parse(bulletin: dict[str, Any]) -> dict[str, Any]:
    """What the published file keeps of a bulletin; [BadBulletin] when a department is missing."""
    try:
        periods = bulletin["product"]["periods"]
        spans: dict[str, list[tuple[str, int, int, int]]] = {code: [] for code in D.MAINLAND}
        for period in periods:
            begin, end = _epoch(period["begin_validity_time"]), _epoch(period["end_validity_time"])
            domains = {domain["domain_id"]: domain for domain in period["timelaps"]["domain_ids"]}
            missing = sorted(set(D.MAINLAND) - set(domains))
            if missing:
                raise BadBulletin(f"departments missing: {', '.join(missing[:5])}")
            for code, kept in spans.items():
                for item in domains[code]["phenomenon_items"]:
                    name = PHENOMENA.get(str(item["phenomenon_id"]))
                    if name is None:
                        continue
                    # Floods have a colour for the day, without hours.
                    laps = item.get("timelaps_items") or [
                        {"begin_time": period["begin_validity_time"], "end_time": period["end_validity_time"],
                         "color_id": item["phenomenon_max_color_id"]}
                    ]
                    for lap in laps:
                        level = int(lap["color_id"])
                        start, stop = max(begin, _epoch(lap["begin_time"])), min(end, _epoch(lap["end_time"]))
                        if YELLOW <= level <= RED and start < stop:
                            kept.append((name, level, start, stop))
        if not periods:
            raise BadBulletin("no period")
        return {
            "issuedAt": _epoch(bulletin["meta"]["product_datetime"]),
            "from": min(_epoch(p["begin_validity_time"]) for p in periods),
            "until": max(_epoch(p["end_validity_time"]) for p in periods),
            "warnings": {code: _merged(kept) for code, kept in spans.items()},
        }
    except (KeyError, TypeError, AttributeError) as error:
        raise BadBulletin(f"unexpected bulletin: {error!r}") from error


def payload(parsed: dict[str, Any], canyons: dict[int, list[str]]) -> dict[str, Any]:
    used = sorted({code for codes in canyons.values() for code in codes})
    described: dict[str, Any] = {}
    for code in used:
        if code in D.OVERSEAS:
            described[code] = {"name": D.OVERSEAS[code][0], "url": D.page_url(code)}
        else:
            described[code] = {"name": D.MAINLAND[code], "url": D.page_url(code), "warnings": parsed["warnings"][code]}
    return {
        "schema": SCHEMA,
        "issuedAt": parsed["issuedAt"],
        "from": parsed["from"],
        "until": parsed["until"],
        "departments": described,
        "canyons": {str(canyon_id): codes for canyon_id, codes in sorted(canyons.items())},
    }


def _fetch_index(net: Net, etag: str | None) -> tuple[dict[str, Any], str | None]:
    try:
        response = net.open(INDEX_URL, headers={"If-None-Match": etag} if etag else None)
    except urllib.error.HTTPError as error:
        if error.code == 304:
            raise NotModified from None
        raise
    with response:
        return json.loads(read_bounded(response, INDEX_MAX_BYTES, INDEX_URL)), response.headers.get("ETag")


def _load_state(path: Path) -> dict[str, Any]:
    try:
        state = json.loads(path.read_text(encoding="utf-8"))
        return state if isinstance(state, dict) and state.get("schema") == SCHEMA else {}
    except (OSError, ValueError):
        return {}


def _read(settings: Settings, net: Net, report: dict[str, Any]) -> None:
    state_path = settings.data_dir / STATE
    state = _load_state(state_path)
    try:
        index, etag = _fetch_index(net, state.get("etag"))
        path = last_bulletin(index)
        if path != state.get("path"):
            parsed = parse(net.get_json(f"{BUCKET}/{path}", max_bytes=BULLETIN_MAX_BYTES))
            # An older bulletin put in the bucket again never replaces a newer one.
            if parsed["issuedAt"] >= (state.get("bulletin") or {}).get("issuedAt", 0):
                state.update(path=path, bulletin=parsed)
        state["etag"] = etag
    except NotModified:
        pass
    parsed = state.get("bulletin")
    if parsed is None:
        raise BadBulletin("no bulletin read yet")
    report["issuedAt"] = iso_utc(parsed["issuedAt"])
    canyons = D.of_canyons(settings.data_dir / "catalog" / "current.db")
    text = json.dumps(payload(parsed, canyons), ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    # The same bytes for the same content: the file keeps its name, the phones download nothing.
    data = gzip.compress(text.encode("utf-8"), compresslevel=9, mtime=0)
    _, changed = manifest.publish_entry(settings, ENTRY, SCHEMA, data, iso_utc(parsed["issuedAt"]))
    report.update({"published": changed, "canyons": len(canyons), "size": len(data),
                   "departmentsWarned": sum(1 for found in parsed["warnings"].values() if found)})
    # Kept last: a run cut before this one is simply done again.
    atomic_write_bytes(state_path, json.dumps({**state, "schema": SCHEMA}, ensure_ascii=False).encode("utf-8"))


def run(settings: Settings, *, net: Net | None = None, clock: Callable[[], float] = time.time) -> dict[str, Any]:
    report: dict[str, Any] = {"job": ENTRY, "startedAt": iso_utc(clock()), "published": False}
    try:
        with exclusive_file_lock(settings.data_dir / "vigilance.lock", lambda: _Busy()):
            _read(settings, net or Net(settings.user_agent, {}, timeout=30), report)
    except _Busy:
        return {**report, "aborted": "ALREADY_RUNNING"}
    except (OSError, ValueError) as error:
        report.update({"aborted": "BAD_BULLETIN" if isinstance(error, BadBulletin) else "NOT_READ", "detail": repr(error)[:300]})
    except Exception as error:  # noqa: BLE001 - the last file stays, the report says why
        report.update({"aborted": "FAILED", "detail": repr(error)[:300]})
    # One file, written again each time (as reports-latest.json).
    atomic_write_bytes(settings.reports_dir / REPORT, json.dumps(report, ensure_ascii=False, indent=2).encode("utf-8"))
    return report
