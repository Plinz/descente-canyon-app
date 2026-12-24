"""The readers run side by side, and how often the rivers are read."""
from __future__ import annotations

import threading
import time

from dcserver.predictions import live_rivers as LR
from dcserver.predictions import parallel as P

NOW = 1_796_000_000.0


def test_the_rivers_are_due_a_little_under_an_hour_after_the_last_reading(tmp_path):
    assert LR.due(tmp_path, NOW)
    LR.read(tmp_path, NOW)
    assert not LR.due(tmp_path, NOW + 45 * 60)
    assert LR.due(tmp_path, NOW + 59 * 60)
    (tmp_path / LR.STATE).write_text("broken")
    assert LR.due(tmp_path, NOW)


def test_the_readers_run_together_and_one_failing_is_only_its_own_error():
    together = threading.Barrier(3, timeout=10)

    def reader():
        together.wait()  # passes only when the three are running at the same time
        return {"calls": 1}

    def broken():
        together.wait()
        raise OSError("down")

    report = P.run_all({"a": reader, "b": broken, "c": reader})
    assert list(report) == ["a", "b", "c"]
    assert report["a"]["calls"] == 1 and "down" in report["b"]["error"] and all("seconds" in r for r in report.values())
    assert P.run_all({}) == {}


def test_the_calls_of_each_reader_are_added_up():
    class Net:
        calls = 0

    net = Net()

    def reader(mine):
        for _ in range(50):
            mine.calls += 1
            time.sleep(0)
        return {"calls": mine.calls}

    report = P.run_all({str(i): lambda: P.with_own_net(net, reader) for i in range(4)})
    assert [r["calls"] for r in report.values()] == [50] * 4 and net.calls == 200


def test_threads_share_one_database(tmp_path):
    db = P.SharedDb(tmp_path / "x.sqlite3")
    db.executescript("CREATE TABLE t (a INTEGER)")

    def writer():
        for value in range(100):
            db.execute("INSERT INTO t VALUES (?)", (value,))
        return {}

    report = P.run_all({str(i): writer for i in range(5)})
    db.commit()
    assert not any("error" in r for r in report.values())
    assert db.execute("SELECT COUNT(*) FROM t").fetchone() == (500,)
    db.close()
