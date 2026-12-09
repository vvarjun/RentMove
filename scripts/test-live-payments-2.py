import json, uuid, urllib.request, urllib.error, hmac, hashlib, datetime, concurrent.futures, subprocess, sys

BASE=__import__('os').environ.get('BASE', 'http://localhost:8083')
SECRET=b'fake_test_secret_1234567890'
WEBHOOK_SECRET=b'fake_webhook_secret_1234567890'

def call(method,path,body=None,token=None):
    h={'Content-Type':'application/json'}
    if token:h['Authorization']='Bearer '+token
    req=urllib.request.Request(BASE+path,data=json.dumps(body).encode() if body is not None else None,headers=h,method=method)
    try:
        with urllib.request.urlopen(req) as r:return r.status,json.loads(r.read() or b'null')
    except urllib.error.HTTPError as e:return e.code,e.read().decode()[:250]

def call_bytes(path,payload,headers):
    req=urllib.request.Request(BASE+path,data=payload,headers={'Content-Type':'application/json',**headers},method='POST')
    try:
        with urllib.request.urlopen(req) as r:return r.status,json.loads(r.read() or b'null')
    except urllib.error.HTTPError as e:return e.code,e.read().decode()[:250]

def login(email):
    c,r=call('POST','/api/auth/login',{'email':email,'password':'password123'})
    assert c==200,(c,r)
    return r['token']

def sig(data,secret):return hmac.new(secret,data.encode(),hashlib.sha256).hexdigest()

def psql(sql):
    return subprocess.run(['docker','exec','rentmove-db-1','psql','-U','rentmove','-d','rentmove_paytest','-tAc',sql],capture_output=True,text=True,check=True).stdout.strip()

def make_booking(tenant,days):
    d=datetime.date.today()+datetime.timedelta(days=days)
    c,q=call('GET',f'/api/short-stays/quote?propertyId=29&checkIn={d}&checkOut={d+datetime.timedelta(days=2)}',token=tenant)
    assert c==200,(c,q)
    c,h=call('POST','/api/short-stays/holds',{'propertyId':29,'checkIn':str(d),'checkOut':str(d+datetime.timedelta(days=2)),
      'expectedNightlyRate':q['nightlyRate'],'requestKey':str(uuid.uuid4()),'acceptCancellationTerms':True},token=tenant)
    assert c in (200,201),(c,h)
    c,o=call('POST','/api/payments/checkout/orders',{'kind':'SHORT_STAY','referenceId':h['id'],'requestKey':str(uuid.uuid4())},token=tenant)
    assert c in (200,201),(c,o)
    return h['id'],o

def main():
    tenant=login('demo.tenant@rentmove.local')
    psql("insert into app_users(name,email,password_hash,role) select 'Ops','ops@rentmove.local',password_hash,'ADMIN' from app_users where id=6 on conflict (email) do nothing")
    admin=login('ops@rentmove.local')

    # 1. 50% refund within 24 hours of 2 PM IST check-in
    b,o=make_booking(tenant,1)
    c,r=call('POST','/api/payments/checkout/verify',{'intentId':o['intentId'],'orderId':o['orderId'],
      'paymentId':'pay_fakeXX','signature':'0'*64},token=tenant)  # deliberately bad; real payment below
    import urllib.request as u
    with u.urlopen('http://127.0.0.1:9099/v1/orders/'+o['orderId']+'/payments') as res:
        pid=json.load(res)['items'][0]['id']
    c,r=call('POST','/api/payments/checkout/verify',{'intentId':o['intentId'],'orderId':o['orderId'],
      'paymentId':pid,'signature':sig(o['orderId']+'|'+pid,SECRET)},token=tenant)
    assert c==200 and r['state']=='CAPTURED',(c,r)
    c,ref=call('POST',f'/api/short-stays/{b}/cancel',{'reason':'Guest cancellation'},token=tenant)
    assert c==200 and ref['kind']=='PARTIAL' and ref['amountPaise']==round(o['amount']*0.5),(c,ref)
    print('PASS 50% refund inside 24h window')

    # 2. payment.failed webhook
    b2,o2=make_booking(tenant,20)
    event={'event':'payment.failed','payload':{'payment':{'entity':{'id':'pay_failed1','order_id':o2['orderId'],
      'amount':o2['amount'],'currency':'INR','status':'failed'}}}}
    raw=json.dumps(event,separators=(',',':')).encode()
    c,r=call_bytes('/api/webhooks/razorpay',raw,{'X-Razorpay-Signature':sig(raw.decode(),WEBHOOK_SECRET)})
    assert c==200 and r['status']=='PROCESSED',(c,r)
    state=psql(f"select state from payment_intents where id={o2['intentId']}")
    assert state=='FAILED',state
    print('PASS payment.failed webhook marks intent failed')

    # 3. operator reconciliation of an ambiguous intent
    b3,o3=make_booking(tenant,30)
    with u.urlopen('http://127.0.0.1:9099/v1/orders/'+o3['orderId']+'/payments') as res:
        pid3=json.load(res)['items'][0]['id']
    psql(f"update payment_intents set state='UNKNOWN',provider_payment_id='{pid3}' where id={o3['intentId']}")
    c,r=call('POST',f'/api/payments/admin/reconcile/{o3["intentId"]}',{},token=admin)
    assert c==200 and r['newState']=='CAPTURED',(c,r)
    c,details=call('GET','/api/payments/bookings',token=tenant)
    assert any(x['bookingId']==b3 and x['paymentState']=='CAPTURED' for x in details)
    print('PASS operator reconciliation captures unambiguous payment')

    # 4. manual owner payout
    c,pending=call('GET','/api/payments/admin/payouts',token=admin)
    assert c==200 and any(p['bookingId']==b3 for p in pending),pending
    c,r=call('POST',f'/api/payments/admin/payouts/{b3}/mark-paid',{'reference':'BANK-TEST-001'},token=admin)
    assert c==200 and r['reference']=='BANK-TEST-001',(c,r)
    assert psql(f"select payout_status from short_stay_bookings where id={b3}")=='PAID'
    print('PASS manual owner payout recorded')

    # 5. concurrent bill payments create exactly one ledger row
    with concurrent.futures.ThreadPoolExecutor(max_workers=10) as ex:
        results=list(ex.map(lambda _: call('POST','/api/bills/3/pay',{'method':'UPI'},token=tenant),range(10)))
    assert sum(1 for c,_ in results if c==200)>=1 and all(c in (200,400) for c,_ in results),results[:3]
    rows=psql("select count(*) from payments where bill_id=3 and payment_type='BILL'")
    assert rows=='1',rows
    print('PASS 10 concurrent bill payments create one ledger row')

if __name__=='__main__':
    try:
        main();print('PAYMENT CHECKS 2 COMPLETE')
    except Exception as e:
        print('FAIL',repr(e));sys.exit(1)
