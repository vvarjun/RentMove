import http.server
import importlib.util
import pathlib
import threading

SPEC = importlib.util.spec_from_file_location(
    "loadtest", pathlib.Path(__file__).resolve().parents[2] / "scripts" / "ops" / "loadtest.py")
loadtest = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(loadtest)


def serve(fail_search):
    class H(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            code = 500 if (fail_search and "/api/" in self.path) else 200
            self.send_response(code); self.end_headers(); self.wfile.write(b"ok")
        def log_message(self, *a): pass
    s = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=s.serve_forever, daemon=True).start()
    return s


def test_percentile():
    assert loadtest.percentile([1, 2, 3, 4, 100], 50) == 3
    assert loadtest.percentile([5], 99) == 5


def test_passes_against_healthy_server_and_fails_on_errors():
    s = serve(False)
    try:
        assert loadtest.main([f"http://127.0.0.1:{s.server_port}", "--users", "4", "--seconds", "1"]) == 0
    finally:
        s.shutdown()
    s = serve(True)
    try:
        assert loadtest.main([f"http://127.0.0.1:{s.server_port}", "--users", "4", "--seconds", "1"]) == 1
    finally:
        s.shutdown()
