from app.analytics import backtest


def test_model_beats_naive_for_new_listings_on_synthetic_data():
    r = backtest.run(n_listings=40, seed=3)
    assert r["model_new"] < r["naive_new"]
    assert r["model_established"] <= r["naive_established"] * 1.05   # at least not worse
