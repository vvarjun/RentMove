"""Listing-quality score (0-100) with ranked, actionable fixes.

A rules-based completeness score, not a learned model: it rewards the things that
make a listing easier to trust and book (photos, description, location detail,
availability, pricing). Weights are documented below so they can be debated.
"""
from __future__ import annotations

from dataclasses import dataclass, field

WEIGHTS = {"photos": 30, "description": 25, "title": 10, "locality": 10,
           "area": 5, "availability": 10, "stay_type": 5, "nightly_rate": 5}  # sums to 100


@dataclass
class QualityReport:
    score: int
    grade: str
    breakdown: dict[str, int]
    suggestions: list[str] = field(default_factory=list)


def _photos(n: int) -> tuple[int, str | None]:
    pts = 0 if n <= 0 else 10 if n == 1 else 20 if n < 5 else 30
    tip = None
    if n <= 0:
        tip = "Add photos: listings without any photo are rarely opened. Aim for 5 or more."
    elif n < 5:
        tip = f"Add more photos ({n} now); 5 or more shows the rooms, exterior and surroundings."
    return pts, tip


def _description(text: str) -> tuple[int, str | None]:
    n = len((text or "").strip())
    pts = 5 if n < 80 else 15 if n < 200 else 20 if n < 400 else 25
    tip = None
    if n < 200:
        tip = ("Write a fuller description (200+ characters): rooms, amenities, "
               "nearby landmarks, house rules.")
    elif n < 400:
        tip = "Extend the description past 400 characters with check-in details and nearby places."
    return pts, tip


def score_listing(*, title: str, description: str, photo_count: int, locality: str | None,
                  area_sqft: float | None, stay_type: str, available_from, available_until,
                  nightly_rate: float | None) -> QualityReport:
    got: dict[str, int] = {}
    tips: list[tuple[int, str]] = []

    def add(key: str, pts: int, tip: str | None) -> None:
        got[key] = pts
        if tip and pts < WEIGHTS[key]:
            tips.append((WEIGHTS[key] - pts, tip))

    p, t = _photos(photo_count)
    add("photos", p, t)
    p, t = _description(description)
    add("description", p, t)
    tl = len((title or "").strip())
    add("title", WEIGHTS["title"] if 15 <= tl <= 80 else 4,
        "Use a descriptive title of 15-80 characters (type, area, a standout feature).")
    add("locality", WEIGHTS["locality"] if (locality or "").strip() else 0,
        "Add the locality or neighbourhood so guests can find you by area.")
    add("area", WEIGHTS["area"] if area_sqft else 0, "Add the built-up area in square feet.")
    add("availability", WEIGHTS["availability"] if (available_from and available_until) else 0,
        "Set both availability dates; listings without them do not appear in date searches.")
    add("stay_type", WEIGHTS["stay_type"] if stay_type and stay_type != "UNSPECIFIED" else 0,
        "Choose a stay type (short term, long term or both).")
    needs_rate = stay_type in ("SHORT_TERM", "BOTH")
    add("nightly_rate", WEIGHTS["nightly_rate"] if (not needs_rate or nightly_rate) else 0,
        "Set a nightly rate; short stays cannot be booked without one.")

    score = sum(got.values())
    grade = "A" if score >= 85 else "B" if score >= 70 else "C" if score >= 50 else "D"
    tips.sort(key=lambda x: -x[0])
    return QualityReport(score=score, grade=grade, breakdown=got,
                         suggestions=[t for _, t in tips])
