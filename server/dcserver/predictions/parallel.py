"""Reading several providers at the same time: each on its own thread, one at a time per provider.

Most of a run used to be spent waiting for one provider after the other. The answers are stored by
one connection ([SharedDb]) whose calls never overlap.
"""
from __future__ import annotations

import copy
import sqlite3
import threading
import time
from collections.abc import Callable
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any

from .net import Net

# Enough for the slow providers not to wait for one another, few enough for the small server.
WORKERS = 6


class _Rows(list):
    def fetchone(self) -> tuple | None:
        return self[0] if self else None

    def fetchall(self) -> list[tuple]:
        return list(self)


class SharedDb:
    """An sqlite connection the reading threads share: a statement runs alone and its rows are read
    before the next one."""

    def __init__(self, path: Path) -> None:
        self._connection = sqlite3.connect(path, check_same_thread=False)
        self._lock = threading.RLock()

    def execute(self, sql: str, parameters: tuple = ()) -> _Rows:
        with self._lock:
            return _Rows(self._connection.execute(sql, parameters))

    def executescript(self, script: str) -> None:
        with self._lock:
            self._connection.executescript(script)

    def commit(self) -> None:
        with self._lock:
            self._connection.commit()

    def close(self) -> None:
        with self._lock:
            self._connection.close()


_calls_lock = threading.Lock()


def with_own_net(net: Net, task: Callable[[Net], dict[str, Any]]) -> dict[str, Any]:
    """[task] with a copy of [net] for its thread: the readers count their own calls on it, added to
    [net]'s at the end."""
    mine = copy.copy(net)
    mine.calls = 0
    try:
        return task(mine)
    finally:
        with _calls_lock:
            net.calls += mine.calls


def run_all(tasks: dict[str, Callable[[], dict[str, Any]]]) -> dict[str, dict[str, Any]]:
    """The report of each task, in the order of [tasks], with its duration; an exception becomes the
    ``error`` of its task and never stops the others."""

    def one(task: Callable[[], dict[str, Any]]) -> dict[str, Any]:
        started = time.monotonic()
        try:
            report = task()
        except Exception as error:  # noqa: BLE001 - one provider never stops the others
            report = {"error": repr(error)[:300]}
        report["seconds"] = round(time.monotonic() - started)
        return report

    if not tasks:
        return {}
    with ThreadPoolExecutor(max_workers=min(WORKERS, len(tasks)), thread_name_prefix="reader") as pool:
        futures = {name: pool.submit(one, task) for name, task in tasks.items()}
        return {name: future.result() for name, future in futures.items()}
