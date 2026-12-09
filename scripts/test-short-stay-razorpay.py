#!/usr/bin/env python3
"""Isolated test-mode checkout regression. --fake-provider starts a local fake, not Razorpay.

Start the API with SPRING_PROFILES_ACTIVE=test, APP_RAZORPAY_TEST_API_URL=http://127.0.0.1:9099/v1,
RAZORPAY_KEY_ID=rzp_test_fake, RAZORPAY_KEY_SECRET=fake_secret and an isolated DB.
Set TEST_DB to that database name to exercise expiry. Creates labelled records; deletes nothing.
"""
import concurrent.futures
import datetime
import hashlib
import hmac
import http.server
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid

if '--fake-provider' in sys.argv:
    class Fake(http.server.BaseHTTPRequestHandler):
        orders={}
        def read_body(self):
            if self.headers.get('Transfer-Encoding','').lower()=='chunked':
                chunks=[]
                while True:
                    size=int(self.rfile.readline().strip().split(b';')[0],16)
                    if size==0:self.rfile.readline();break
                    chunks.append(self.rfile.read(size));self.rfile.read(2)
                return b''.join(chunks)
            return self.rfile.read(int(self.headers.get('Content-Length','0')))
        def do_POST(self):
            body=json.loads(self.read_body())
            if self.path!='/v1/orders': self.send_error(404);return
            assert body.get('currency')=='INR' and body.get('payment_capture')==1 and body.get('notes',{}).get('mode')=='test',body
            oid='order_'+uuid.uuid4().hex[:14];self.orders[oid]=body
            data=json.dumps({'id':oid,'amount':body['amount'],'currency':'INR'}).encode()
            self.send_response(200);self.send_header('Content-Type','application/json');self.end_headers();self.wfile.write(data)
        def do_GET(self):
            payment=self.path.rsplit('/',1)[-1];oid='order_'+payment.removeprefix('pay_')
            if oid not in self.orders:self.send_error(404);return
            data=json.dumps({'id':payment,'order_id':oid,'amount':self.orders[oid]['amount'],'currency':'INR','status':'captured'}).encode()
            self.send_response(200);self.send_header('Content-Type','application/json');self.end_headers();self.wfile.write(data)
        def log_message(self,*args):pass
    http.server.ThreadingHTTPServer(('127.0.0.1',9099),Fake).serve_forever();sys.exit()

base=os.getenv('BASE','http://localhost:8087');stamp=str(time.time_ns());today=datetime.date.today()
def day(n):return str(today+datetime.timedelta(days=n))
def call(method,path,body=None,token=None):
    headers={'Content-Type':'application/json'}
    if token:headers['Authorization']='Bearer '+token
    data=json.dumps(body).encode() if body is not None else None
    try:
        with urllib.request.urlopen(urllib.request.Request(base+path,data=data,headers=headers,method=method),timeout=30) as r:
            return r.status,json.loads(r.read())
    except urllib.error.HTTPError as e:return e.code,e.read().decode(errors='replace')
def expect(result,status):
    assert result[0]==status,(status,result)
    return result[1]
def register(role,name):return expect(call('POST','/api/auth/register',{'name':name,'email':f'rzp.{name}.{stamp}@test.local','password':'password123','role':role}),200)['token']
owner,guest,other=register('OWNER','owner'),register('USER','guest'),register('USER','other')
p=expect(call('POST','/api/properties',{'title':'Checkout test','description':'Test only','city':'Test','category':'RENT','propertyType':'HOUSE','price':20000,'nightlyRate':1000,'stayType':'SHORT_TERM','availableFrom':day(0),'availableUntil':day(100),'imageUrls':[]},owner),201)
def hold(token,start,end):return expect(call('POST','/api/short-stays/holds',{'propertyId':p['id'],'checkIn':day(start),'checkOut':day(end),'expectedNightlyRate':1000,'requestKey':str(uuid.uuid4()),'acceptCancellationTerms':True},token),200)
def order(h,token):return call('POST','/api/sandbox/razorpay/short-stays/orders',{'holdId':h['id']},token)
def verify(h,o,token,valid=True):
    payment='pay_'+o['orderId'].removeprefix('order_')
    sig=hmac.new(b'fake_secret',(o['orderId']+'|'+payment).encode(),hashlib.sha256).hexdigest() if valid else '0'*64
    return call('POST','/api/sandbox/razorpay/short-stays/verify',{'holdId':h['id'],'orderId':o['orderId'],'paymentId':payment,'signature':sig},token)
h=hold(guest,10,12)
expect(order(h,other),404)
o=expect(order(h,guest),200);assert expect(order(h,guest),200)['orderId']==o['orderId']
expect(call('POST',f"/api/short-stays/simulated/holds/{h['id']}/confirm",{},guest),409)
expect(call('DELETE',f"/api/short-stays/holds/{h['id']}",token=guest),409)
expect(verify(h,o,guest,False),400)
with concurrent.futures.ThreadPoolExecutor(2) as pool: results=list(pool.map(lambda _:verify(h,o,guest),range(2)))
assert all(r[0]==200 and r[1]['status']=='CAPTURED' for r in results),results
assert any(b['id']==h['id'] for b in expect(call('GET','/api/sandbox/razorpay/short-stays/bookings',token=owner),200))
expect(call('POST',f"/api/short-stays/simulated/bookings/{h['id']}/cancel",{},owner),409)
print('PASS test checkout authorization, order reuse, signature, captured amount, concurrent callbacks and owner visibility')
db=os.getenv('TEST_DB')
if db:
    assert db.startswith('rentmove_') and all(c.isalnum() or c=='_' for c in db)
    late=hold(guest,20,22);late_order=expect(order(late,guest),200)
    subprocess.run(['docker','exec','rentmove-db-1','psql','-U','rentmove','-d',db,'-c',f"update short_stay_bookings set hold_expires_at=now()-interval '1 minute' where id={int(late['id'])}"],check=True,stdout=subprocess.DEVNULL)
    replacement=hold(other,20,22)
    result=expect(verify(late,late_order,guest),200)
    assert result['status']=='LATE_CAPTURE',result
    for token in (guest,owner):
        visible=expect(call('GET','/api/sandbox/razorpay/short-stays/bookings',token=token),200)
        match=[b for b in visible if b['id']==late['id']]
        assert match and match[0]['status']=='NOT CONFIRMED' and 'receipt' in match[0]['notice'],visible
    assert expect(call('POST','/api/short-stays/holds',{'propertyId':p['id'],'checkIn':day(20),'checkOut':day(22),'expectedNightlyRate':1000,'requestKey':str(uuid.uuid4()),'acceptCancellationTerms':True},other),409)
    print('PASS late capture recorded and shown to both parties for reconciliation without overlapping booking')
else: print('SKIP late capture: set TEST_DB to the isolated database used by the API')
print('Labelled records remain. The fake provider is not Razorpay and cannot validate real provider behavior.')
