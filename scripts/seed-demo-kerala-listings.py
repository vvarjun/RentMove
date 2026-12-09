#!/usr/bin/env python3
"""Add polished, clearly illustrative Kerala listings for the shareholder demo.

Idempotent: skips any title that already exists for the demo owner. Titles,
localities, rents and descriptions are inspired by public Kerala rental/homestay
listings and are sample presentation data only, not real offers.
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
TODAY = datetime.date.today()

def img(photo_id):
    return f'https://images.unsplash.com/photo-{photo_id}?auto=format&fit=crop&w=1200&q=80'

IMAGES = {
    'fort_kochi_house': img('1674414614562-59d4e8f6bc27'),
    'chinese_nets': img('1558025638-565ae7710b3f'),
    'kochi_sea': img('1571980844080-5568fbce49f7'),
    'kumarakom': img('1715785849770-22374ff8bdfb'),
    'tea': img('1684943093328-cc2c083d9e1b'),
    'wayanad': img('1662281208885-15822c6fd794'),
    'varkala_cliff': img('1660314159014-79d411e1c53d'),
    'varkala_beach': img('1697193374276-c72ea25d4274'),
    'munnar_village': img('1742106848767-9f2a875d0f59'),
    'interior': img('1631510390389-c1e4fb20ff31'),
}

LONG_TERM_CONDITIONS = (
    '11-month fixed term. Renewal by request only, with a fresh agreement for each term. '
    'Monthly rent in advance; maintenance and utilities as agreed with the owner. '
    'No subletting. Two months\' notice to vacate.'
)
SHORT_TERM_CONDITIONS = (
    'Short stays only. Check-in 2 PM IST; checkout day is blocked for cleaning. '
    'No parties or events. Intended cancellation policy: full refund at least 24 hours before '
    'check-in, 50% within 24 hours, no guest self-service at or after check-in. '
    'Razorpay test checkout only; no real money moves.'
)

LISTINGS = [
    {
        'title': 'Fort Kochi heritage 2BHK near the Chinese fishing nets',
        'description': 'A restored Portuguese-style heritage home on a quiet Fort Kochi lane, a short walk from the Chinese fishing nets, St Francis Church and the waterfront cafés. Two bedrooms, a shaded courtyard and a veranda that catches the evening breeze. Sample listing for the RentMove demo.',
        'city': 'Kochi', 'locality': 'Fort Kochi', 'propertyType': 'HOUSE', 'price': 36000,
        'areaSqft': 1450, 'images': ['fort_kochi_house', 'chinese_nets', 'kochi_sea'],
        'stayType': 'LONG_TERM', 'deposit': 100000, 'conditions': LONG_TERM_CONDITIONS, 'nightlyRate': None,
    },
    {
        'title': 'Kakkanad 3BHK villa near Infopark',
        'description': 'A bright, well-maintained three-bedroom home in a gated compound off the Thevakkal road. Three air-conditioned bedrooms, covered parking and a small garden. Close to Infopark, Civil Station, schools and hospitals. Sample listing for the RentMove demo.',
        'city': 'Kochi', 'locality': 'Kakkanad', 'propertyType': 'HOUSE', 'price': 45000,
        'areaSqft': 1950, 'images': ['interior', 'fort_kochi_house'],
        'stayType': 'LONG_TERM', 'deposit': 135000, 'conditions': LONG_TERM_CONDITIONS, 'nightlyRate': None,
    },
    {
        'title': 'Marine Drive backwater 2BHK apartment',
        'description': 'A comfortable two-bedroom apartment with a balcony overlooking the backwaters, close to the Marine Drive promenade and the city centre. Covered parking, lift access and a responsive residents\' association. Sample listing for the RentMove demo.',
        'city': 'Kochi', 'locality': 'Marine Drive', 'propertyType': 'APARTMENT', 'price': 28000,
        'areaSqft': 1100, 'images': ['kochi_sea', 'interior'],
        'stayType': 'LONG_TERM', 'deposit': 84000, 'conditions': LONG_TERM_CONDITIONS, 'nightlyRate': None,
    },
    {
        'title': 'Munnar tea garden 2BHK cottage',
        'description': 'A cosy cottage on the edge of a working tea estate near Chithirapuram, with misty valley views and a fireplace. A quiet base for walks, tea-factory visits and the drive to Mattupetty. Sample listing for the RentMove demo.',
        'city': 'Munnar', 'locality': 'Chithirapuram', 'propertyType': 'HOUSE', 'price': 24000,
        'areaSqft': 900, 'images': ['tea', 'munnar_village'],
        'stayType': 'LONG_TERM', 'deposit': 72000, 'conditions': LONG_TERM_CONDITIONS, 'nightlyRate': None,
    },
    {
        'title': 'Kumarakom backwater family home',
        'description': 'A spacious family home near the Kumarakom backwaters with a private jetty, covered dining deck and mature coconut trees. Ideally suited to a family wanting a slower pace close to Kottayam. Sample listing for the RentMove demo.',
        'city': 'Kottayam', 'locality': 'Kumarakom', 'propertyType': 'HOUSE', 'price': 35000,
        'areaSqft': 1800, 'images': ['kumarakom', 'kochi_sea'],
        'stayType': 'LONG_TERM', 'deposit': 105000, 'conditions': LONG_TERM_CONDITIONS, 'nightlyRate': None,
    },
    {
        'title': 'Varkala cliff studio with sea view',
        'description': 'A compact studio on the North Cliff, a short walk from Papanasam beach. Air-conditioned, fast Wi-Fi, a kitchenette and a shared deck for sunset views. Popular with solo renters and couples. Sample listing for the RentMove demo.',
        'city': 'Varkala', 'locality': 'North Cliff', 'propertyType': 'APARTMENT', 'price': 18000,
        'areaSqft': 520, 'images': ['varkala_cliff', 'varkala_beach'],
        'stayType': 'LONG_TERM', 'deposit': 54000, 'conditions': LONG_TERM_CONDITIONS, 'nightlyRate': None,
    },
    {
        'title': 'Wayanad plantation 3BHK farmhouse',
        'description': 'A simple three-bedroom farmhouse amid coffee and cardamom plantations near Kalpetta, with a wide veranda and cool hill air. Good for a longer stay close to nature and the Wayanad trails. Sample listing for the RentMove demo.',
        'city': 'Wayanad', 'locality': 'Kalpetta', 'propertyType': 'HOUSE', 'price': 26000,
        'areaSqft': 1600, 'images': ['wayanad', 'tea'],
        'stayType': 'LONG_TERM', 'deposit': 78000, 'conditions': LONG_TERM_CONDITIONS, 'nightlyRate': None,
    },
    {
        'title': 'Marari beach villa by the palms',
        'description': 'A breezy two-bedroom villa a short walk from Marari beach, with palm-shaded gardens, an outdoor dining area and a caretaker on call. A relaxed base for a beach break. Sample listing for the RentMove demo.',
        'city': 'Alappuzha', 'locality': 'Mararikulam', 'propertyType': 'HOUSE', 'price': 90000,
        'areaSqft': 1200, 'images': ['varkala_beach', 'kochi_sea'],
        'stayType': 'SHORT_TERM', 'deposit': 0, 'conditions': SHORT_TERM_CONDITIONS, 'nightlyRate': 4200,
    },
    {
        'title': 'Kumarakom houseboat-edge cottage',
        'description': 'A cosy cottage close to the Kumarakom boat jetty, with a small private jetty and views of the backwaters. Breakfast and a canoe can be arranged through the caretaker. Sample listing for the RentMove demo.',
        'city': 'Kottayam', 'locality': 'Kumarakom', 'propertyType': 'HOUSE', 'price': 110000,
        'areaSqft': 850, 'images': ['kumarakom', 'tea'],
        'stayType': 'SHORT_TERM', 'deposit': 0, 'conditions': SHORT_TERM_CONDITIONS, 'nightlyRate': 5200,
    },
    {
        'title': 'Wayanad misty hilltop cottage',
        'description': 'A two-bedroom cottage on a quiet hilltop near Kalpetta, with a veranda for misty mornings and short walks into the surrounding plantation. A peaceful short-stay escape. Sample listing for the RentMove demo.',
        'city': 'Wayanad', 'locality': 'Kalpetta', 'propertyType': 'HOUSE', 'price': 80000,
        'areaSqft': 700, 'images': ['wayanad', 'munnar_village'],
        'stayType': 'SHORT_TERM', 'deposit': 0, 'conditions': SHORT_TERM_CONDITIONS, 'nightlyRate': 3600,
    },
]


def call(method, path, body=None, token=None):
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=45) as response:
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
for item in LISTINGS:
    if item['title'] in existing:
        print(f'SKIP existing: {item["title"]}')
        continue
    urls = [IMAGES[key] for key in item['images']]
    body = {
        'title': item['title'], 'description': item['description'], 'city': item['city'],
        'locality': item['locality'], 'state': 'Kerala', 'category': 'RENT',
        'propertyType': item['propertyType'], 'price': item['price'], 'areaSqft': item['areaSqft'],
        'imageUrl': urls[0], 'imageUrls': urls, 'stayType': item['stayType'],
        'availableFrom': str(TODAY - datetime.timedelta(days=1)),
        'availableUntil': str(TODAY + datetime.timedelta(days=400)),
        'securityDeposit': item['deposit'], 'rentalConditions': item['conditions'],
        'nightlyRate': item['nightlyRate'],
    }
    result = expect(call('POST', '/api/properties', body, token), 201, f'Create {item["title"]}')
    created.append(result)
    price = f'₹{item["nightlyRate"]}/night' if item['nightlyRate'] else f'₹{item["price"]}/month'
    print(f'CREATED #{result["id"]}: {result["title"]} — {price} ({item["city"]})')

print(f'Done. Created {len(created)} listing(s); {len(LISTINGS) - len(created)} already existed.')
print('Sample listings are illustrative only; no real property or owner details are used.')
