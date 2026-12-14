"""Seasonality priors for Kerala short stays.

IMPORTANT: these numbers are *assumptions* (a hand-set prior reflecting the usual
Kerala tourism pattern: peak Dec-Jan, monsoon trough Jun-Aug, a smaller Onam bump in
Aug/Sep). They are NOT estimated from RentMove data, because the platform does not
yet have a year of real bookings. The API labels outputs that depend on them, and
the forecast shrinks toward observed data as real bookings accumulate.
"""
from __future__ import annotations

import datetime as dt

# Relative demand by calendar month (1 = January). Mean is normalised below.
_RAW_MONTH_INDEX = {
    1: 1.20, 2: 1.10, 3: 1.00, 4: 0.95, 5: 0.85, 6: 0.70,
    7: 0.65, 8: 0.78, 9: 0.88, 10: 1.00, 11: 1.10, 12: 1.30,
}
_MEAN = sum(_RAW_MONTH_INDEX.values()) / 12.0
MONTH_INDEX: dict[int, float] = {m: v / _MEAN for m, v in _RAW_MONTH_INDEX.items()}

# Friday and Saturday nights price/demand higher than the weekly average.
_WEEKEND_RAW = 1.10
_WEEKEND_DAYS = (4, 5)  # Mon=0 ... Fri=4, Sat=5
_WEEK_MEAN = (5 * 1.0 + 2 * _WEEKEND_RAW) / 7.0
WEEKEND_FACTOR = _WEEKEND_RAW / _WEEK_MEAN
WEEKDAY_FACTOR = 1.0 / _WEEK_MEAN


def month_index(d: dt.date) -> float:
    return MONTH_INDEX[d.month]


def night_factor(d: dt.date) -> float:
    """Seasonal x day-of-week multiplier for one night, averaging ~1.0 over a year."""
    dow = WEEKEND_FACTOR if d.weekday() in _WEEKEND_DAYS else WEEKDAY_FACTOR
    return month_index(d) * dow
