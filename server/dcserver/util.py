"""Small helpers shared by the services and the jobs: UTC timestamps and the exclusive file lock."""
from __future__ import annotations

import contextlib
import fcntl
import time
from collections.abc import Callable, Iterator
from datetime import datetime, timezone
from pathlib import Path


def iso_utc(moment: float) -> str:
    """[moment] (Unix seconds) as `2026-12-09T08:00:00Z`, whole seconds."""
    return datetime.fromtimestamp(moment, timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


@contextlib.contextmanager
def exclusive_file_lock(
    path: Path,
    busy: Callable[[], BaseException],
    wait_s: float = 0.0,
    poll_s: float = 1.0,
    sleep: Callable[[float], None] = time.sleep,
) -> Iterator[None]:
    """An exclusive `flock` on [path] (created with its folder). When another process holds it, waits up
    to [wait_s] seconds, polling every [poll_s], then raises what [busy] returns."""
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("a+") as handle:
        deadline = time.monotonic() + wait_s
        while True:
            try:
                fcntl.flock(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
                break
            except BlockingIOError as exc:
                if time.monotonic() >= deadline:
                    raise busy() from exc
                sleep(poll_s)
        try:
            yield
        finally:
            fcntl.flock(handle.fileno(), fcntl.LOCK_UN)
