"""API tests with an in-memory repository. Skipped automatically if fastapi/httpx are missing."""
import datetime as dt
import time

import jwt
import pandas as pd
import pytest

pytest.importorskip("fastapi")
pytest.importorskip("httpx")
from fastapi.testclient import TestClient  # noqa: E402

from app.config import Settings  # noqa: E402
from app.main import create_app  # noqa: E402

SECRET = "s" * 40


class FakeRepo:
    def __init__(self):
        self.events = []
        self.props = {
            1: dict(id=1, title="Sea-facing homestay near Fort Kochi", description="d" * 300, city="Kochi",
                    locality="Fort Kochi", property_type="HOUSE", stay_type="SHORT_TERM", area_sqft=800.0,
                    nightly_rate=3000.0, available_from=dt.date(2026, 1, 1), available_until=dt.date(2026, 12, 31),
                    listed_since=dt.date(2026, 1, 1), owner_email="owner@example.com", photo_count=4),
            2: dict(id=2, title="Long term flat", description="d", city="Kochi", locality=None,
                    property_type="APARTMENT", stay_type="LONG_TERM", area_sqft=None, nightly_rate=None,
                    available_from=None, available_until=None, listed_since=dt.date(2026, 1, 1),
                    owner_email="owner@example.com", photo_count=0),
        }

    def ensure_schema(self): pass
    def ping(self): return True

    def comparables(self, city, exclude_property_id):
        rows = [(10, "Kochi", "Fort Kochi", "HOUSE", 3200.0), (11, "Kochi", "Kakkanad", "HOUSE", 2600.0),
                (12, "Kochi", "Fort Kochi", "HOUSE", 3600.0)]
        return pd.DataFrame(rows, columns=["id", "city", "locality", "property_type", "nightly_rate"])

    def property_info(self, pid): return self.props.get(pid)
    def confirmed_stays(self, pid): return [(dt.date.today() + dt.timedelta(days=10), dt.date.today() + dt.timedelta(days=14))]
    def city_history(self, city, today): return {}
    def agreement_info(self, aid):
        from decimal import Decimal
        base = dict(id=aid, status="PENDING_TENANT", term_type="LONG_TERM", rent_amount=Decimal("25000"),
                    deposit_amount=Decimal("100000"), billing_day=5, start_date=dt.date(2026, 1, 15),
                    end_date=dt.date(2026, 11, 14), tenant_requests=None, owner_conditions="No pets.",
                    title="2BHK", property_type="APARTMENT", locality="Kakkanad", city="Kochi", state="Kerala",
                    area_sqft=Decimal("900"), owner_name="Asha Menon", owner_email="owner@example.com",
                    tenant_name="Rahul Nair", tenant_email="tenant@example.com",
                    late_fee_type="FLAT", late_fee_value=Decimal("500"), late_fee_grace_days=5, notice_days=30)
        if aid == 2: base["term_type"] = "SHORT_TERM"
        if aid == 3: base["status"] = "CANCELLED"
        return None if aid == 404 else base
    def record_event(self, t, pid, sid, email): self.events.append((t, pid, sid, email))

    def funnel(self, days, owner_email):
        return {"SEARCH": 5, "VIEW": 40, "ENQUIRY": 4, "BOOKING": 1}


def token(email="owner@example.com", roles=("OWNER",), **kw):
    claims = {"iss": "rentmove", "sub": email, "roles": list(roles), "exp": int(time.time()) + 600, **kw}
    return {"Authorization": "Bearer " + jwt.encode(claims, SECRET, algorithm="HS256")}


@pytest.fixture
def client():
    repo = FakeRepo()
    c = TestClient(create_app(Settings(database_url="unused", jwt_secret=SECRET), repo))
    c.repo = repo
    return c


PRICE = dict(city="Kochi", locality="Fort Kochi", property_type="HOUSE",
             check_in="2026-12-07", check_out="2026-12-10")


def test_health_is_public(client):
    assert client.get("/insights/health").json() == {"status": "ok", "database": True}


def test_protected_routes_require_a_valid_owner_token(client):
    assert client.post("/insights/pricing/suggest", json=PRICE).status_code == 401
    assert client.post("/insights/pricing/suggest", json=PRICE, headers={"Authorization": "Bearer junk"}).status_code == 401
    assert client.post("/insights/pricing/suggest", json=PRICE, headers=token(roles=("USER",))).status_code == 403


def test_pricing_returns_a_suggestion(client):
    r = client.post("/insights/pricing/suggest", json={**PRICE, "property_id": 1}, headers=token())
    assert r.status_code == 200
    body = r.json()
    assert body["suggested_nightly_rate"] > 0 and body["currency"] == "INR" and body["own_rate_position"]


def test_pricing_validation_errors(client):
    bad = {**PRICE, "check_out": "2026-12-07"}
    assert client.post("/insights/pricing/suggest", json=bad, headers=token()).status_code == 422
    assert client.post("/insights/pricing/suggest", json={**PRICE, "property_type": "PLOT"}, headers=token()).status_code == 422


def test_forecast_and_quality_for_own_listing(client):
    f = client.get("/insights/properties/1/forecast?months=3", headers=token())
    assert f.status_code == 200 and len(f.json()["months"]) == 3 and f.json()["prior_source"] == "default_assumption"
    q = client.get("/insights/properties/1/quality", headers=token())
    assert q.status_code == 200 and 0 <= q.json()["score"] <= 100


def test_other_owners_listing_looks_missing(client):
    h = token(email="someone-else@example.com")
    assert client.get("/insights/properties/1/quality", headers=h).status_code == 404
    assert client.get("/insights/properties/1/quality", headers=token(email="a@b.c", roles=("ADMIN",))).status_code == 200


def test_forecast_rejects_long_term_listing(client):
    assert client.get("/insights/properties/2/forecast", headers=token()).status_code == 409


def test_events_rules(client):
    ok = client.post("/insights/events", json={"event_type": "VIEW", "property_id": 1, "session_id": "abc"})
    assert ok.status_code == 202 and client.repo.events[-1][0] == "VIEW"
    # enquiries and bookings come from the database, so browsers cannot report them
    for forged in ("BOOKING", "ENQUIRY"):
        assert client.post("/insights/events", json={"event_type": forged, "property_id": 1}, headers=token()).status_code == 422
    assert client.post("/insights/events", json={"event_type": "VIEW"}).status_code == 422
    assert client.post("/insights/events", json={"event_type": "NOPE", "property_id": 1}).status_code == 422
    assert client.post("/insights/events", json={"event_type": "SEARCH"}).status_code == 202


def test_funnel_conversion(client):
    r = client.get("/insights/funnel?days=30", headers=token()).json()
    assert r["view_to_enquiry_pct"] == 10.0 and r["view_to_booking_pct"] == 2.5 and r["scope"] == "your_listings"


def test_agreement_pdf_for_participants_only(client):
    for who in (token(), token(email="tenant@example.com", roles=("USER",)), token(email="a@b.c", roles=("ADMIN",))):
        r = client.get("/insights/agreements/1/document.pdf", headers=who)
        assert r.status_code == 200 and r.headers["content-type"] == "application/pdf"
        assert r.content.startswith(b"%PDF") and "no-store" in r.headers["cache-control"]
    stranger = token(email="stranger@example.com", roles=("OWNER",))
    r = client.get("/insights/agreements/1/document.pdf?layout=stamp_paper&paper=LEGAL", headers=token())
    assert r.status_code == 200 and "rent-agreement-stamp-paper-1.pdf" in r.headers["content-disposition"]
    assert client.get("/insights/agreements/1/document.pdf?layout=stamp_paper&stamp_space_mm=5",
                      headers=token()).status_code == 422
    assert client.get("/insights/agreements/1/document.pdf", headers=stranger).status_code == 404
    assert client.get("/insights/agreements/404/document.pdf", headers=token()).status_code == 404
    assert client.get("/insights/agreements/1/document.pdf").status_code == 401


def test_agreement_pdf_rejects_short_term_and_cancelled(client):
    assert client.get("/insights/agreements/2/document.pdf", headers=token()).status_code == 422
    assert client.get("/insights/agreements/3/document.pdf", headers=token()).status_code == 409


def test_agreement_pdf_can_be_disabled():
    c = TestClient(create_app(Settings(database_url="unused", jwt_secret=SECRET, agreements_enabled=False), FakeRepo()))
    assert c.get("/insights/agreements/1/document.pdf", headers=token()).status_code == 503
