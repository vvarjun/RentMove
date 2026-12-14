"""Runs the real SQL against a real PostgreSQL schema built from the Flyway migrations.

Skipped unless TEST_DATABASE_URL is set. SAFETY: this test DROPS the public schema, so it
refuses to run unless the database name contains "test".
"""
import datetime as dt
import os
import pathlib

import pytest

psycopg = pytest.importorskip("psycopg")
URL = os.environ.get("TEST_DATABASE_URL")
pytestmark = pytest.mark.skipif(not URL, reason="TEST_DATABASE_URL not set")

MIGRATIONS = pathlib.Path(__file__).resolve().parents[2] / "backend/src/main/resources/db/migration"


@pytest.fixture(scope="module")
def repo():
    from psycopg.conninfo import conninfo_to_dict
    from app.repository import PostgresRepository
    assert "test" in (conninfo_to_dict(URL).get("dbname") or ""), "refusing to wipe a non-test database"
    files = sorted(MIGRATIONS.glob("V*__*.sql"), key=lambda p: int(p.name.split("__")[0][1:]))
    with psycopg.connect(URL, autocommit=True) as c:
        c.execute("DROP SCHEMA IF EXISTS insights CASCADE")
        c.execute("DROP SCHEMA IF EXISTS public CASCADE")
        c.execute("CREATE SCHEMA public")
        for f in files:
            c.execute(f.read_text())
        c.execute("INSERT INTO app_users(name,email,password_hash,role) VALUES "
                  "('Owner','owner@example.com','x','OWNER'),('Guest','guest@example.com','x','USER'),"
                  "('Other','other@example.com','x','OWNER')")
        c.execute("""INSERT INTO properties(owner_id,title,description,city,locality,category,property_type,price,
                       area_sqft,status,stay_type,available_from,available_until,nightly_rate) VALUES
            (1,'Sea-facing homestay','desc','Kochi','Fort Kochi','RENT','HOUSE',50000,900,'ACTIVE','SHORT_TERM','2026-01-01','2026-12-31',3000),
            (1,'Kakkanad flat','desc','Kochi','Kakkanad','RENT','APARTMENT',30000,700,'ACTIVE','BOTH','2026-01-01','2026-12-31',2200),
            (1,'Closed one','desc','Kochi','Fort Kochi','RENT','HOUSE',1000,100,'CLOSED','SHORT_TERM',NULL,NULL,9999),
            (1,'Long term only','desc','Kochi',NULL,'RENT','APARTMENT',20000,NULL,'ACTIVE','LONG_TERM',NULL,NULL,NULL),
            (3,'Other owner prop','d','Kochi','Fort Kochi','RENT','HOUSE',100,NULL,'ACTIVE','SHORT_TERM',NULL,NULL,2500)""")
        c.execute("INSERT INTO property_images(property_id,url,sort_order) VALUES (1,'a',0),(1,'b',1)")
        c.execute("UPDATE properties SET rental_conditions = 'No pets.' WHERE id = 2")
        c.execute("""INSERT INTO agreements(property_id,owner_id,tenant_id,status,term_type,rent_amount,deposit_amount,
                       billing_day,start_date,end_date,tenant_requests) VALUES
            (2,1,2,'PENDING_TENANT','LONG_TERM',25000,100000,5,'2026-01-15','2026-11-14','Add a fan')""")
        c.execute("""INSERT INTO short_stay_bookings(property_id,owner_id,guest_id,request_key,check_in,check_out,
                       nightly_rate,total,status,hold_expires_at) VALUES
            (1,1,2,gen_random_uuid(),'2026-12-10','2026-12-14',3000,12000,'CONFIRMED',now()),
            (1,1,2,gen_random_uuid(),'2026-12-20','2026-12-22',3000,6000,'CANCELLED',now())""")
    r = PostgresRepository(URL)
    r.ensure_schema()
    r.ensure_schema()  # idempotent
    return r


def test_ping(repo):
    assert repo.ping() is True


def test_comparables_exclude_closed_null_rate_and_excluded_id(repo):
    ids = set(repo.comparables("kochi", None)["id"])
    assert ids == {1, 2, 5}                      # closed (3) and no-rate (4) excluded; case-insensitive city
    assert 1 not in set(repo.comparables("Kochi", 1)["id"])


def test_property_info_and_photo_count(repo):
    info = repo.property_info(1)
    assert info["owner_email"] == "owner@example.com" and info["photo_count"] == 2
    assert info["nightly_rate"] == 3000.0 and repo.property_info(9999) is None


def test_confirmed_stays_ignore_cancelled(repo):
    assert repo.confirmed_stays(1) == [(dt.date(2026, 12, 10), dt.date(2026, 12, 14))]


def test_city_history_only_short_stay_listings(repo):
    hist = repo.city_history("Kochi", dt.date(2026, 12, 9))
    assert set(hist) == {1, 2, 5}
    stays, since = hist[1]
    assert stays == [(dt.date(2026, 12, 10), dt.date(2026, 12, 14))] and isinstance(since, dt.date)


def test_funnel_views_are_deduplicated_and_enquiries_bookings_come_from_tables(repo):
    with psycopg.connect(URL, autocommit=True) as c:
        c.execute("DELETE FROM insights.events")
        c.execute("DELETE FROM enquiries")
        c.execute("DELETE FROM short_stay_bookings")
        c.execute("INSERT INTO enquiries(property_id,sender_id,message) VALUES (1,2,'a'),(1,2,'b'),(5,2,'other owner')")
        c.execute("""INSERT INTO short_stay_bookings(property_id,owner_id,guest_id,request_key,check_in,check_out,nightly_rate,
                        total,status,hold_expires_at) VALUES
            (1,1,2,gen_random_uuid(),'2027-01-02','2027-01-04',3000,6000,'CONFIRMED',now()),     -- no confirmed_at: still counted
            (1,1,2,gen_random_uuid(),'2027-02-02','2027-02-04',3000,6000,'CANCELLED',now()),
            (5,3,2,gen_random_uuid(),'2027-01-02','2027-01-04',2500,5000,'CONFIRMED',now())""")
    for t, pid, sid in [("VIEW", 1, "s1"), ("VIEW", 1, "s1"), ("VIEW", 1, "s1"), ("VIEW", 1, "s2"), ("VIEW", 5, "s3"),
                        ("SEARCH", None, "s1")]:
        repo.record_event(t, pid, sid, None)
    mine = repo.funnel(30, "owner@example.com")
    assert (mine["VIEW"], mine["ENQUIRY"], mine["BOOKING"], mine["SEARCH"]) == (2, 2, 1, 0)
    everything = repo.funnel(30, None)
    assert (everything["VIEW"], everything["ENQUIRY"], everything["BOOKING"], everything["SEARCH"]) == (3, 3, 2, 1)
    with pytest.raises(Exception):
        repo.record_event("HACK", 1, None, None)


# ---------------------------------------------------------------- V19: ranking, outbox, moderation
def _q(conn, sql, args=()):
    return conn.execute(sql, args).fetchall()


def test_sql_quality_score_matches_the_python_score(repo):
    from app.analytics.quality import score_listing
    from tests.parity_cases import cases
    with psycopg.connect(URL, autocommit=True) as c:
        mismatches = []
        for i, k in enumerate(cases(150)):
            pid = c.execute(
                """INSERT INTO properties(owner_id,title,description,city,locality,category,property_type,price,
                       area_sqft,status,stay_type,nightly_rate,available_from,available_until)
                   VALUES (1,%s,%s,'Parity',%s,'RENT','HOUSE',100,%s,'ACTIVE',%s,%s,%s,%s) RETURNING id""",
                (k["title"], k["description"], k["locality"], k["area_sqft"], k["stay_type"], k["nightly_rate"],
                 k["available_from"], k["available_until"])).fetchone()[0]
            for n in range(k["photo_count"]):
                c.execute("INSERT INTO property_images(property_id,url,sort_order) VALUES (%s,%s,%s)", (pid, f"u{n}", n))
            sql_score = c.execute("SELECT listing_quality_score(%s)", (pid,)).fetchone()[0]
            py = score_listing(title=k["title"], description=k["description"], photo_count=k["photo_count"],
                               locality=k["locality"], area_sqft=k["area_sqft"], stay_type=k["stay_type"],
                               available_from=k["available_from"], available_until=k["available_until"],
                               nightly_rate=k["nightly_rate"]).score
            if sql_score != py:
                mismatches.append((i, sql_score, py))
        assert mismatches == []


def test_triggers_queue_each_notification_once(repo):
    with psycopg.connect(URL, autocommit=True) as c:
        c.execute("DELETE FROM notification_outbox")
        c.execute("INSERT INTO enquiries(property_id,sender_id,message) VALUES (1,2,'Free at New Year?')")
        bid = c.execute("""INSERT INTO short_stay_bookings(property_id,owner_id,guest_id,request_key,check_in,check_out,
                              nightly_rate,total,status,hold_expires_at)
                           VALUES (1,1,2,gen_random_uuid(),'2027-01-02','2027-01-05',3000,9000,'HELD',now()) RETURNING id"""
                        ).fetchone()[0]
        c.execute("UPDATE short_stay_bookings SET status='CONFIRMED' WHERE id=%s", (bid,))
        c.execute("UPDATE short_stay_bookings SET status='CONFIRMED' WHERE id=%s", (bid,))   # repeat: no duplicates
        c.execute("UPDATE short_stay_bookings SET status='CANCELLED' WHERE id=%s", (bid,))
        kinds = sorted(r[0] for r in c.execute("SELECT kind FROM notification_outbox").fetchall())
        assert kinds == ["BOOKING_CANCELLED"] * 2 + ["BOOKING_CONFIRMED"] * 2 + ["ENQUIRY_RECEIVED"]
        to = {r[0] for r in c.execute("SELECT recipient_email FROM notification_outbox").fetchall()}
        assert to == {"owner@example.com", "guest@example.com"}


def test_a_failing_outbox_never_breaks_the_enquiry(repo):
    with psycopg.connect(URL, autocommit=True) as c:
        before = c.execute("SELECT count(*) FROM enquiries").fetchone()[0]
        c.execute("ALTER TABLE notification_outbox ADD CONSTRAINT boom CHECK (false) NOT VALID")
        try:
            c.execute("INSERT INTO enquiries(property_id,sender_id,message) VALUES (1,2,'still saved?')")
        finally:
            c.execute("ALTER TABLE notification_outbox DROP CONSTRAINT boom")
        assert c.execute("SELECT count(*) FROM enquiries").fetchone()[0] == before + 1


def test_moderation_flag_and_restore_queue_owner_emails(repo):
    with psycopg.connect(URL, autocommit=True) as c:
        c.execute("DELETE FROM notification_outbox")
        c.execute("UPDATE properties SET moderation_status='FLAGGED', moderation_reason='Spam', moderated_at=now() WHERE id=5")
        c.execute("UPDATE properties SET moderation_status='APPROVED', moderated_at=now() + interval '1 second' WHERE id=5")
        rows = c.execute("SELECT kind, recipient_email FROM notification_outbox ORDER BY id").fetchall()
        assert rows == [("LISTING_FLAGGED", "other@example.com"), ("LISTING_RESTORED", "other@example.com")]


def test_flagged_listing_rejects_new_enquiries_holds_and_agreements_but_not_existing_ones(repo):
    with psycopg.connect(URL, autocommit=True) as c:
        c.execute("DELETE FROM notification_outbox")
        held = c.execute("""INSERT INTO short_stay_bookings(property_id,owner_id,guest_id,request_key,check_in,check_out,
                              nightly_rate,total,status,hold_expires_at)
                            VALUES (1,1,2,gen_random_uuid(),'2027-08-01','2027-08-03',3000,6000,'HELD',now() + interval '10 min')
                            RETURNING id""").fetchone()[0]
        c.execute("UPDATE properties SET moderation_status='FLAGGED', moderation_reason='x', moderated_at=now() WHERE id=1")
        try:
            attempts = [
                "INSERT INTO enquiries(property_id,sender_id,message) VALUES (1,2,'hi')",
                """INSERT INTO short_stay_bookings(property_id,owner_id,guest_id,request_key,check_in,check_out,nightly_rate,
                      total,status,hold_expires_at) VALUES (1,1,2,gen_random_uuid(),'2027-09-01','2027-09-03',3000,6000,'HELD',now())""",
                """INSERT INTO agreements(property_id,owner_id,tenant_id,status,term_type,rent_amount,billing_day,start_date,end_date)
                   VALUES (1,1,2,'DRAFT','LONG_TERM',1000,1,'2027-01-01','2027-11-30')""",
            ]
            for sql in attempts:
                with pytest.raises(psycopg.Error) as err:
                    c.execute(sql)
                assert err.value.sqlstate == "RM001"
            c.execute("UPDATE short_stay_bookings SET status='CONFIRMED', confirmed_at=now() WHERE id=%s", (held,))   # allowed
            c.execute("INSERT INTO enquiries(property_id,sender_id,message) VALUES (5,2,'different listing')")        # allowed
        finally:
            c.execute("UPDATE properties SET moderation_status='APPROVED' WHERE id=1")
