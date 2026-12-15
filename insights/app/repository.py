"""Read-only access to the RentMove schema plus the service-owned `insights.events` table.

psycopg 3 is imported lazily so the analytics modules and their tests run without a driver.
The service reads application tables but never writes to them; it only writes to its own
`insights` schema.
"""
from __future__ import annotations

import datetime as dt
from typing import Any, Protocol

import pandas as pd

EVENT_TYPES = ("SEARCH", "VIEW", "ENQUIRY", "BOOKING")


class Repository(Protocol):
    def ensure_schema(self) -> None: ...
    def ping(self) -> bool: ...
    def comparables(self, city: str, exclude_property_id: int | None) -> pd.DataFrame: ...
    def property_info(self, property_id: int) -> dict[str, Any] | None: ...
    def confirmed_stays(self, property_id: int) -> list[tuple[dt.date, dt.date]]: ...
    def city_history(self, city: str, today: dt.date) -> dict[int, tuple[list[tuple[dt.date, dt.date]], dt.date]]: ...
    def agreement_info(self, agreement_id: int) -> dict[str, Any] | None: ...
    def record_event(self, event_type: str, property_id: int | None, session_id: str | None,
                     user_email: str | None) -> None: ...
    def funnel(self, days: int, owner_email: str | None) -> dict[str, int]: ...


class PostgresRepository:
    def __init__(self, url: str):
        self._url = url

    def _conn(self):
        import psycopg
        from psycopg.rows import dict_row
        return psycopg.connect(self._url, row_factory=dict_row, connect_timeout=5)

    def ensure_schema(self) -> None:
        with self._conn() as c:
            c.execute("CREATE SCHEMA IF NOT EXISTS insights")
            c.execute("""CREATE TABLE IF NOT EXISTS insights.events (
                id BIGSERIAL PRIMARY KEY,
                event_type TEXT NOT NULL CHECK (event_type IN ('SEARCH','VIEW','ENQUIRY','BOOKING')),
                property_id BIGINT,
                session_id TEXT,
                user_email TEXT,
                created_at TIMESTAMPTZ NOT NULL DEFAULT now())""")
            c.execute("CREATE INDEX IF NOT EXISTS idx_insights_events_prop ON insights.events(property_id, created_at)")

    def ping(self) -> bool:
        try:
            with self._conn() as c:
                c.execute("SELECT 1")
            return True
        except Exception:
            return False

    def comparables(self, city: str, exclude_property_id: int | None) -> pd.DataFrame:
        with self._conn() as c:
            rows = c.execute(
                """SELECT id, city, locality, property_type, nightly_rate::float AS nightly_rate
                   FROM properties
                   WHERE status = 'ACTIVE' AND category = 'RENT' AND nightly_rate IS NOT NULL
                     AND lower(city) = lower(%s) AND (%s::bigint IS NULL OR id <> %s)""",
                (city, exclude_property_id, exclude_property_id)).fetchall()
        return pd.DataFrame(rows, columns=["id", "city", "locality", "property_type", "nightly_rate"])

    def property_info(self, property_id: int) -> dict[str, Any] | None:
        with self._conn() as c:
            return c.execute(
                """SELECT p.id, p.title, p.description, p.city, p.locality, p.property_type, p.stay_type,
                          p.area_sqft::float AS area_sqft, p.nightly_rate::float AS nightly_rate,
                          p.available_from, p.available_until, p.created_at::date AS listed_since,
                          u.email AS owner_email,
                          (SELECT count(*) FROM property_images i WHERE i.property_id = p.id) AS photo_count
                   FROM properties p JOIN app_users u ON u.id = p.owner_id WHERE p.id = %s""",
                (property_id,)).fetchone()

    def confirmed_stays(self, property_id: int) -> list[tuple[dt.date, dt.date]]:
        with self._conn() as c:
            rows = c.execute(
                "SELECT check_in, check_out FROM short_stay_bookings "
                "WHERE property_id = %s AND status = 'CONFIRMED'", (property_id,)).fetchall()
        return [(r["check_in"], r["check_out"]) for r in rows]

    def city_history(self, city: str, today: dt.date):
        """{property_id: (confirmed stays, listed_since)} for short-stay listings in the city."""
        with self._conn() as c:
            props = c.execute(
                """SELECT id, created_at::date AS listed_since FROM properties
                   WHERE status = 'ACTIVE' AND category = 'RENT' AND lower(city) = lower(%s)
                     AND stay_type IN ('SHORT_TERM','BOTH')""", (city,)).fetchall()
            ids = [p["id"] for p in props]
            stays: dict[int, list] = {i: [] for i in ids}
            if ids:
                for r in c.execute(
                        "SELECT property_id, check_in, check_out FROM short_stay_bookings "
                        "WHERE status = 'CONFIRMED' AND property_id = ANY(%s)", (ids,)).fetchall():
                    stays[r["property_id"]].append((r["check_in"], r["check_out"]))
        out = {}
        for p in props:
            s = stays[p["id"]]
            since = min([p["listed_since"]] + [a for a, _ in s]) if s else p["listed_since"]
            out[p["id"]] = (s, since)
        return out

    def agreement_info(self, agreement_id: int) -> dict[str, Any] | None:
        with self._conn() as c:
            return c.execute(
                """SELECT a.id, a.status, a.term_type, a.rent_amount, a.deposit_amount, a.billing_day,
                          a.start_date, COALESCE(a.original_end_date, a.end_date) AS end_date, a.tenant_requests,
                          a.late_fee_type, a.late_fee_value, a.late_fee_grace_days, a.notice_days,
                          COALESCE(NULLIF(a.owner_terms_snapshot, ''), p.rental_conditions) AS owner_conditions,
                          p.title, p.property_type, p.locality, p.city, p.state, p.area_sqft,
                          uo.name AS owner_name, uo.email AS owner_email,
                          ut.name AS tenant_name, ut.email AS tenant_email
                   FROM agreements a
                   JOIN properties p ON p.id = a.property_id
                   JOIN app_users uo ON uo.id = a.owner_id
                   JOIN app_users ut ON ut.id = a.tenant_id
                   WHERE a.id = %s""", (agreement_id,)).fetchone()

    def record_event(self, event_type, property_id, session_id, user_email) -> None:
        with self._conn() as c:
            c.execute("INSERT INTO insights.events(event_type, property_id, session_id, user_email) "
                      "VALUES (%s,%s,%s,%s)", (event_type, property_id, session_id, user_email))

    def funnel(self, days: int, owner_email: str | None) -> dict[str, int]:
        """Views come from browser events (de-duplicated per visitor, listing and day); enquiries and
        bookings come straight from the application tables, so they cannot be inflated by the browser."""
        owned = "JOIN properties p ON p.id = {t}.property_id JOIN app_users u ON u.id = p.owner_id"
        scope = "" if owner_email is None else " AND u.email = %s"
        args = (days,) if owner_email is None else (days, owner_email)
        views_sql = (
            "SELECT count(*) AS n FROM (SELECT DISTINCT e.property_id, COALESCE(e.session_id, 'row-' || e.id::text) AS visitor, "
            "date_trunc('day', e.created_at) AS day FROM insights.events e "
            + (owned.format(t="e") if owner_email else "")
            + " WHERE e.event_type = 'VIEW' AND e.created_at >= now() - make_interval(days => %s)" + scope + ") v")
        enquiries_sql = (
            "SELECT count(*) AS n FROM enquiries q " + (owned.format(t="q") if owner_email else "")
            + " WHERE q.created_at >= now() - make_interval(days => %s)" + scope)
        bookings_sql = (
            "SELECT count(*) AS n FROM short_stay_bookings b " + (owned.format(t="b") if owner_email else "")
            + " WHERE b.status = 'CONFIRMED' AND COALESCE(b.confirmed_at, b.created_at) >= now() - make_interval(days => %s)" + scope)
        with self._conn() as c:
            counts = {"SEARCH": 0,
                      "VIEW": int(c.execute(views_sql, args).fetchone()["n"]),
                      "ENQUIRY": int(c.execute(enquiries_sql, args).fetchone()["n"]),
                      "BOOKING": int(c.execute(bookings_sql, args).fetchone()["n"])}
            if owner_email is None:  # searches are not tied to a listing, so only admins see them
                counts["SEARCH"] = int(c.execute(
                    "SELECT count(*) AS n FROM insights.events WHERE event_type = 'SEARCH' "
                    "AND created_at >= now() - make_interval(days => %s)", (days,)).fetchone()["n"])
        return counts
