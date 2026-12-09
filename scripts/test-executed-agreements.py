#!/usr/bin/env python3
"""Isolated integration check; creates records. --fake-s3 is an unauthenticated in-memory test stub only."""
import concurrent.futures
import datetime
import http.server
import json
import os
import sys
import time
import urllib.error
import urllib.request
import uuid

if "--fake-s3" in sys.argv:
    class FakeS3(http.server.BaseHTTPRequestHandler):
        objects = {}
        def do_PUT(self):
            raw = self.rfile.read(int(self.headers['Content-Length']))
            if 'aws-chunked' in self.headers.get('Content-Encoding', ''):
                decoded = bytearray(); offset = 0
                while True:
                    end = raw.index(b'\r\n', offset)
                    size = int(raw[offset:end].split(b';', 1)[0], 16)
                    if size == 0: break
                    offset = end + 2; decoded.extend(raw[offset:offset+size]); offset += size + 2
                raw = bytes(decoded)
            self.objects[self.path.split('?')[0]] = raw
            self.send_response(200); self.send_header('ETag', '"test"'); self.end_headers()
        def do_GET(self):
            data = self.objects.get(self.path.split('?')[0])
            if data is None:
                self.send_error(404); return
            self.send_response(200); self.send_header('Content-Length', str(len(data))); self.end_headers(); self.wfile.write(data)
        def log_message(self, *args): pass
    http.server.ThreadingHTTPServer(('127.0.0.1', 9098), FakeS3).serve_forever()
    sys.exit()

BASE = os.getenv('BASE', 'http://localhost:8087')
stamp = str(time.time_ns())
today = datetime.date.today()
def day(n): return str(today + datetime.timedelta(days=n))
def request(method, path, token=None, data=None, content_type='application/json'):
    headers = {'Content-Type': content_type}
    if token: headers['Authorization'] = 'Bearer ' + token
    if isinstance(data, dict): data = json.dumps(data).encode()
    try:
        with urllib.request.urlopen(urllib.request.Request(BASE+path, data=data, headers=headers, method=method), timeout=30) as r:
            raw = r.read(); return r.status, json.loads(raw) if 'json' in r.headers.get('Content-Type','') and raw else raw
    except urllib.error.HTTPError as e:
        raw = e.read(); return e.code, raw.decode(errors='replace')
def expect(result, code):
    assert result[0] == code, (code, result)
    return result[1]
def register(role, suffix):
    return expect(request('POST','/api/auth/register',data={'name':suffix,'email':f'doc.{suffix}.{stamp}@test.local','password':'password123','role':role}),200)['token']
owner, tenant, other = register('OWNER','owner'), register('USER','tenant'), register('USER','other')
listing = expect(request('POST','/api/properties',owner,{'title':'Agreement test '+stamp,'description':'Test','city':'Kochi','category':'RENT','propertyType':'HOUSE','price':10000,'stayType':'LONG_TERM','securityDeposit':10000,'availableFrom':day(0),'availableUntil':day(90),'imageUrls':[]}),201)
agreement = expect(request('POST','/api/agreements/requests',tenant,{'propertyId':listing['id'],'startDate':day(10),'endDate':day(30),'termType':'LONG_TERM','acceptOwnerTerms':True,'expectedRent':10000,'expectedDeposit':10000,'expectedConditions':''}),201)
aid = agreement['id']; url = f'/api/agreements/{aid}/executed-document'
expect(request('POST',f'/api/agreements/{aid}/approve',owner,{}),409)
expect(request('GET',url,other),403)
pdf = expect(request('GET',f'/api/agreements/{aid}/draft.pdf',owner),200)
def upload():
    boundary = 'test'+uuid.uuid4().hex
    body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="test.pdf"\r\nContent-Type: application/pdf\r\n\r\n').encode()+pdf+f'\r\n--{boundary}--\r\n'.encode()
    return expect(request('POST',url,owner,body,'multipart/form-data; boundary='+boundary),200)
def confirm(token, doc): return request('POST',url+'/confirm',token,{'documentId':doc['id'],'sha256':doc['sha256']})
first = upload()
expect(confirm(owner,first),200)
expect(confirm(other,first),403)
second = upload()
assert second['id'] != first['id'] and second['ownerConfirmedAt'] is None
expect(confirm(tenant,first),409)
assert expect(request('GET',url+'/file',tenant),200) == pdf
with concurrent.futures.ThreadPoolExecutor(2) as pool:
    results = list(pool.map(lambda token: confirm(token,second), [owner,tenant]))
assert [r[0] for r in results] == [200,200], results
assert expect(request('GET',f'/api/agreements/{aid}',owner),200)['status'] == 'ACTIVE'
print('PASS private document authorization, replacement, stale confirmation, both-party concurrent confirmation and activation')
next_agreement = expect(request('POST','/api/agreements/requests',tenant,{'propertyId':listing['id'],'startDate':day(40),'endDate':day(50),'termType':'LONG_TERM','acceptOwnerTerms':True,'expectedRent':10000,'expectedDeposit':10000,'expectedConditions':''}),201)
aid = next_agreement['id']; url = f'/api/agreements/{aid}/executed-document'
pdf = expect(request('GET',f'/api/agreements/{aid}/draft.pdf',owner),200)
doc = upload(); expect(confirm(owner,doc),200)
expect(request('POST',f"/api/properties/{listing['id']}/calendar/blocks",owner,{'startDate':day(40),'endDate':day(50)}),201)
expect(confirm(tenant,doc),409)
assert expect(request('GET',f'/api/agreements/{aid}',owner),200)['status'] == 'PENDING_OWNER'
assert expect(request('GET',url,owner),200)['tenantConfirmedAt'] is None
print('PASS availability conflict prevents activation and rolls back final confirmation')
print('Test data remains in the configured isolated database; fake S3 is not production storage.')
