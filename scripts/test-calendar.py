#!/usr/bin/env python3
"""Local integration test; creates labelled test accounts and records, without deleting data.

Run with BASE=http://localhost:8082 python3 scripts/test-calendar.py.
"""
import concurrent.futures
import datetime
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = os.getenv("BASE", "http://localhost:8080")
stamp = str(time.time_ns())
today = datetime.date.today()

def day(n):
    return (today + datetime.timedelta(days=n)).isoformat()

def request(method, path, body=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=20) as response:
            raw = response.read()
            return response.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as error:
        raw = error.read()
        return error.code, json.loads(raw) if raw else None

def expect(label, result, status):
    actual, body = result
    if actual != status:
        raise AssertionError(f"{label}: expected {status}, got {actual}: {body}")
    print("PASS", label)
    return body

def register(role):
    email = f"calendar.{role.lower()}.{stamp}@test.local"
    body = {"name": "Calendar test", "email": email, "password": "password123", "role": role}
    return email, expect("register " + role, request("POST", "/api/auth/register", body), 200)["token"]

owner_email, owner = register("OWNER")
tenant_email, tenant = register("USER")
city = "CalendarTest" + stamp
listing = expect("create listing", request("POST", "/api/properties", {
    "title": "Calendar integration test " + stamp, "description": "Local test listing",
    "city": city, "category": "RENT", "propertyType": "HOUSE", "price": 10000,
    "stayType": "BOTH", "availableFrom": day(0), "availableUntil": day(100), "imageUrls": []
}, owner), 201)
pid = listing["id"]

def draft(start, end):
    return expect("create draft", request("POST", "/api/agreements", {
        "propertyId": pid, "tenantEmail": tenant_email, "rentAmount": 10000,
        "startDate": day(start), "endDate": day(end), "termType": "SHORT_TERM"
    }, owner), 201)["id"]

def send(agreement):
    expect("send invitation", request("POST", f"/api/agreements/{agreement}/send", {}, owner), 200)

def accept(agreement):
    return request("POST", f"/api/agreements/{agreement}/accept", {}, tenant)

def search(start, end):
    query = urllib.parse.urlencode({"city": city, "stayType": "SHORT_TERM", "startDate": day(start), "endDate": day(end)})
    return expect("search", request("GET", "/api/properties?" + query), 200)

a, overlap, adjacent = draft(10, 15), draft(15, 20), draft(16, 20)
for agreement in (a, overlap, adjacent):
    send(agreement)
expect("create hold", request("POST", f"/api/properties/{pid}/calendar/holds", {"agreementId": a, "hours": 24}, owner), 201)
expect("reject overlapping hold", request("POST", f"/api/properties/{pid}/calendar/holds", {"agreementId": overlap, "hours": 24}, owner), 409)
assert not search(10, 15)
expect("held dates reject competing acceptance", accept(overlap), 409)
expect("accept held agreement", accept(a), 200)
expect("inclusive boundary conflicts", accept(overlap), 409)
expect("next day succeeds", accept(adjacent), 200)
assert not search(10, 15) and search(21, 22)
block = expect("block dates", request("POST", f"/api/properties/{pid}/calendar/blocks", {"startDate": day(25), "endDate": day(28)}, owner), 201)
assert not search(26, 26)
expect("tenant cannot access calendar", request("GET", f"/api/properties/{pid}/calendar", token=tenant), 403)
expect("remove block", request("DELETE", f"/api/properties/{pid}/calendar/blocks/{block['id']}", token=owner), 204)
assert search(26, 26)
x, y = draft(40, 45), draft(42, 47)
send(x)
send(y)
with concurrent.futures.ThreadPoolExecutor(2) as pool:
    statuses = list(pool.map(lambda agreement: accept(agreement)[0], (x, y)))
assert sorted(statuses) == [200, 409], statuses
print("PASS concurrent overlapping acceptances", statuses)
print(f"Test accounts and listing {pid} remain in the local database; owner: {owner_email}")
