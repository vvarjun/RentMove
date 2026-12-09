import json, uuid, urllib.request, urllib.error, hmac, hashlib, datetime, sys

BASE = __import__('os').environ.get('BASE', 'http://localhost:8083')
FAKE = 'http://127.0.0.1:9099'
SECRET = b'fake_test_secret_1234567890'
WEBHOOK_SECRET = b'fake_webhook_secret_1234567890'

def call(method, path, body=None, token=None, headers=None, base=BASE):
    data = json.dumps(body).encode() if body is not None else None
    h = {'Content-Type': 'application/json'}
    if token: h['Authorization'] = 'Bearer ' + token
    if headers: h.update(headers)
    req = urllib.request.Request(base + path, data=data, headers=h, method=method)
    try:
        with urllib.request.urlopen(req) as r:
            return r.status, json.loads(r.read() or b'null')
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:300]

def call_bytes(path, payload, headers):
    req = urllib.request.Request(BASE + path, data=payload,
        headers={'Content-Type': 'application/json', **headers}, method='POST')
    try:
        with urllib.request.urlopen(req) as r:
            return r.status, json.loads(r.read() or b'null')
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:300]

def login(email):
    code, r = call('POST', '/api/auth/login', {'email': email, 'password': 'password123'})
    assert code == 200, (code, r)
    return r['token']

def sig(data, secret):
    return hmac.new(secret, data.encode(), hashlib.sha256).hexdigest()

def fake_payment(order_id):
    code, r = call('GET', '/v1/orders/' + order_id + '/payments', base=FAKE)
    assert code == 200 and r.get('items'), r
    return r['items'][0]['id'], r['items'][0]['amount']

def hold(tenant, days=40):
    d = datetime.date.today() + datetime.timedelta(days=days)
    code, q = call('GET', f'/api/short-stays/quote?propertyId=29&checkIn={d}&checkOut={d+datetime.timedelta(days=3)}', token=tenant)
    assert code == 200, (code, q)
    code, h = call('POST', '/api/short-stays/holds', {'propertyId': 29, 'checkIn': str(d),
        'checkOut': str(d+datetime.timedelta(days=3)), 'expectedNightlyRate': q['nightlyRate'],
        'requestKey': str(uuid.uuid4()), 'acceptCancellationTerms': True}, token=tenant)
    assert code in (200, 201), (code, h)
    return h['id'], q

def order(tenant, booking_id, key=None):
    code, o = call('POST', '/api/payments/checkout/orders',
        {'kind': 'SHORT_STAY', 'referenceId': booking_id, 'requestKey': key or str(uuid.uuid4())}, token=tenant)
    assert code in (200, 201), (code, o)
    return o

def verify(tenant, o, payment_id):
    return call('POST', '/api/payments/checkout/verify', {'intentId': o['intentId'], 'orderId': o['orderId'],
        'paymentId': payment_id, 'signature': sig(o['orderId'] + '|' + payment_id, SECRET)}, token=tenant)

def main():
    tenant = login('demo.tenant@rentmove.local')
    owner = login('demo.owner@rentmove.local')
    code, cfg = call('GET', '/api/payments/checkout/config', token=tenant)
    assert code == 200 and cfg['mode'] == 'TEST', (code, cfg)
    print('PASS mode config:', cfg['mode'])

    # 1. verified checkout + idempotency
    b1, q1 = hold(tenant)
    key = str(uuid.uuid4())
    o1 = order(tenant, b1, key)
    o1b = order(tenant, b1, key)
    assert o1['orderId'] == o1b['orderId'] and o1['intentId'] == o1b['intentId'], (o1, o1b)
    print('PASS order creation is idempotent:', o1['orderId'])
    p1, amount = fake_payment(o1['orderId'])
    assert amount == o1['amount']
    code, v = verify(tenant, o1, p1)
    assert code == 200 and v['state'] == 'CAPTURED', (code, v)
    code, v2 = verify(tenant, o1, p1)
    assert code == 200 and v2['state'] == 'CAPTURED', (code, v2)
    print('PASS verified capture and repeat verify')

    # 2. webhook-first settlement + replay protection
    b2, _ = hold(tenant, days=50)
    o2 = order(tenant, b2)
    p2, _ = fake_payment(o2['orderId'])
    event = {'event': 'payment.captured', 'payload': {'payment': {'entity': {
        'id': p2, 'order_id': o2['orderId'], 'amount': o2['amount'], 'currency': 'INR', 'status': 'captured'}}}}
    raw = json.dumps(event, separators=(',', ':')).encode()
    code, r = call_bytes('/api/webhooks/razorpay', raw, {'X-Razorpay-Signature': sig(raw.decode(), WEBHOOK_SECRET)})
    assert code == 200 and r['status'] == 'PROCESSED', (code, r)
    code, r2 = call_bytes('/api/webhooks/razorpay', raw, {'X-Razorpay-Signature': sig(raw.decode(), WEBHOOK_SECRET)})
    assert code == 200 and r2['status'] == 'DUPLICATE', (code, r2)
    code, web_intent = call('GET', f"/api/payments/intents/{o2['intentId']}", token=tenant)
    assert web_intent['state'] == 'CAPTURED', web_intent
    print('PASS signed webhook settles order, replay deduped')

    # 3. guest refund under policy
    code, refund = call('POST', f'/api/short-stays/{b1}/cancel', {'reason': 'Guest cancellation'}, token=tenant)
    assert code == 200 and refund['kind'] == 'FULL' and refund['amountPaise'] == o1['amount'], (code, refund)
    code, bookings = call('GET', '/api/payments/bookings', token=tenant)
    assert any(b['bookingId'] == b1 and b['bookingStatus'] == 'CANCELLED' and b['paymentState'] == 'REFUNDED' for b in bookings), bookings
    print('PASS guest full refund with provider idempotency key')

    # 4. owner cancellation gives full refund
    b3, _ = hold(tenant, days=60)
    o3 = order(tenant, b3)
    p3, _ = fake_payment(o3['orderId'])
    code, v = verify(tenant, o3, p3)
    assert v['state'] == 'CAPTURED', v
    code, refund3 = call('POST', f'/api/short-stays/{b3}/cancel', {'reason': 'Owner cancellation'}, token=owner)
    assert code == 200 and refund3['kind'] == 'FULL', (code, refund3)
    print('PASS owner cancellation full refund')

    # 5. rent invoice checkout
    code, invs = call('GET', '/api/invoices', token=tenant)
    inv = next(i for i in invs if i['balance'] > 0 and i['status'] != 'VOID')
    o4 = order(tenant, inv['id'], key=None) if False else call('POST', '/api/payments/checkout/orders',
        {'kind': 'RENT_INVOICE', 'referenceId': inv['id'], 'requestKey': str(uuid.uuid4())}, token=tenant)
    assert o4[0] in (200, 201), o4
    o4 = o4[1]
    p4, _ = fake_payment(o4['orderId'])
    code, v = verify(tenant, o4, p4)
    assert code == 200 and v['state'] == 'CAPTURED', (code, v)
    code, invs2 = call('GET', '/api/invoices', token=tenant)
    paid = next(i for i in invs2 if i['id'] == inv['id'])
    assert paid['status'] in ('PAID', 'PARTIALLY_PAID') and paid['amountPaid'] > inv['amountPaid'], paid
    print('PASS rent invoice provider checkout')

    # 6. rejected cases
    code, bad = call('POST', '/api/payments/checkout/verify', {'intentId': o1['intentId'], 'orderId': o1['orderId'],
        'paymentId': p1, 'signature': '0'*64}, token=tenant)
    assert code == 400, (code, bad)
    code, no_sig = call('POST', '/api/webhooks/razorpay', {'event': 'payment.failed'})
    assert code == 401, (code, no_sig)
    print('PASS bad signatures rejected')

if __name__ == '__main__':
    try:
        main()
        print('PAYMENT CHECKS COMPLETE')
    except Exception as e:
        print('FAIL', repr(e)); sys.exit(1)
