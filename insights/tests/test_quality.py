from app.analytics.quality import WEIGHTS, score_listing
import datetime as dt

FULL = dict(title="Sea-facing homestay near Fort Kochi beach", description="x" * 450, photo_count=6,
            locality="Fort Kochi", area_sqft=900.0, stay_type="SHORT_TERM",
            available_from=dt.date(2026, 1, 1), available_until=dt.date(2026, 12, 31), nightly_rate=3200.0)


def test_weights_sum_to_100():
    assert sum(WEIGHTS.values()) == 100


def test_complete_listing_scores_100_with_no_suggestions():
    r = score_listing(**FULL)
    assert r.score == 100 and r.grade == "A" and r.suggestions == []


def test_empty_listing_scores_low_and_photos_come_first():
    r = score_listing(title="x", description="", photo_count=0, locality=None, area_sqft=None,
                      stay_type="UNSPECIFIED", available_from=None, available_until=None, nightly_rate=None)
    assert r.score < 30 and r.grade == "D"
    assert "photo" in r.suggestions[0].lower()          # biggest points lost first


def test_short_stay_without_rate_is_penalised_but_long_term_is_not():
    short = score_listing(**{**FULL, "nightly_rate": None})
    long_ = score_listing(**{**FULL, "stay_type": "LONG_TERM", "nightly_rate": None})
    assert short.score == 95 and long_.score == 100
