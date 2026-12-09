#!/usr/bin/env python3
"""Test-only holds against an isolated API with APP_SHORT_STAY_TEST_HOLDS=true. Creates records."""
import concurrent.futures
import datetime
import json
import os
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

base = os.getenv('BASE', 'http://localhost:8087')
stamp = str(time.time_ns())
today = datetime.date.today()
def date(n): return str(today + datetime.timedelta(days=n))
def request(method, path, token=None, body=None):
    headers = {'Content-Type': 'application/json'}
    if token: headers['Authorization'] = 'Bearer ' + token
    data = json.dumps(body).encode() if body is not None else None
    try:
        with urllib.request.urlopen(urllib.request.Request(base+path,data=data,headers=headers,method=method),timeout=30) as response:
            return response.status, json.loads(response.read())
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode(errors='replace')
def expect(result, status):
    assert result[0] == status, (status,result)
    return result[1]
def register(role, name):
    return expect(request('POST','/api/auth/register',body={'name':name,'email':f'hold.{name}.{stamp}@test.local','password':'password123','role':role}),200)['token']
owner, guest1, guest2 = register('OWNER','owner'),register('USER','guest1'),register('USER','guest2')
listing = expect(request('POST','/api/properties',owner,{'title':'Hold test '+stamp,'description':'Test','city':'Hold'+stamp,
    'category':'RENT','propertyType':'HOUSE','price':10000,'nightlyRate':1000,'stayType':'SHORT_TERM',
    'securityDeposit':0,'availableFrom':date(0),'availableUntil':date(60),'imageUrls':[]}),201)
pid = listing['id']; path = '/api/short-stays/holds'
def payload(key): return {'propertyId':pid,'checkIn':date(10),'checkOut':date(12),'expectedNightlyRate':1000,'requestKey':str(key),'acceptCancellationTerms':True}
first_key, second_key = uuid.uuid4(),uuid.uuid4()
barrier=threading.Barrier(2)
def create(item):
    token, key = item; barrier.wait(); return request('POST',path,token,payload(key))
with concurrent.futures.ThreadPoolExecutor(2) as pool:
    results=list(pool.map(create,[(guest1,first_key),(guest2,second_key)]))
assert sorted(r[0] for r in results)==[200,409], results
winner, key = (guest1, first_key) if results[0][0]==200 else (guest2,second_key)
loser = guest2 if winner==guest1 else guest1
hold=next(r[1] for r in results if r[0]==200)
assert hold['status']=='HELD' and hold['total']==2000
assert expect(request('POST',path,winner,payload(key)),200)['id']==hold['id']
expect(request('POST',path,winner,{**payload(key),'checkOut':date(13)}),409)
expect(request('DELETE',path+'/'+str(hold['id']),loser),404)
expect(request('POST',f'/api/properties/{pid}/calendar/blocks',owner,{'startDate':date(12),'endDate':date(12)}),409)
query=urllib.parse.urlencode({'city':'Hold'+stamp,'startDate':date(12),'endDate':date(12)})
assert expect(request('GET','/api/properties?'+query),200)==[]
expect(request('DELETE',path+'/'+str(hold['id']),winner),200)
expect(request('POST',f"/api/short-stays/simulated/holds/{hold['id']}/confirm",winner,{}),409)
assert len(expect(request('GET','/api/properties?'+query),200))==1
print('PASS concurrent hold, checkout-day buffer, idempotency, ownership, search and release')
new_hold=expect(request('POST',path,guest1,payload(uuid.uuid4())),200)
confirm=f"/api/short-stays/simulated/holds/{new_hold['id']}/confirm"
expect(request('POST',confirm,owner,{}),403)
with concurrent.futures.ThreadPoolExecutor(2) as pool:
    confirmations=list(pool.map(lambda _:request('POST',confirm,guest1,{}),range(2)))
assert all(r[0]==200 and r[1]['status']=='CONFIRMED' for r in confirmations), confirmations
bookings=expect(request('GET','/api/short-stays/simulated/bookings',owner),200)
assert any(b['id']==new_hold['id'] and b['status']=='CONFIRMED' for b in bookings)
assert expect(request('GET','/api/properties?'+query),200)==[]
cancel=f"/api/short-stays/simulated/bookings/{new_hold['id']}/cancel"
with concurrent.futures.ThreadPoolExecutor(2) as pool:
    cancellations=list(pool.map(lambda _:request('POST',cancel,owner,{}),range(2)))
assert all(r[0]==200 and r[1]['simulatedRefundAmount']==2000 for r in cancellations), cancellations
assert len(expect(request('GET','/api/properties?'+query),200))==1
print('PASS simulated confirmation, owner visibility, repeated cancellation and full simulated refund')
india=datetime.timezone(datetime.timedelta(hours=5,minutes=30))
india_now=datetime.datetime.now(india)
checkin=india_now.date()+(datetime.timedelta(days=1) if india_now.hour>=14 else datetime.timedelta())
soon={**payload(uuid.uuid4()),'checkIn':str(checkin),'checkOut':str(checkin+datetime.timedelta(days=1))}
soon_hold=expect(request('POST',path,guest2,soon),200)
expect(request('POST',f"/api/short-stays/simulated/holds/{soon_hold['id']}/confirm",guest2,{}),200)
refund=expect(request('POST',f"/api/short-stays/simulated/bookings/{soon_hold['id']}/cancel",guest2,{}),200)
assert refund['simulatedRefundAmount']==500,refund
print('PASS guest cancellation within 24 hours records a 50% simulated refund')
print('Test records remain in the isolated database; no Razorpay call or real money was involved.')
