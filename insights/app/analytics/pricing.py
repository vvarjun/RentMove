"""Nightly-rate suggestion from comparable active short-stay listings."""
from __future__ import annotations

import datetime as dt
from dataclasses import dataclass, field

import numpy as np
import pandas as pd

from .seasonality import night_factor

MAX_STAY_NIGHTS = 60


class InsufficientData(Exception):
    """No comparable listings to base a suggestion on."""


@dataclass
class PriceSuggestion:
    suggested_nightly_rate: int
    low_nightly_rate: int
    high_nightly_rate: int
    stay_total: int
    nights: int
    comparable_count: int
    effective_comparables: float
    confidence: str
    base_rate_from_comparables: int
    season_factor: float
    notes: list[str] = field(default_factory=list)
    own_rate_position: str | None = None
    own_rate_vs_suggestion_pct: float | None = None


def _weighted_quantile(values: np.ndarray, weights: np.ndarray, q: float) -> float:
    order = np.argsort(values)
    v = values[order]
    w = weights[order]
    cum = (np.cumsum(w) - 0.5 * w) / w.sum()
    return float(np.interp(q, cum, v))


def _round10(x: float) -> int:
    return int(round(x / 10.0) * 10)


def comparable_weights(comps: pd.DataFrame, *, city: str, locality: str | None,
                       property_type: str) -> pd.Series:
    """Same locality+type = 1.0, same city+type = 0.6, same city other type = 0.25."""
    same_city = comps["city"].str.casefold() == city.casefold()
    same_type = comps["property_type"] == property_type
    if locality:
        same_loc = comps["locality"].fillna("").str.casefold() == locality.casefold()
    else:
        same_loc = pd.Series(False, index=comps.index)
    w = pd.Series(0.0, index=comps.index)
    w[same_city & same_type] = 0.6
    w[same_city & ~same_type] = 0.25
    w[same_city & same_type & same_loc] = 1.0
    return w


def suggest_price(comps: pd.DataFrame, *, city: str, locality: str | None,
                  property_type: str, check_in: dt.date, check_out: dt.date,
                  own_rate: float | None = None) -> PriceSuggestion:
    nights = (check_out - check_in).days
    if nights < 1:
        raise ValueError("check_out must be after check_in")
    if nights > MAX_STAY_NIGHTS:
        raise ValueError(f"stay longer than {MAX_STAY_NIGHTS} nights is not supported")

    df = comps.dropna(subset=["nightly_rate"]).copy()
    df = df[df["nightly_rate"] > 0]
    if df.empty:
        raise InsufficientData("no comparable short-stay listings with a nightly rate")
    w = comparable_weights(df, city=city, locality=locality, property_type=property_type)
    mask = w > 0
    df, w = df[mask], w[mask]
    if df.empty:
        raise InsufficientData(f"no comparable listings in {city}")

    vals = df["nightly_rate"].astype(float).to_numpy()
    wts = w.to_numpy()
    base = _weighted_quantile(vals, wts, 0.5)
    p25 = _weighted_quantile(vals, wts, 0.25)
    p75 = _weighted_quantile(vals, wts, 0.75)

    n_eff = float(wts.sum())
    n = int(len(df))
    if n_eff < 3:
        confidence = "low"
    elif n_eff < 8:
        confidence = "medium"
    else:
        confidence = "high"

    factors = [night_factor(check_in + dt.timedelta(days=i)) for i in range(nights)]
    season = float(np.mean(factors))
    suggested = _round10(base * season)
    low = _round10(p25 * season)
    high = _round10(p75 * season)

    notes = [
        f"Base rate is the weighted median of {n} comparable listing(s) in {city}.",
        "Seasonal and weekend factors are assumptions (Kerala tourism pattern), "
        "not learned from RentMove bookings.",
    ]
    if confidence == "low":
        notes.append("Few comparables: treat this as a rough starting point.")

    out = PriceSuggestion(
        suggested_nightly_rate=suggested, low_nightly_rate=low, high_nightly_rate=high,
        stay_total=int(round(np.sum([base * f for f in factors]) / 10.0) * 10), nights=nights,
        comparable_count=n, effective_comparables=round(n_eff, 2), confidence=confidence,
        base_rate_from_comparables=_round10(base), season_factor=round(season, 3), notes=notes,
    )
    if own_rate:
        out.own_rate_vs_suggestion_pct = round((own_rate - suggested) / suggested * 100.0, 1)
        out.own_rate_position = ("below_range" if own_rate < low
                                 else "above_range" if own_rate > high else "within_range")
    return out
