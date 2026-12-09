#!/usr/bin/env python3
"""Local integration test. Creates labelled test accounts and listings; deletes no existing data.

Run: BASE=http://localhost:8082 python3 scripts/test-stay-requests.py
"""
import concurrent.futures
import datetime
import json
import os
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
        with urllib.request.urlopen(req, timeout=20) as response:
            raw = response.read()
            return response.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as error:
        raw = error.read()
        return error.code, json.loads(raw) if raw else None

def expect(label, result, expected):
    status, value = result
    if status != expected:
        raise AssertionError(f"{label}: expected {expected}, got {status}: {value}")
    print("PASS", label)
    return value

def register(role, suffix):
    email = f"stay.{suffix}.{stamp}@test.local"
    token = expect("register " + suffix, request("POST", "/api/auth/register", {
        "name": "Stay request test " + suffix, "email": email, "password": "password123", "role": role
    }), 200)["token"]
    return email, token

owner_email, owner = register("OWNER", "owner")
_, other_owner = register("OWNER", "other-owner")
_, tenant1 = register("USER", "tenant1")
_, tenant2 = register("USER", "tenant2")
property = expect("create listing", request("POST", "/api/properties", {
    "title": "Stay request test " + stamp, "description": "Local test listing", "city": "RequestTest",
    "category": "RENT", "propertyType": "HOUSE", "price": 18000, "areaSqft": 900,
    "stayType": "BOTH", "availableFrom": day(0), "availableUntil": day(100),
    "securityDeposit": 36000, "rentalConditions": "No smoking; utilities are separate.", "imageUrls": []
}, owner), 201)
pid = property["id"]
payload = {
    "propertyId": pid, "startDate": day(10), "endDate": day(20), "termType": "SHORT_TERM",
    "tenantRequests": "Could we discuss a pet?", "acceptOwnerTerms": True,
    "expectedRent": 18000, "expectedDeposit": 36000, "expectedConditions": "No smoking; utilities are separate."
}
expect("acceptance required", request("POST", "/api/agreements/requests", {**payload, "acceptOwnerTerms": False}, tenant1), 400)
expect("stale price rejected", request("POST", "/api/agreements/requests", {**payload, "expectedRent": 1}, tenant1), 409)
expect("short stay requires end date", request("POST", "/api/agreements/requests", {**payload, "endDate": None}, tenant1), 400)
a = expect("tenant submits request", request("POST", "/api/agreements/requests", payload, tenant1), 201)
assert a["status"] == "PENDING_OWNER" and a["rentAmount"] == 18000 and a["depositAmount"] == 36000
assert a["ownerTermsSnapshot"] == payload["expectedConditions"] and a["tenantRequests"] == payload["tenantRequests"]
assert a["tenantTermsAcceptedAt"]
expect("tenant cannot approve", request("POST", f"/api/agreements/{a['id']}/approve", {}, tenant1), 403)
expect("other owner cannot approve", request("POST", f"/api/agreements/{a['id']}/approve", {}, other_owner), 403)
before = expect("no invoices before approval", request("GET", "/api/invoices", token=tenant1), 200)
assert not any(i["agreementId"] == a["id"] for i in before)
b = expect("second tenant can request same dates", request("POST", "/api/agreements/requests", payload, tenant2), 201)
updated = {key: property.get(key) for key in ("title", "description", "city", "locality", "state", "category", "propertyType", "areaSqft", "stayType", "availableFrom", "availableUntil", "securityDeposit")}
updated.update({"price": 21000, "rentalConditions": "Updated listing terms", "imageUrls": []})
expect("owner updates listing after requests", request("PUT", f"/api/properties/{pid}", updated, owner), 200)
stored = expect("request keeps original snapshot", request("GET", f"/api/agreements/{a['id']}", token=tenant1), 200)
assert stored["rentAmount"] == 18000 and stored["ownerTermsSnapshot"] == payload["expectedConditions"]
with concurrent.futures.ThreadPoolExecutor(2) as pool:
    responses = list(pool.map(lambda item: request("POST", f"/api/agreements/{item['id']}/approve", {}, owner)[0], (a, b)))
assert sorted(responses) == [200, 409], responses
print("PASS concurrent overlapping owner approvals", responses)
expect("decline remaining request", request("POST", f"/api/agreements/{(a if responses[0] == 409 else b)['id']}/owner-decline", {}, owner), 200)
approved = a if responses[0] == 200 else b
approved_token = tenant1 if responses[0] == 200 else tenant2
invoices = expect("approved tenant invoices", request("GET", "/api/invoices", token=approved_token), 200)
assert any(i["agreementId"] == approved["id"] for i in invoices)
print("PASS invoices created only after approval")
print(f"Labelled test listing {pid} and test accounts remain locally; owner: {owner_email}")
