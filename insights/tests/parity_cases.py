"""Deterministic listing cases shared by the SQL-vs-Python quality-score parity checks."""
import datetime as dt
import random

PHOTOS = [0, 1, 2, 4, 5, 8]
DESC_LEN = [0, 79, 80, 199, 200, 399, 400, 600]
TITLE_LEN = [0, 14, 15, 80, 81]
PAD = ["", "  ", "\n\t "]


def cases(n: int = 400, seed: int = 11) -> list[dict]:
    rng = random.Random(seed)
    out = []
    for _ in range(n):
        desc = "d" * rng.choice(DESC_LEN)
        title = "t" * rng.choice(TITLE_LEN)
        stay = rng.choice(["UNSPECIFIED", "SHORT_TERM", "LONG_TERM", "BOTH"])
        out.append(dict(
            photo_count=rng.choice(PHOTOS),
            description=rng.choice(PAD) + desc + rng.choice(PAD),   # padding must not count
            title=rng.choice(PAD) + title + rng.choice(PAD),
            locality=rng.choice([None, "", "  ", "\n", "Kakkanad"]),
            area_sqft=rng.choice([None, 0.0, 500.0]),
            stay_type=stay,
            available_from=rng.choice([None, dt.date(2026, 1, 1)]),
            available_until=rng.choice([None, dt.date(2026, 12, 31)]),
            nightly_rate=rng.choice([None, 2500.0]),
        ))
    return out
