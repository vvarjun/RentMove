#!/usr/bin/env python3
"""Test long/short browsing against an isolated API. Creates labelled data; deletes nothing."""
import datetime
import json
import os
import time
import uuid
import urllib.parse
import urllib.request

base=os.getenv('BASE','http://localhost:8087')
stamp=str(time.time_ns())
city='StayType'+stamp
today=datetime.date.today()
def day(n): return str(today+datetime.timedelta(days=n))
def request(method,path,body=None,token=None):
    headers={'Content-Type':'application/json'}
    if token: headers['Authorization']='Bearer '+token
    data=json.dumps(body).encode() if body is not None else None
    with urllib.request.urlopen(urllib.request.Request(base+path,data=data,headers=headers,method=method),timeout=30) as r:
        return r.status,json.load(r),r.headers
def expect(result,status):
    assert result[0]==status,result
    return result[1]
owner=expect(request('POST','/api/auth/register',{'name':'Stay type test','email':f'staytype.{stamp}@test.local','password':'password123','role':'OWNER'}),200)['token']
def listing(label,stay,available_from,available_until):
    return expect(request('POST','/api/properties',{'title':label,'description':'Test only','city':city,'category':'RENT',
        'propertyType':'HOUSE','price':10000,'nightlyRate':1000,'stayType':stay,'availableFrom':available_from,'availableUntil':available_until,'imageUrls':[]},owner),201)
long=listing('Long','LONG_TERM',day(0),day(40))
both=listing('Both','BOTH',day(10),day(40))
short=listing('Short','SHORT_TERM',day(0),day(40))
unknown=listing('Unknown','LONG_TERM',None,None)
expired=listing('Past','LONG_TERM',day(-20),day(-1))
for start,end in [(0,3),(4,6)]:
    expect(request('POST',f"/api/properties/{long['id']}/calendar/blocks",{'startDate':day(start),'endDate':day(end)},owner),201)
def search(stay,page=0):
    query=urllib.parse.urlencode({'city':city,'stayType':stay,'size':1,'page':page})
    return request('GET','/api/properties?'+query)
first=search('LONG_TERM',0);second=search('LONG_TERM',1)
assert first[2]['X-Has-More']=='true' and second[2]['X-Has-More']=='false'
results=first[1]+second[1]
assert {p['id'] for p in results}=={long['id'],both['id']},results
dates={p['id']:p['nextAvailableDate'] for p in results}
assert dates[long['id']]==day(7) and dates[both['id']]==day(10),dates
short_ids={p['id'] for page in range(2) for p in search('SHORT_TERM',page)[1]}
assert short_ids=={short['id'],both['id']},short_ids
print('PASS date-free stay filters, chained blocked days, next start dates, unknown/expired windows and pagination')
email=f'staytype.tenant.{stamp}@test.local'
tenant=expect(request('POST','/api/auth/register',{'name':'Tenant','email':email,'password':'password123','role':'USER'}),200)['token']
hold=expect(request('POST','/api/short-stays/holds',{'propertyId':both['id'],'checkIn':day(10),'checkOut':day(12),
    'expectedNightlyRate':1000,'requestKey':str(uuid.uuid4()),'acceptCancellationTerms':True},tenant),200)
query=urllib.parse.urlencode({'city':city,'stayType':'LONG_TERM','size':100})
def all_long(): return expect(request('GET','/api/properties?'+query),200)
assert next(p for p in all_long() if p['id']==both['id'])['nextAvailableDate']==day(13)
expect(request('DELETE',f"/api/short-stays/holds/{hold['id']}",token=tenant),200)
assert next(p for p in all_long() if p['id']==both['id'])['nextAvailableDate']==day(10)
occupied=listing('Open-ended occupied','BOTH',day(0),day(40))
agreement=expect(request('POST','/api/agreements',{'propertyId':occupied['id'],'tenantEmail':email,'rentAmount':10000,
    'startDate':day(0),'endDate':None,'termType':'SHORT_TERM'},owner),201)
expect(request('POST',f"/api/agreements/{agreement['id']}/send",{},owner),200)
expect(request('POST',f"/api/agreements/{agreement['id']}/accept",{},tenant),200)
assert occupied['id'] not in {p['id'] for p in all_long()}
print('PASS short-stay holds, cleaning buffer, release and indefinitely occupied listings')
print('Labelled test accounts and properties remain in the configured database.')
