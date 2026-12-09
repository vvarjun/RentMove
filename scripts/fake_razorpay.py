import json, threading
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler

ORDERS = {}
PAYMENTS = {}

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args): pass
    def send(self, obj, code=200):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def body(self):
        if self.headers.get('Transfer-Encoding', '').lower() == 'chunked':
            chunks = b''
            while True:
                size = int(self.rfile.readline().strip().split(b';')[0], 16)
                if size == 0:
                    self.rfile.readline()
                    break
                chunks += self.rfile.read(size)
                self.rfile.readline()
            return json.loads(chunks or b'{}')
        n = int(self.headers.get('Content-Length', 0))
        return json.loads(self.rfile.read(n) or b'{}')
    def do_POST(self):
        b = self.body()
        print('POST', self.path, 'BODY', b, 'CL', self.headers.get('Content-Length'), flush=True)
        if self.path == '/v1/orders':
            oid = 'order_fake' + str(len(ORDERS) + 1)
            amount = int(b['amount'])
            ORDERS[oid] = amount
            pid = 'pay_fake' + str(len(PAYMENTS) + 1)
            PAYMENTS[pid] = {'id': pid, 'order_id': oid, 'amount': amount,
                             'currency': b.get('currency', 'INR'), 'status': 'captured'}
            return self.send({'id': oid, 'amount': amount, 'currency': 'INR', 'status': 'created'})
        if self.path.startswith('/v1/payments/') and self.path.endswith('/refund'):
            pid = self.path.split('/')[3]
            return self.send({'id': 'rfnd_fake' + str(len(PAYMENTS)), 'status': 'processed',
                              'amount': int(b['amount']), 'payment_id': pid})
        return self.send({'error': 'not found'}, 404)
    def do_GET(self):
        parts = self.path.split('?')[0].split('/')
        if len(parts) == 4 and parts[1] == 'v1' and parts[2] == 'payments':
            return self.send(PAYMENTS.get(parts[3], {'error': 'not found'}), 200 if parts[3] in PAYMENTS else 404)
        if len(parts) == 5 and parts[2] == 'orders' and parts[4] == 'payments':
            oid = parts[3]
            return self.send({'items': [p for p in PAYMENTS.values() if p['order_id'] == oid]})
        return self.send({'error': 'not found'}, 404)

if __name__ == '__main__':
    ThreadingHTTPServer(('127.0.0.1', 9099), Handler).serve_forever()
