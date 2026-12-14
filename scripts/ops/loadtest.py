#!/usr/bin/env python3
"""Small HTTP load test (standard library only).

Run it against YOUR deployed staging URL, from a machine other than the server:
    python3 scripts/ops/loadtest.py https://staging.example.com --users 50 --seconds 60

It hits public read endpoints only (home page, search, health) and never logs in or writes data.
Only test a system you own. Exit code 1 if the error rate or p95 breaches the limits.
"""
import argparse
import itertools
import statistics
import sys
import threading
import time
import urllib.error
import urllib.request

PATHS = ["/", "/api/properties?page=0", "/api/properties?type=PLOT&page=0", "/insights/health"]


def percentile(sorted_values, p):
    if not sorted_values:
        return float("nan")
    k = min(len(sorted_values) - 1, max(0, int(round(p / 100 * len(sorted_values) + 0.5)) - 1))
    return sorted_values[k]


def worker(base, deadline, results, lock, counter):
    while time.monotonic() < deadline:
        path = PATHS[next(counter) % len(PATHS)]
        start = time.monotonic()
        try:
            with urllib.request.urlopen(base + path, timeout=15) as r:
                r.read()
                status = r.status
        except urllib.error.HTTPError as e:
            status = e.code
        except Exception:
            status = 0
        elapsed = (time.monotonic() - start) * 1000
        with lock:
            results.append((path, status, elapsed))


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("base_url")
    ap.add_argument("--users", type=int, default=20)
    ap.add_argument("--seconds", type=int, default=30)
    ap.add_argument("--max-error-pct", type=float, default=1.0)
    ap.add_argument("--max-p95-ms", type=float, default=1500.0)
    a = ap.parse_args(argv)
    base = a.base_url.rstrip("/")
    results, lock, counter = [], threading.Lock(), itertools.count()
    deadline = time.monotonic() + a.seconds
    threads = [threading.Thread(target=worker, args=(base, deadline, results, lock, counter)) for _ in range(a.users)]
    t0 = time.monotonic()
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    wall = time.monotonic() - t0
    if not results:
        print("no requests completed")
        return 1
    print(f"{len(results)} requests in {wall:.1f}s = {len(results) / wall:.1f} req/s with {a.users} users")
    worst_p95, bad = 0.0, 0
    for path in PATHS:
        rows = [r for r in results if r[0] == path]
        if not rows:
            continue
        lat = sorted(r[2] for r in rows)
        errs = sum(1 for r in rows if not 200 <= r[1] < 300)
        bad += errs
        p95 = percentile(lat, 95)
        worst_p95 = max(worst_p95, p95)
        print(f"{path:36} n={len(rows):5} err={errs:4} p50={statistics.median(lat):7.0f}ms p95={p95:7.0f}ms p99={percentile(lat, 99):7.0f}ms")
    err_pct = 100 * bad / len(results)
    ok = err_pct <= a.max_error_pct and worst_p95 <= a.max_p95_ms
    print(f"error rate {err_pct:.2f}% (limit {a.max_error_pct}%), worst p95 {worst_p95:.0f}ms (limit {a.max_p95_ms:.0f}ms): {'PASS' if ok else 'FAIL'}")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
