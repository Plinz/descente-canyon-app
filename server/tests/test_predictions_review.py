from __future__ import annotations

import json
from datetime import date, datetime, timedelta, timezone

import numpy as np

from dcserver.predictions import journal as JL
from dcserver.predictions import reports as RP
from dcserver.predictions import review as RV
from dcserver.predictions import weather as W

from .test_admin import PAGE, admin_settings, login, no_failure_delay, tunnel  # noqa: F401

TODAY = date(2027, 1, 10)


class Estimate:
    def __init__(self, day, high, horizon=0, rank=None, level=None, threshold=0.3):
        self.date, self.horizon, self.high_threshold = day, horizon, threshold
        self.probabilities = [0.0, 0.0, 1.0 - high, high, 0.0, 0.0]
        self.rank = rank if rank is not None else (3 if high >= threshold else 2)
        self.level = level or ("HIGH" if high >= threshold or self.rank >= 3 else "MEDIUM")


def at(day: date, hour: int) -> float:
    return datetime(day.year, day.month, day.day, hour, 20, tzinfo=timezone.utc).timestamp()


def filled(tmp_path, cases, **logged):
    """A journal with one estimate at 00:20 per (canyon, day, high-flow probability, reported rank)."""
    journal = JL.Journal(tmp_path)
    reports: dict[int, list] = {}
    for canyon_id, day, high, truth in cases:
        journal.record(at(day, 0), "m1", [JL.Logged(canyon_id, Estimate(day, high), logged.get("features"))], feature_names=logged.get("names"))
        reports.setdefault(canyon_id, []).append((W.epoch_day(day), truth))
        journal.update(lambda c: reports.get(c, []), day, at(day, 1))
    return journal, reports


def test_the_review_counts_missed_high_flows_false_alerts_and_calibration_by_month(tmp_path):
    december, january = date(2026, 12, 20), date(2027, 1, 5)
    journal, _ = filled(tmp_path, [
        (1, december, 0.6, 3), (2, december, 0.1, 5), (3, december, 0.4, 2), (4, december, 0.1, 2),
        (1, january, 0.2, 4),
    ])
    review = RV.build(journal, TODAY, lambda c: f"Canyon {c}")
    (view,) = review["views"]
    assert (view["horizon"], view["slot"]) == (0, 0)
    assert [m["month"] for m in view["months"]] == ["2027-01", "2026-12"]
    of_december = view["months"][1]
    assert (of_december["reports"], of_december["highReports"], of_december["missed"]) == (4, 2, 1)
    assert (of_december["flagged"], of_december["falseAlerts"]) == (2, 1)
    assert of_december["calibration"]["expected"] == 1.2 and of_december["calibration"]["observed"] == 2
    assert view["total"]["reports"] == 5 and view["total"]["missed"] == 2
    # An alert from 20 % would have seen the one of January, with no more false alert.
    by_threshold = {t["threshold"]: t for t in view["thresholds"]}
    assert by_threshold[0.3]["missed"] == 2 and by_threshold[0.2]["missed"] == 1
    assert by_threshold[0.2]["falseAlerts"] == 1 and by_threshold[0.1]["falseAlerts"] == 2
    assert [(c["canyonId"], c["name"], c["reported"]) for c in review["cases"]["missed"]] == [(1, "Canyon 1", 4), (2, "Canyon 2", 5)]
    assert [c["canyonId"] for c in review["cases"]["falseAlerts"]] == [3]
    journal.close()


def test_a_missed_high_flow_tells_what_the_estimate_read_and_the_later_runs(tmp_path):
    day = date(2027, 1, 5)
    names = ["histLastRank", "histDaysSinceLast", "wPrecip3d", "mfRain3"]
    journal = JL.Journal(tmp_path)
    journal.record(at(day, 0), "m1", [JL.Logged(1, Estimate(day, 0.21), np.array([0, 36, 60.4, RV.MISSING], dtype=np.float32))], feature_names=names)
    journal.record(at(day, 12), "m1", [JL.Logged(1, Estimate(day, 0.43), np.array([0, 36, 60.4, 53.6], dtype=np.float32))], feature_names=names)
    journal.update(lambda c: [(W.epoch_day(day), 3)], day, at(day, 20))
    (case,) = RV.build(journal, TODAY)["cases"]["missed"]
    assert case["read"] == {"lastRank": 0.0, "lastDays": 36.0, "rain3d": 60.4}
    assert [(r["slot"], r["high"], r["flagged"]) for r in case["runs"]] == [(0, 0.21, False), (2, 0.43, True)]
    journal.close()


def test_the_shadow_model_stays_out_and_old_estimates_have_no_calibration(tmp_path):
    day = date(2027, 1, 5)
    journal = JL.Journal(tmp_path)
    journal.record(at(day, 0), "m1", [JL.Logged(1, Estimate(day, 0.1))])
    journal.record(at(day, 0), "m2", [JL.Logged(1, Estimate(day, 0.9))], shadow=True)
    journal.update(lambda c: [(W.epoch_day(day), 3)], day, at(day, 1))
    journal.connection.execute("UPDATE main.estimate SET probabilities = NULL WHERE shadow = 0")
    (view,) = RV.build(journal, TODAY)["views"]
    assert view["total"]["missed"] == 1 and view["total"]["calibration"] is None
    assert view["calibration"] == [] and view["thresholds"] == []
    journal.close()


def test_the_review_goes_back_twelve_months(tmp_path):
    journal, _ = filled(tmp_path, [(1, date(2026, 1, 31), 0.1, 2), (1, date(2026, 2, 1), 0.1, 2)])
    review = RV.build(journal, TODAY)
    assert review["since"] == "2026-02-01"
    assert [m["month"] for m in review["views"][0]["months"]] == ["2026-02"]
    journal.close()


def test_intervals():
    assert RV.wilson(0, 0) is None
    low, high = RV.wilson(3, 10)
    assert 0.10 < low < 0.12 and 0.59 < high < 0.61
    assert RV.wilson(0, 5)[0] == 0.0 and RV.wilson(5, 5)[1] == 1.0
    announced = RV.expected_range(np.full(100, 0.2))
    assert announced["expected"] == 20.0 and announced["range"] == [12, 28]


def test_an_empty_journal_gives_an_empty_review(tmp_path):
    journal = JL.Journal(tmp_path)
    review = RV.build(journal, TODAY)
    assert review["views"] == [] and review["cases"] == {"missed": [], "falseAlerts": []}
    RV.write(tmp_path, review, "2027-01-10T00:20:00Z", "m1")
    assert RV.load(tmp_path)["model"] == "m1"
    assert RV.load(tmp_path / "nowhere") is None
    journal.close()


def test_a_message_posted_with_a_level_does_not_come_back_by_the_grid(tmp_path):
    store = RP.ReportStore(tmp_path)
    day = W.epoch_day(TODAY)
    store.save_grid([(1, day, 5), (1, day - 1, 3), (2, day, 5)], TODAY)
    # Read before the message days were kept: the page must be read again.
    path = store.debits_dir / "1.json"
    path.write_text(json.dumps({"readAt": "", "reports": [[day - 9, 2]]}))
    assert store.pages_to_check() == [1]
    assert (day, 5) in store.history(1, [])
    store.save_page(1, [(day - 9, 2)], "", [day])
    assert store.pages_to_check() == []
    assert store.history(1, []) == [(day - 9, 2), (day - 1, 3)]
    assert store.without_messages(store.latest_grid()) == [(1, day - 1, 3), (2, day, 5)]


def test_a_day_with_a_report_and_a_message_keeps_its_report():
    class Pipeline:
        @staticmethod
        def parse_canyon_debit_page(**_):
            return [
                {"date": "2027-01-05", "niveau": "CRUE", "isDescended": False, "comment": "message"},
                {"date": "2027-01-05", "niveau": "CORRECT", "isDescended": True, "comment": None},
                {"date": "2027-01-06", "niveau": "CRUE", "isDescended": False, "comment": "message"},
            ]

    class Quality:
        @staticmethod
        def is_message_only_high_report(rank, descended, comment):
            return comment == "message"

    class Features:
        RANK_BY_LEVEL = {"CORRECT": 2, "CRUE": 5}

    first = W.epoch_day(date(2027, 1, 5))
    assert RP.parse_debit_page(Pipeline, Quality, Features, 1, "") == ([(first, 2)], [first + 1])
    assert timedelta(days=first + 1) + date(1970, 1, 1) == date(2027, 1, 6)


def test_the_admin_serves_the_review_to_a_signed_in_operator(tunnel, admin_settings):  # noqa: F811
    assert tunnel.get("/admin/api/estimates", headers=PAGE).status_code == 401
    assert login(tunnel).status_code == 200
    assert tunnel.get("/admin/api/estimates", headers=PAGE).json() == {"computedAt": None}
    directory = admin_settings.data_dir / "predictions"
    journal, _ = filled(directory, [(1, date(2027, 1, 5), 0.1, 3)])
    RV.write(directory, RV.build(journal, TODAY), "2027-01-10T00:20:00Z", "m1")
    journal.close()
    served = tunnel.get("/admin/api/estimates", headers=PAGE).json()
    assert served["computedAt"] == "2027-01-10T00:20:00Z" and served["views"][0]["total"]["missed"] == 1
