import datetime as dt

import pytest

from app.analytics.forecast import (booked_days, city_level, estimate_level, forecast_listing)

D = dt.date
TODAY = D(2026, 6, 1)


def test_overlapping_stays_are_not_double_counted():
    assert len(booked_days([(D(2026, 1, 1), D(2026, 1, 5)), (D(2026, 1, 3), D(2026, 1, 7))])) == 6


def test_no_history_falls_back_to_the_prior():
    fc = forecast_listing([], TODAY, TODAY, months=3, prior_level=0.4)
    assert fc.observed_days == 0 and fc.confidence == "low"
    assert fc.level == pytest.approx(0.4)


def _full(days):
    return [(TODAY - dt.timedelta(days=i), TODAY - dt.timedelta(days=i - 1)) for i in range(1, days + 1)]


def test_more_observed_history_moves_level_further_from_the_prior():
    prior = 0.2
    few = forecast_listing(_full(30), TODAY - dt.timedelta(days=30), TODAY, prior_level=prior)
    many = forecast_listing(_full(150), TODAY - dt.timedelta(days=150), TODAY, prior_level=prior)
    assert prior < few.level < many.level          # fully booked listing: more data -> trust it more


def test_long_empty_history_drags_level_below_the_prior():
    short = forecast_listing([], TODAY - dt.timedelta(days=5), TODAY, prior_level=0.5)
    long_ = forecast_listing([], TODAY - dt.timedelta(days=170), TODAY, prior_level=0.5)
    assert long_.level < short.level < 0.5


def test_confirmed_future_nights_are_counted_and_bound_the_interval():
    future = [(D(2026, 7, 10), D(2026, 7, 20))]
    fc = forecast_listing(future, TODAY - dt.timedelta(days=100), TODAY, months=3, prior_level=0.3)
    jul = next(m for m in fc.months if m.month == "2026-07")
    assert jul.already_booked_nights == 10
    assert jul.expected_nights >= 10
    assert jul.low_occupancy >= round(10 / 31, 3) - 1e-9
    assert jul.low_occupancy <= jul.expected_occupancy <= jul.high_occupancy <= 1.0


def test_month_count_and_current_month_uses_remaining_days_only():
    fc = forecast_listing([], TODAY, D(2026, 6, 16), months=4, prior_level=0.3)
    assert [m.month for m in fc.months] == ["2026-06", "2026-07", "2026-08", "2026-09"]
    assert fc.months[0].days_counted == 15       # 16..30 June


def test_december_expected_above_july():
    fc = forecast_listing([], TODAY, D(2026, 5, 1), months=9, prior_level=0.3)
    by = {m.month: m.expected_occupancy for m in fc.months}
    assert by["2026-12"] > by["2026-07"]


@pytest.mark.parametrize("months", [0, 13])
def test_months_validation(months):
    with pytest.raises(ValueError):
        forecast_listing([], TODAY, TODAY, months=months)


def test_city_level_needs_three_listings():
    one = {1: (set(), D(2026, 1, 1))}
    assert city_level(one, TODAY) is None
    three = {i: (booked_days([(D(2026, 5, 1), D(2026, 5, 11))]), D(2026, 1, 1)) for i in range(3)}
    lvl = city_level(three, TODAY)
    assert lvl is not None and 0 < lvl < 0.2


def test_estimate_level_is_between_prior_and_observed():
    lvl = estimate_level(booked_nights=90, sum_index=100, prior=0.1)
    assert 0.1 < lvl < 0.9
