# Local stress test — 6 November 2026

## Scope and environment

Tested a separate backend on port 8083 against `rentmove_stress_20261106103954`, a separate database in the existing local PostgreSQL container. The main RentMove database was not targeted. The database server and machine resources were shared with the local app. Host: Apple M5, 10 logical CPUs, 16 GiB RAM; Docker reports approximately 5.8 GiB available to its container. Tests used Python threads and HTTP on the same machine, with fresh connections, not remote clients or browser load. No Razorpay calls, real money, or external notifications were made.

Final test dataset: 80 synthetic accounts, 1,000 listings, 3,000 image URL references, 406 agreements, 308 invoices, 61 enquiries, and 160 message replies. Images were URLs only; no image upload, processing or CDN was load-tested.

## Mixed read bursts

Before booking writes, mixed workloads included browse-all, date-filtered search, listing detail, tenant dashboard, inbox and conversation reads. At 1,000 listings:

| Concurrent client workers | Requests | Combined p50 | Combined p95 | Status |
|---:|---:|---:|---:|---|
| 1 | 30 | 10 ms | 393 ms | 30 × 200 |
| 10 | 120 | 17 ms | 936 ms | 120 × 200 |
| 30 | 180 | 510 ms | 1,084 ms | 180 × 200 |
| 60 | 180 | 1,051 ms | 1,581 ms | 180 × 200 |

At 60 workers, per-operation p95 was approximately 1,641 ms for browse-all and 1,430 ms for date-filtered search. The browse-all response averaged 710,938 bytes and returned the entire catalogue. These are short bursts and the per-operation samples are small; results are not production capacity estimates.

A separate 30-second run completed 7,395 mixed reads without HTTP or network errors. Its request distribution was **not balanced**: because each worker waited for its previous request, cheap operations completed much more often than browse-all (155 of 7,395). Its aggregate throughput is therefore not comparable to the balanced bursts and should not be interpreted as capacity.

For reference, at 160 listings, a 60-worker, 240-request mixed burst had combined p95 of 461 ms and no errors; its workload mix differed slightly from the 1,000-listing test. Search/data-volume sensitivity warrants profiling, not a claim of a precise scaling curve.

## Write and correctness checks

- 300 direct stay requests on distinct listings at 30 workers: 300 × 201; p95 69 ms.
- 300 owner approvals on distinct listings at 30 workers: 300 × 200; p95 106 ms.
- 30 overlapping requests, then 30 concurrent approvals for one property: 1 × 200, 29 × 409. The database contained **zero overlapping active agreement pairs** after the tests.
- Eight concurrent non-overlapping approvals on one property: 8 × 200. Eight competing holds: 1 × 201, 7 × 409.
- 100 concurrent message replies: 100 × 201, and 100 unique replies retrieved.
- 50 simulated partial payments on different rent invoices: 50 × 200. Two concurrent attempts to pay the remaining balance on one invoice: 1 × 200, 1 × 400.

Write rates above are very short local bursts, not a sustained financial or production throughput benchmark.

## Failures requiring attention

1. **Utility bill payment race — critical.** Twenty simultaneous simulated payment requests for the same bill returned 6 × 200 and 14 × 400; six successful payment rows were recorded for one bill. The test is isolated and no funds moved. `BillingService.payBill` currently loads the bill without a pessimistic lock and then records payment. Implement atomic state transition/locking and durable idempotency, with concurrency regression tests before real payments.
2. **Commission settlement race — critical.** Twenty simultaneous mock settlement requests for the same pending commission returned 10 × 200 and 10 × 400, producing ten successful commission payment rows. Settlement must be atomic and idempotent.
3. **Subscription purchase is not idempotent.** After one mock subscription purchase, 12 concurrent repeat calls returned 12 × 200 and created 12 additional successful subscription payment rows (13 total). The service resets the subscription period rather than protecting retries with a purchase idempotency key. Establish explicit renewal semantics and ensure retries cannot be charged or recorded twice.
4. **Catalogue/search becomes expensive.** Search is unpaginated, loads eager relationships and performs date/term filtering partly in application memory. Move filters and pagination into the database, use targeted projections and indexes, then repeat the test at increasing dataset sizes.

These are test findings, not fixes. Real provider webhooks, callback replay, out-of-order events, refunds, multi-instance operation, network loss, TLS, image uploads, production auth, slow clients, long-running soak tests and legal-signature workflows were not tested.
