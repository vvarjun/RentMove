#!/usr/bin/env python3
"""Add clearly labelled short-stay demo listings to an existing RentMove database.

Uses the public API, so the backend must be running and the demo owner must exist.
Run against an isolated or local demo database only; it creates records and never deletes.

  BASE=http://localhost:8080 python3 scripts/seed-demo-short-stays.py
"""
import datetime
import json
import os
import sys
import urllib.error
import urllib.request

BASE = os.getenv('BASE', 'http://localhost:8080')
EMAIL = os.getenv('DEMO_OWNER_EMAIL', 'demo.owner@rentmove.local')
PASSWORD = os.getenv('DEMO_OWNER_PASSWORD', 'password123')
today = datetime.date.today()

LISTINGS = [
    {
        'title': 'Demo short stay — Fort Kochi heritage cottage',
        'description': 'A restored two-bedroom Kerala house with a shaded courtyard, veranda and outdoor shower, two minutes from Fort Kochi beach and the cafés on Princess Street. Ideal for a weekend or a workation. Demo listing for short-stay testing.',
        'city': 'Kochi', 'locality': 'Fort Kochi', 'propertyType': 'HOUSE',
        'price': 65000, 'areaSqft': 1650, 'nightlyRate': 3200,
        'rentalConditions': 'Short stays only. Check-in 2 PM IST. Maximum 4 guests. No parties or events. Caretaker on site. Checkout day is reserved for cleaning.',
        'images': ['fortkochi-courtyard', 'fortkochi-veranda', 'fortkochi-bedroom'],
    },
    {
        'title': 'Demo short stay — Varkala cliff studio',
        'description': 'Compact sea-view studio on the North Cliff, a short walk from Papanasam beach. Air-conditioned, fast Wi-Fi, kitchenette and a shared sunset deck. Good for solo travellers and couples. Demo listing for short-stay testing.',
        'city': 'Varkala', 'locality': 'North Cliff', 'propertyType': 'APARTMENT',
        'price': 42000, 'areaSqft': 480, 'nightlyRate': 2400,
        'rentalConditions': 'Short stays only. Check-in 2 PM IST. Maximum 2 guests. Quiet hours after 10 PM. No smoking indoors. Checkout day is reserved for cleaning.',
        'images': ['varkala-cliff', 'varkala-studio', 'varkala-sunset'],
    },
    {
        'title': 'Demo short stay — Kumarakom backwater cottage',
        'description': 'Two-bedroom cottage on a quiet backwater channel with a private jetty, canoe and covered dining deck. Breakfast and a caretaker can be arranged. Best for families and small groups. Demo listing for short-stay testing.',
        'city': 'Kottayam', 'locality': 'Kumarakom', 'propertyType': 'HOUSE',
        'price': 85000, 'areaSqft': 1400, 'nightlyRate': 4500,
        'rentalConditions': 'Short stays only. Check-in 2 PM IST. Maximum 6 guests. No loud music or parties. Children must be supervised near the water. Checkout day is reserved for cleaning.',
        'images': ['kumarakom-jetty', 'kumarakom-cottage', 'kumarakom-deck'],
    },
    {
        'title': 'Demo short stay — Munnar tea estate cottage',
        'description': 'Cosy one-bedroom cottage inside a working tea estate with valley views, a fireplace and breakfast on request. A quiet base for Munnar walks and tea-factory visits. Demo listing for short-stay testing.',
        'city': 'Munnar', 'locality': 'Chithirapuram', 'propertyType': 'HOUSE',
        'price': 50000, 'areaSqft': 720, 'nightlyRate': 2800,
        'rentalConditions': 'Short stays only. Check-in 2 PM IST. Maximum 3 guests. No parties. The estate road is steep; parking is at the main gate. Checkout day is reserved for cleaning.',
        'images': ['munnar-estate', 'munnar-cottage', 'munnar-valley'],
    },
]


def call(method, path, body=None, token=None):
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return response.status, json.loads(response.read())
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode(errors='replace')


def expect(result, status, action):
    if result[0] != status:
        sys.exit(f'{action} failed: HTTP {result[0]} {result[1]}')
    return result[1]


token = expect(call('POST', '/api/auth/login', {'email': EMAIL, 'password': PASSWORD}), 200, 'Demo owner login')['token']
existing = {item['title'] for item in expect(call('GET', '/api/properties/mine', token=token), 200, 'Owner listings')}
created = []
for listing in LISTINGS:
    if listing['title'] in existing:
        print(f'SKIP existing: {listing["title"]}')
        continue
    images = [f'https://picsum.photos/seed/rentmove-{seed}/1200/800' for seed in listing['images']]
    body = {
        'title': listing['title'], 'description': listing['description'], 'city': listing['city'],
        'locality': listing['locality'], 'state': 'Kerala', 'category': 'RENT',
        'propertyType': listing['propertyType'], 'price': listing['price'], 'areaSqft': listing['areaSqft'],
        'imageUrl': images[0], 'imageUrls': images, 'stayType': 'SHORT_TERM',
        'availableFrom': str(today - datetime.timedelta(days=1)),
        'availableUntil': str(today + datetime.timedelta(days=545)),
        'securityDeposit': 0, 'rentalConditions': listing['rentalConditions'],
        'nightlyRate': listing['nightlyRate'],
    }
    result = expect(call('POST', '/api/properties', body, token), 201, f'Create {listing["title"]}')
    created.append(result)
    print(f'CREATED #{result["id"]}: {result["title"]} — ₹{listing["nightlyRate"]}/night ({listing["city"]})')

print(f'Done. Created {len(created)} listing(s); {len(LISTINGS) - len(created)} already existed.')
print('Guest test account: demo.tenant@rentmove.local / password123')
