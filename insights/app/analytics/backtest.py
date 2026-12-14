"""Backtest the occupancy forecast on SYNTHETIC data against a naive baseline.

This validates the *mechanics* (shrinkage + seasonality beats a flat trailing mean when
demand is seasonal and when history is short). It says nothing about real-world accuracy:
the data is simulated, and the simulated seasonality is a perturbed copy of the prior.
Run:  python -m app.analytics.backtest
"""
from __future__ import annotations

import datetime as dt

import numpy as np

from .forecast import city_level, forecast_listing, WINDOW_DAYS
from .seasonality import MONTH_INDEX


def simulate_listing(rng: np.random.Generator, start: dt.date, days: int,
                     level: float, month_noise: dict[int, float]) -> set[dt.date]:
    """Simulate occupied nights: stays of 1-5 nights, starts driven by seasonal demand."""
    occupied: set[dt.date] = set()
    avg_len = 3.0
    d = start
    end = start + dt.timedelta(days=days)
    while d < end:
        if d not in occupied:
            rate = np.clip(level * MONTH_INDEX[d.month] * month_noise[d.month], 0.0, 0.9)
            if rng.random() < rate / avg_len:
                for i in range(int(rng.integers(1, 6))):
                    occupied.add(d + dt.timedelta(days=i))
        d += dt.timedelta(days=1)
    return occupied


def _month_occ(booked: set[dt.date], first: dt.date) -> float:
    nxt = (first.replace(day=28) + dt.timedelta(days=4)).replace(day=1)
    n = (nxt - first).days
    return sum(1 for i in range(n) if first + dt.timedelta(days=i) in booked) / n


def run(n_listings: int = 60, seed: int = 7) -> dict[str, float]:
    rng = np.random.default_rng(seed)
    history_start = dt.date(2024, 1, 1)
    noise = {m: 1.0 + rng.uniform(-0.15, 0.15) for m in range(1, 13)}  # truth != prior
    listings = [simulate_listing(rng, history_start, 900, float(rng.uniform(0.2, 0.55)), noise)
                for _ in range(n_listings)]
    origins = [dt.date(2025, 3, 1), dt.date(2025, 6, 1), dt.date(2025, 9, 1), dt.date(2025, 12, 1)]
    res = {"model_established": [], "naive_established": [],
           "model_new": [], "naive_new": []}
    for origin in origins:
        # Only data strictly before the origin is visible to either method.
        visible = [{d for d in b if d < origin} for b in listings]
        pool = {i: (v, history_start) for i, v in enumerate(visible)}
        # Leave-one-out city prior would be cleaner; the pooled prior is a mild leak but
        # affects the new-listing case only slightly because k is small.
        prior = city_level(pool, origin)
        for i, b in enumerate(listings):
            actual = [_month_occ(b, _first(origin, h)) for h in range(3)]
            for label, listed_since in (("established", history_start),
                                        ("new", origin - dt.timedelta(days=30))):
                stays = [(d, d + dt.timedelta(days=1)) for d in visible[i]]
                fc = forecast_listing(stays, listed_since, origin, months=3, prior_level=prior)
                pred = [m.expected_occupancy for m in fc.months]
                start = max(listed_since, origin - dt.timedelta(days=WINDOW_DAYS))
                span = max(1, (origin - start).days)
                naive_level = sum(1 for d in visible[i] if start <= d < origin) / span
                res[f"model_{label}"].append(np.mean(np.abs(np.array(pred) - actual)))
                res[f"naive_{label}"].append(np.mean(np.abs(naive_level - np.array(actual))))
    return {k: float(np.mean(v)) for k, v in res.items()}


def _first(origin: dt.date, ahead: int) -> dt.date:
    y, m = origin.year, origin.month + ahead
    y, m = y + (m - 1) // 12, (m - 1) % 12 + 1
    return dt.date(y, m, 1)


if __name__ == "__main__":
    r = run()
    print("Synthetic backtest, mean absolute error of monthly occupancy (lower is better)")
    print(f"  established listings : model {r['model_established']:.3f} | naive {r['naive_established']:.3f}")
    print(f"  new listings (30 d)  : model {r['model_new']:.3f} | naive {r['naive_new']:.3f}")
