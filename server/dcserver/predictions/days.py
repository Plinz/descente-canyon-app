"""Epoch days: the day number the model, the assets and the stores use (days since 1970-01-01)."""
from __future__ import annotations

from datetime import date, datetime, timedelta

EPOCH = date(1970, 1, 1)


def epoch_day(day: date) -> int:
    return (day - EPOCH).days


def day_of(day: int) -> date:
    """The calendar day of an epoch day."""
    return EPOCH + timedelta(days=day)


def midnight(day: int, zone=None) -> datetime:
    """00:00 of the epoch day [day], naive or in [zone]."""
    return datetime.combine(day_of(day), datetime.min.time(), zone)
