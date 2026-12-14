"""Monthly occupancy forecast for one short-stay listing.

Method (deliberately simple and explainable):
  * Estimate a de-seasonalised occupancy *level* L from the listing's own recent
    history: L = (booked_nights + k * prior) / (sum_of_seasonal_index_over_observed_days + k).
    The prior (city level, or a default) acts as k pseudo-days, so a brand-new listing
    leans on the city and an established one leans on itself (shrinkage).
  * For each future month: expected nights = already-confirmed nights
    + open nights * clip(L * month_index, 0, 0.95).
  * Interval: binomial spread inflated x2 because stays are consecutive nights.

Seasonality is a hand-set prior (see seasonality.py), not learned from RentMove data.
"""
from __future__ import annotations

import calendar
import datetime as dt
from dataclasses import dataclass
from typing import Iterable

import numpy as np

from .seasonality import month_index

WINDOW_DAYS = 180
SHRINKAGE_DAYS = 30
DEFAULT_PRIOR_LEVEL = 0.30  # assumption used when no city data exists
MAX_RATE = 0.95
Z80 = 1.28

Stay = tuple[dt.date, dt.date]  # (check_in, check_out); nights are check_in <= d < check_out


@dataclass
class MonthForecast:
    month: str
    days_counted: int
    already_booked_nights: int
    expected_nights: float
    expected_occupancy: float
    low_occupancy: float
    high_occupancy: float


@dataclass
class OccupancyForecast:
    level: float
    prior_level: float
    observed_days: int
    observed_booked_nights: int
    confidence: str
    months: list[MonthForecast]


def booked_days(stays: Iterable[Stay]) -> set[dt.date]:
    """Union of occupied nights (overlaps are not double counted)."""
    out: set[dt.date] = set()
    for ci, co in stays:
        d = ci
        while d < co:
            out.add(d)
            d += dt.timedelta(days=1)
    return out


def _days(start: dt.date, end: dt.date) -> list[dt.date]:
    return [start + dt.timedelta(days=i) for i in range((end - start).days)]


def observed_stats(booked: set[dt.date], start: dt.date, end: dt.date) -> tuple[int, int, float]:
    """(observed_days, booked_nights, sum_of_month_index) over [start, end)."""
    days = _days(start, end) if end > start else []
    return (len(days), sum(1 for d in days if d in booked),
            float(sum(month_index(d) for d in days)))


def estimate_level(booked_nights: float, sum_index: float, prior: float,
                   k: int = SHRINKAGE_DAYS) -> float:
    return (booked_nights + k * prior) / (sum_index + k)


def city_level(per_listing: dict[int, tuple[set[dt.date], dt.date]], today: dt.date) -> float | None:
    """Pooled de-seasonalised level across listings; None if fewer than 3 listings."""
    if len(per_listing) < 3:
        return None
    booked_total, idx_total = 0, 0.0
    for booked, listed_since in per_listing.values():
        start = max(listed_since, today - dt.timedelta(days=WINDOW_DAYS))
        _, b, s = observed_stats(booked, start, today)
        booked_total += b
        idx_total += s
    if idx_total <= 0:
        return None
    return min(MAX_RATE, booked_total / idx_total)


def _months_ahead(today: dt.date, n: int) -> list[tuple[dt.date, dt.date]]:
    out = []
    y, m = today.year, today.month
    for i in range(n):
        yy, mm = y + (m - 1 + i) // 12, (m - 1 + i) % 12 + 1
        first = dt.date(yy, mm, 1)
        last = dt.date(yy, mm, calendar.monthrange(yy, mm)[1])
        out.append((max(first, today), last + dt.timedelta(days=1)))  # [start, end)
    return out


def forecast_listing(stays: Iterable[Stay], listed_since: dt.date, today: dt.date,
                     months: int = 6, prior_level: float | None = None) -> OccupancyForecast:
    if not 1 <= months <= 12:
        raise ValueError("months must be between 1 and 12")
    prior = DEFAULT_PRIOR_LEVEL if prior_level is None else prior_level
    booked = booked_days(stays)
    obs_start = max(listed_since, today - dt.timedelta(days=WINDOW_DAYS))
    obs_days, obs_booked, sum_idx = observed_stats(booked, obs_start, today)
    level = estimate_level(obs_booked, sum_idx, prior)

    rows: list[MonthForecast] = []
    for start, end in _months_ahead(today, months):
        days = _days(start, end)
        n = len(days)
        already = sum(1 for d in days if d in booked)
        open_n = n - already
        rate = float(np.clip(level * month_index(start), 0.0, MAX_RATE))
        expected = already + open_n * rate
        sd = float(np.sqrt(2.0 * open_n * rate * (1.0 - rate)))
        lo = max(float(already), expected - Z80 * sd)
        hi = min(float(n), expected + Z80 * sd)
        rows.append(MonthForecast(
            month=start.strftime("%Y-%m"), days_counted=n, already_booked_nights=already,
            expected_nights=round(expected, 1), expected_occupancy=round(expected / n, 3),
            low_occupancy=round(lo / n, 3), high_occupancy=round(hi / n, 3)))

    confidence = "low" if obs_days < 30 else "medium" if obs_days < 90 else "high"
    return OccupancyForecast(level=round(level, 4), prior_level=round(prior, 4),
                             observed_days=obs_days, observed_booked_nights=obs_booked,
                             confidence=confidence, months=rows)
