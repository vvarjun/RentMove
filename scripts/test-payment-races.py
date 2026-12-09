#!/usr/bin/env python3
"""Exercise mock payment races against a running API. Creates data; deletes nothing.

Use an isolated test database: BASE=http://localhost:8083 python3 scripts/test-payment-races.py
"""
import concurrent.futures
import datetime
import json
import os
import threading
import time
import urllib.error
import urllib.request

BASE = os.getenv("BASE", "http://localhost:8080")
stamp = str(time.time_ns())
today = datetime.date.today()

def day(offset):
    return (today + datetime.timedelta(days=offset)).isoformat()

def request(method, path, body=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as response:
            raw = response.read()
            return response.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as error:
        raw = error.read()
        return error.code, json.loads(raw) if raw else None

def expect(result, status):
    assert result[0] == status, (status, result)
    return result[1]

def race(path, token, count=12):
    barrier = threading.Barrier(count)
    def run(_):
        barrier.wait()
        return request("POST", path, {}, token)[0]
    with concurrent.futures.ThreadPoolExecutor(count) as pool:
        return list(pool.map(run, range(count)))

def payments(token, kind):
    return [p for p in expect(request("GET", "/api/payments", token=token), 200) if p["type"] == kind]

def register(role):
    return expect(request("POST", "/api/auth/register", {
        "name": "Payment race " + role, "email": f"race.{role}.{stamp}@test.local",
        "password": "password123", "role": role
    }), 200)["token"]

owner, tenant = register("OWNER"), register("USER")
statuses = race("/api/subscription/subscribe", owner)
assert statuses == [200] * len(statuses), statuses
assert len(payments(owner, "SUBSCRIPTION")) == 1
print("PASS concurrent first subscription and retries")

listing = expect(request("POST", "/api/properties", {
    "title": "Payment race " + stamp, "description": "Local test listing", "city": "RaceTest",
    "category": "RENT", "propertyType": "HOUSE", "price": 18000, "areaSqft": 900,
    "stayType": "BOTH", "availableFrom": day(-10), "availableUntil": day(100),
    "securityDeposit": 36000, "rentalConditions": "Test terms", "imageUrls": []
}, owner), 201)
agreement = expect(request("POST", "/api/agreements/requests", {
    "propertyId": listing["id"], "startDate": day(0), "endDate": day(30), "termType": "SHORT_TERM",
    "acceptOwnerTerms": True, "expectedRent": 18000, "expectedDeposit": 36000,
    "expectedConditions": "Test terms"
}, tenant), 201)
aid = agreement["id"]
expect(request("POST", f"/api/agreements/{aid}/approve", {}, owner), 200)
statuses = race(f"/api/agreements/{aid}/commission/settle", owner)
assert statuses.count(200) == 1 and statuses.count(400) == len(statuses)-1, statuses
assert len(payments(owner, "COMMISSION")) == 1
print("PASS concurrent commission settlement")

bill = expect(request("POST", "/api/bills", {
    "agreementId": aid, "billType": "WATER", "periodStart": day(-2),
    "periodEnd": day(-1), "dueDate": day(0), "amount": 100
}, owner), 201)
statuses = race(f"/api/bills/{bill['id']}/pay", tenant)
assert statuses.count(200) == 1 and statuses.count(400) == len(statuses)-1, statuses
assert len(payments(tenant, "BILL")) == 1
print("PASS concurrent utility bill payment")

expect(request("POST", f"/api/agreements/{aid}/mandate", {"method": "UPI_AUTOPAY"}, tenant), 200)
bill2 = expect(request("POST", "/api/bills", {
    "agreementId": aid, "billType": "INTERNET", "periodStart": day(-2),
    "periodEnd": day(-1), "dueDate": day(0), "amount": 200
}, owner), 201)
barrier = threading.Barrier(2)
def pay_or_debit(path):
    barrier.wait()
    return request("POST", path, {}, tenant)[0]
with concurrent.futures.ThreadPoolExecutor(2) as pool:
    statuses = list(pool.map(pay_or_debit, [f"/api/bills/{bill2['id']}/pay", "/api/payments/auto-debit/run"]))
assert statuses[0] in (200, 400) and statuses[1] == 200, statuses
assert len([p for p in payments(tenant, "BILL") if p["billId"] == bill2["id"]]) == 1
print("PASS manual payment racing auto-debit")

expect(request("POST", "/api/subscription/cancel", {}, owner), 200)
statuses = race("/api/subscription/subscribe", owner)
assert statuses == [200] * len(statuses), statuses
assert len(payments(owner, "SUBSCRIPTION")) == 2
print("PASS resubscription after cancellation")
print("Test accounts and records remain in the configured database.")
