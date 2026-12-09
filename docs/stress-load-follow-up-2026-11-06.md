# Local stress/load follow-up — 6 November 2026

## Scope

This was a heavier **read-load** follow-up to `stress-test-2026-11-06.md`. The client and Spring Boot API ran on the same Apple M5 laptop (10 logical CPUs, 16 GiB RAM); the isolated API on port 8083 used the separate `rentmove_stress_20261106103954` database. PostgreSQL's container and host resources were shared with the main local app. The dataset contained 80 synthetic users, 1,000 listings with 3,000 image URL references, 406 agreements and 308 invoices. No real users, Razorpay, payment actions, external notifications, browser rendering, or image uploads were exercised. Tenant dashboard GETs can invoke invoice generation; any such writes were confined to the isolated database.

This is a closed-loop test: a fixed number of client workers each wait for a response before submitting another request, using a new local HTTP connection for every call. It is not an arrival-rate test and it does not represent independent remote clients. The client, API and database shared machine resources.

Each stage selected five read operations approximately equally: browse all listings, date-filtered search, property detail, a tenant inbox and a tenant dashboard. The client timeout was 20 seconds. Traffic was stopped early if observed server/network failures exceeded 5%; later bursts were skipped if the preceding stage exceeded that threshold or p95 reached 10 seconds. A hard stop at the saturation point was not reached.

## Results

| Workload | Concurrent workers | Requests | Throughput | p50 | p95 | p99 | HTTP errors |
|---|---:|---:|---:|---:|---:|---:|---:|
| 60-second sustained mixed reads | 60 | 2,343 | 38.1 req/s | 1,656 ms | 2,172 ms | 2,578 ms | 0 |
| Short mixed-read burst | 120 | 240 | 35.3 req/s | 2,885 ms | 4,225 ms | 4,945 ms | 0 |
| Short mixed-read burst | 200 | 300 | 38.0 req/s | 4,457 ms | 6,766 ms | 7,465 ms | 0 |

The 60-second run lasted 61.47 seconds including in-flight requests and produced 2,343 HTTP 200 responses. Each operation accounted for 468–469 completed calls. At 200 workers, each operation had 60 calls; per-operation p95 ranged from approximately 4.0 seconds for property detail to 7.2 seconds for inbox. Per-operation burst samples are small.

The stress API process was sampled roughly every two seconds, with a sampled peak RSS of 470.5 MiB and sampled peak CPU of 83.8% under macOS `ps` reporting. These are API-process samples only, not full-machine peaks or PostgreSQL container metrics. The post-test isolated database check found zero overlapping active agreement pairs. No `ERROR`, out-of-memory, detected-deadlock or connection-pool timeout text was found in the stress API log.

## Interpretation and limits

The service continued returning HTTP 200, but user-visible latency rose sharply while throughput stayed around 35–38 requests/second in these particular local, balanced read workloads. The test did **not** find an error-rate breaking point; the practical issue observed is increasing queueing/latency. Do not generalize the measured throughput to production or a different traffic mix.

The unpaginated browse/search endpoints and eager loading are plausible bottlenecks, especially given the approximately 711 KB browse response measured in the prior test. Profiling, query counts, database-pool metrics and an arrival-rate load test are needed to establish the dominant cause. Avoid treating the prior test's 7,395-request sustained result as comparable: its completed workload was heavily biased toward cheap reads.

This follow-up did not retest or fix the previously observed utility-payment, commission-settlement and subscription duplicate-record races. See `stress-test-2026-11-06.md`; those remain critical production blockers.
