"""RentMove Insights: analytics API that complements the Spring Boot marketplace API.

All routes live under /insights so a reverse proxy can send that prefix here and
everything else to the Spring API. Tokens are issued by the Spring API; this service
only verifies them.
"""
from __future__ import annotations

import datetime as dt
import logging
from contextlib import asynccontextmanager
from dataclasses import asdict
from typing import Literal

from fastapi import APIRouter, Depends, FastAPI, Header, HTTPException, Query, Request, Response
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from .agreement import AgreementData, AgreementError, build_agreement_pdf
from .analytics.forecast import city_level, forecast_listing
from .analytics.forecast import booked_days
from .analytics.pricing import InsufficientData, suggest_price
from .analytics.quality import score_listing
from .analytics.seasonality import MONTH_INDEX
from .auth import AuthError, Principal, decode_token
from .config import Settings
from .repository import PostgresRepository, Repository

log = logging.getLogger("insights")
router = APIRouter(prefix="/insights")

ASSUMPTION_NOTE = ("Seasonal and weekend factors are hand-set assumptions for Kerala, "
                   "not learned from RentMove data.")


# ---------- dependencies ----------
def _repo(request: Request) -> Repository:
    return request.app.state.repo


def _settings(request: Request) -> Settings:
    return request.app.state.settings


def optional_user(request: Request, authorization: str | None = Header(default=None)) -> Principal | None:
    if not authorization:
        return None
    scheme, _, token = authorization.partition(" ")
    if scheme.lower() != "bearer" or not token:
        raise HTTPException(401, "Malformed Authorization header")
    s = _settings(request)
    try:
        return decode_token(token, s.jwt_secret, s.jwt_issuer)
    except AuthError:
        raise HTTPException(401, "Invalid or expired token")


def current_user(user: Principal | None = Depends(optional_user)) -> Principal:
    if user is None:
        raise HTTPException(401, "Authentication required")
    return user


def owner_user(user: Principal = Depends(current_user)) -> Principal:
    if not user.is_owner:
        raise HTTPException(403, "Owner role required")
    return user


def _owned_property(repo: Repository, property_id: int, user: Principal) -> dict:
    info = repo.property_info(property_id)
    # 404 for both "missing" and "not yours" so ids of other owners' listings are not revealed.
    if info is None or (info["owner_email"].lower() != user.email.lower() and not user.is_admin):
        raise HTTPException(404, "Property not found")
    return info


# ---------- schemas ----------
class PriceRequest(BaseModel):
    city: str = Field(min_length=2, max_length=120)
    locality: str | None = Field(default=None, max_length=160)
    property_type: Literal["APARTMENT", "HOUSE", "ROOM"]
    check_in: dt.date
    check_out: dt.date
    property_id: int | None = Field(default=None, description="Optional: compare against your own listing's rate")


class EventIn(BaseModel):
    # Only browser-side facts are accepted here. Enquiries and bookings are counted from the database.
    event_type: Literal["SEARCH", "VIEW"]
    property_id: int | None = Field(default=None, ge=1)
    session_id: str | None = Field(default=None, max_length=64)


# ---------- routes ----------
@router.get("/health")
def health(request: Request):
    return {"status": "ok", "database": _repo(request).ping()}


@router.post("/pricing/suggest")
def pricing(body: PriceRequest, request: Request, user: Principal = Depends(owner_user)):
    repo = _repo(request)
    own_rate, exclude = None, None
    if body.property_id is not None:
        info = _owned_property(repo, body.property_id, user)
        own_rate, exclude = info.get("nightly_rate"), body.property_id
    try:
        result = suggest_price(repo.comparables(body.city, exclude), city=body.city,
                               locality=body.locality, property_type=body.property_type,
                               check_in=body.check_in, check_out=body.check_out, own_rate=own_rate)
    except InsufficientData as e:
        raise HTTPException(404, str(e))
    except ValueError as e:
        raise HTTPException(422, str(e))
    return {**asdict(result), "currency": "INR", "assumption_note": ASSUMPTION_NOTE}


@router.get("/properties/{property_id}/forecast")
def forecast(property_id: int, request: Request, months: int = Query(6, ge=1, le=12),
             user: Principal = Depends(owner_user)):
    repo = _repo(request)
    info = _owned_property(repo, property_id, user)
    if info["stay_type"] not in ("SHORT_TERM", "BOTH"):
        raise HTTPException(409, "Occupancy forecast applies to short-stay listings only")
    today = dt.date.today()
    stays = repo.confirmed_stays(property_id)
    since = min([info["listed_since"]] + [a for a, _ in stays]) if stays else info["listed_since"]
    pool = {pid: (booked_days(s), ls) for pid, (s, ls) in repo.city_history(info["city"], today).items()}
    prior = city_level(pool, today)
    fc = forecast_listing(stays, since, today, months=months, prior_level=prior)
    return {**asdict(fc), "prior_source": "city" if prior is not None else "default_assumption",
            "assumption_note": ASSUMPTION_NOTE, "month_index": {str(k): round(v, 3) for k, v in MONTH_INDEX.items()}}


@router.get("/properties/{property_id}/quality")
def quality(property_id: int, request: Request, user: Principal = Depends(owner_user)):
    info = _owned_property(_repo(request), property_id, user)
    report = score_listing(
        title=info["title"], description=info["description"], photo_count=int(info["photo_count"]),
        locality=info["locality"], area_sqft=info["area_sqft"], stay_type=info["stay_type"],
        available_from=info["available_from"], available_until=info["available_until"],
        nightly_rate=info["nightly_rate"])
    return asdict(report)


@router.get("/agreements/{agreement_id}/document.pdf")
def agreement_document(agreement_id: int, request: Request, user: Principal = Depends(current_user),
                       layout: str = "draft", paper: str = "A4", stamp_space_mm: float | None = None):
    """11-month rent agreement for the owner or tenant of this agreement (or an admin).

    layout=draft (default) is the A4 review copy. layout=stamp_paper is laid out to print on
    non-judicial stamp paper: paper=A4|LEGAL, and stamp_space_mm (60-200) is the blank space left at
    the top of page 1 for the printed stamp.
    """
    if not _settings(request).agreements_enabled:
        raise HTTPException(503, "Agreement generation is disabled in this environment")
    row = _repo(request).agreement_info(agreement_id)
    mine = row is not None and user.email.lower() in (row["owner_email"].lower(), row["tenant_email"].lower())
    if row is None or not (mine or user.is_admin):
        raise HTTPException(404, "Agreement not found")  # same answer for missing and not-yours
    if row["status"] == "CANCELLED":
        raise HTTPException(409, "This agreement was cancelled")
    try:
        pdf = build_agreement_pdf(AgreementData(
            agreement_id=row["id"], status=row["status"], term_type=row["term_type"],
            owner_name=row["owner_name"], tenant_name=row["tenant_name"], property_title=row["title"],
            property_type=row["property_type"], locality=row["locality"], city=row["city"], state=row["state"],
            area_sqft=row["area_sqft"], start_date=row["start_date"], end_date=row["end_date"],
            rent_amount=row["rent_amount"], deposit_amount=row["deposit_amount"], billing_day=row["billing_day"],
            owner_conditions=row["owner_conditions"], tenant_requests=row["tenant_requests"],
            late_fee_type=row["late_fee_type"], late_fee_value=row["late_fee_value"],
            late_fee_grace_days=row["late_fee_grace_days"], notice_days=row["notice_days"]),
            layout=layout, paper=paper, stamp_space_mm=stamp_space_mm)
    except AgreementError as e:
        raise HTTPException(422, str(e))
    return Response(pdf, media_type="application/pdf", headers={
        "Content-Disposition": f'attachment; filename="rent-agreement-{"stamp-paper" if layout == "stamp_paper" else "draft"}-{agreement_id}.pdf"',
        "Cache-Control": "private, no-store"})


@router.post("/events", status_code=202)
def record_event(body: EventIn, request: Request, user: Principal | None = Depends(optional_user)):
    if body.event_type == "VIEW" and body.property_id is None:
        raise HTTPException(422, "property_id is required for this event type")
    _repo(request).record_event(body.event_type, body.property_id, body.session_id,
                                user.email if user else None)
    return {"accepted": True}


@router.get("/funnel")
def funnel(request: Request, days: int = Query(30, ge=1, le=365), user: Principal = Depends(owner_user)):
    counts = _repo(request).funnel(days, None if user.is_admin else user.email)
    views = counts["VIEW"]
    pct = lambda n: round(100.0 * n / views, 2) if views else None  # noqa: E731
    return {"days": days, "counts": counts, "scope": "all" if user.is_admin else "your_listings",
            "view_to_enquiry_pct": pct(counts["ENQUIRY"]), "view_to_booking_pct": pct(counts["BOOKING"]),
            "note": "Enquiries and bookings are counted from the database. Views are reported by browsers and counted once per visitor session, listing and day, so they are an estimate."}


# ---------- app factory ----------
def create_app(settings: Settings | None = None, repo: Repository | None = None) -> FastAPI:
    settings = settings or Settings.from_env()
    repo = repo or PostgresRepository(settings.database_url)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        try:
            repo.ensure_schema()
        except Exception:  # DB may still be starting; endpoints fail clearly until it is up
            log.exception("could not ensure insights schema at startup")
        yield

    app = FastAPI(title="RentMove Insights", version="0.1.0", lifespan=lifespan,
                  docs_url="/insights/docs", openapi_url="/insights/openapi.json")
    app.state.settings, app.state.repo = settings, repo
    if settings.cors_origins:
        app.add_middleware(CORSMiddleware, allow_origins=list(settings.cors_origins),
                           allow_methods=["GET", "POST"], allow_headers=["Authorization", "Content-Type"])
    app.include_router(router)
    return app


def app_factory() -> FastAPI:  # for: uvicorn app.main:app_factory --factory
    return create_app()
