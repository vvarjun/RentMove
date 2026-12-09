#!/usr/bin/env python3
"""Verify paginated search against a running API; creates labelled test records."""
import datetime
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request

base = os.getenv("BASE", "http://localhost:8080")
stamp = str(time.time_ns())
city = "Page" + stamp
today = datetime.date.today()

def call(method, path, body=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = json.dumps(body).encode() if body is not None else None
    try:
        with urllib.request.urlopen(urllib.request.Request(base + path, data=data, headers=headers, method=method), timeout=30) as r:
            return r.status, json.loads(r.read()), r.headers
    except urllib.error.HTTPError as e:
        return e.code, None, e.headers

status, account, _ = call("POST", "/api/auth/register", {"name": "Page test", "email": f"page.{stamp}@test.local", "password": "password123", "role": "OWNER"})
assert status == 200
for n in range(5):
    status, listing, _ = call("POST", "/api/properties", {"title": f"Page test {n}", "description": "Search test", "city": city,
        "category": "RENT", "propertyType": "HOUSE", "price": 1000+n, "stayType": "BOTH",
        "nightlyRate": 250, "availableFrom": str(today), "availableUntil": str(today+datetime.timedelta(days=30)), "imageUrls": []}, account["token"])
    assert status == 201, status
    assert listing["nightlyRate"] == 250 and listing["price"] == 1000+n
seen = []
for page in range(3):
    query = urllib.parse.urlencode({"city": city, "size": 2, "page": page, "stayType": "SHORT_TERM", "startDate": str(today), "endDate": str(today+datetime.timedelta(days=2))})
    status, data, headers = call("GET", "/api/properties?" + query)
    assert status == 200 and len(data) == (2 if page < 2 else 1), (status, data)
    assert headers.get("X-Has-More") == ("true" if page < 2 else "false")
    seen.extend(p["id"] for p in data)
assert len(set(seen)) == 5
assert call("GET", "/api/properties?size=101")[0] == 400
assert call("GET", "/api/properties?page=-1")[0] == 400
status, plot, _ = call("POST", "/api/properties", {"title": "Plot " + stamp, "description": "Plot test", "city": city,
    "category": "RENT", "propertyType": "PLOT", "price": 5000, "imageUrls": []}, account["token"])
assert status == 201
tenant_email = f"page.tenant.{stamp}@test.local"
status, tenant, _ = call("POST", "/api/auth/register", {"name": "Page tenant", "email": tenant_email, "password": "password123", "role": "USER"})
assert status == 200
assert call("POST", "/api/enquiries", {"propertyId": plot["id"], "message": "Interested in this plot"}, tenant["token"])[0] == 201
assert call("POST", "/api/agreements", {"propertyId": plot["id"], "tenantEmail": tenant_email, "rentAmount": 5000,
    "startDate": str(today), "endDate": str(today+datetime.timedelta(days=10))}, account["token"])[0] == 400
print("PASS plot enquiry and rejection of in-app plot agreement")
print("PASS separate nightly rate, pagination, date filters, distinct results and bounds; test records remain in the database")
