import datetime as dt

import pandas as pd
import pytest

from app.analytics.pricing import InsufficientData, suggest_price

D = dt.date


def comps(rows):
    return pd.DataFrame(rows, columns=["id", "city", "locality", "property_type", "nightly_rate"])


BASE = comps([
    (1, "Kochi", "Fort Kochi", "HOUSE", 3000.0),
    (2, "Kochi", "Fort Kochi", "HOUSE", 3400.0),
    (3, "Kochi", "Kakkanad", "HOUSE", 2400.0),
    (4, "Kochi", "Kakkanad", "APARTMENT", 2000.0),
    (5, "Munnar", None, "HOUSE", 9000.0),
])


def test_locality_match_dominates_and_other_cities_are_ignored():
    r = suggest_price(BASE, city="Kochi", locality="Fort Kochi", property_type="HOUSE",
                      check_in=D(2026, 3, 3), check_out=D(2026, 3, 5))
    assert r.comparable_count == 4          # Munnar excluded
    assert 2800 <= r.base_rate_from_comparables <= 3400


def test_december_suggests_more_than_july_for_same_listing():
    kw = dict(city="Kochi", locality="Fort Kochi", property_type="HOUSE")
    dec = suggest_price(BASE, check_in=D(2026, 12, 7), check_out=D(2026, 12, 10), **kw)
    jul = suggest_price(BASE, check_in=D(2026, 7, 6), check_out=D(2026, 7, 9), **kw)
    assert dec.suggested_nightly_rate > jul.suggested_nightly_rate
    assert dec.season_factor > 1.0 > jul.season_factor


def test_weekend_nights_cost_more_than_weekday_nights():
    kw = dict(city="Kochi", locality=None, property_type="HOUSE")
    wk = suggest_price(BASE, check_in=D(2026, 3, 2), check_out=D(2026, 3, 4), **kw)   # Mon-Tue
    we = suggest_price(BASE, check_in=D(2026, 3, 6), check_out=D(2026, 3, 8), **kw)   # Fri-Sat
    assert we.suggested_nightly_rate > wk.suggested_nightly_rate


def test_range_brackets_suggestion_and_total_matches_nights():
    r = suggest_price(BASE, city="Kochi", locality="Kakkanad", property_type="HOUSE",
                      check_in=D(2026, 3, 2), check_out=D(2026, 3, 5))
    assert r.low_nightly_rate <= r.suggested_nightly_rate <= r.high_nightly_rate
    assert r.nights == 3
    assert abs(r.stay_total - 3 * r.suggested_nightly_rate) <= 3 * r.suggested_nightly_rate * 0.1


def test_confidence_reflects_number_of_comparables():
    one = comps([(1, "Kochi", "X", "HOUSE", 3000.0)])
    r = suggest_price(one, city="Kochi", locality="X", property_type="HOUSE",
                      check_in=D(2026, 3, 2), check_out=D(2026, 3, 3))
    assert r.confidence == "low"
    many = comps([(i, "Kochi", "X", "HOUSE", 3000.0 + i) for i in range(10)])
    r = suggest_price(many, city="Kochi", locality="X", property_type="HOUSE",
                      check_in=D(2026, 3, 2), check_out=D(2026, 3, 3))
    assert r.confidence == "high"


def test_own_rate_position():
    kw = dict(city="Kochi", locality="Fort Kochi", property_type="HOUSE",
              check_in=D(2026, 3, 2), check_out=D(2026, 3, 4))
    assert suggest_price(BASE, own_rate=9999, **kw).own_rate_position == "above_range"
    assert suggest_price(BASE, own_rate=100, **kw).own_rate_position == "below_range"


def test_no_comparables_raises():
    with pytest.raises(InsufficientData):
        suggest_price(BASE, city="Varkala", locality=None, property_type="HOUSE",
                      check_in=D(2026, 3, 2), check_out=D(2026, 3, 3))
    with pytest.raises(InsufficientData):
        suggest_price(comps([]), city="Kochi", locality=None, property_type="HOUSE",
                      check_in=D(2026, 3, 2), check_out=D(2026, 3, 3))


@pytest.mark.parametrize("ci,co", [(D(2026, 3, 5), D(2026, 3, 5)), (D(2026, 3, 5), D(2026, 3, 1)),
                                   (D(2026, 3, 1), D(2026, 6, 1))])
def test_invalid_stay_lengths(ci, co):
    with pytest.raises(ValueError):
        suggest_price(BASE, city="Kochi", locality=None, property_type="HOUSE", check_in=ci, check_out=co)
