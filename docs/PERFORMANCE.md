# Backend performance evidence

## Current community milestone: 2026-11-05

Raw measurements, SQL, bound values, actual plans and index inventory:
[community-before.json](performance/community-before.json) and
[community-after.json](performance/community-after.json). The baseline was the clean
`8db5c8b` application on `feature/abdallah-qasim`; the after run uses this milestone.
Both use Java 25.0.4.1, Spring Boot 4.1.2, PostgreSQL 18.1, Windows 11, 20 logical
processors, owned loopback clusters, five warmups and 20 sequential timed HTTP
samples per workload. No developer database, live Wikidata request or deployment
was involved. Timings are milliseconds; p50/p95 use the definitions below.

The common phases have 1,000 then 10,000 synthetic localities, English fixture
strings in both canonical-name columns, one alias and metadata row per locality,
plus five seeds and the contribution targets described below. Common before/after
requests have the same fixtures and semantics. Separate final phases add 100
Arabic aliases, then replace the 10,000 synthetic Arabic canonical values with
Arabic fixture names; these later workloads have no historical before measurement.
They prevent English fixture timings from being presented as Arabic scan timings.

| Synthetic rows | HTTP operation | Before p50 / p95 | Final after p50 / p95 | SQL calls |
|---:|---|---:|---:|---:|
| 1,000 | Selective CONTAINS | 23.27 / 27.74 | 24.56 / 38.24 | 1 |
| 1,000 | EXACT canonical name | 10.04 / 16.28 | 9.79 / 16.48 | 1 |
| 10,000 | Selective CONTAINS | 58.15 / 62.45 | 82.75 / 87.00 | 1 |
| 10,000 | Broad CONTAINS page | 44.23 / 51.45 | 44.90 / 47.87 | 2 |
| 10,000 | EXACT canonical name | 7.35 / 14.29 | 5.67 / 8.79 | 1 |
| 10,000 | PREFIX canonical name | 5.89 / 7.57 | 6.13 / 12.73 | 1 |
| 10,000 | Profile with 60 sourced facts | 15.07 / 19.75 | 15.13 / 30.79 | 12 |
| 10,000 | Pending review page | 5.26 / 8.88 | 4.12 / 5.17 | 3 |
| 10,000 | Submit sourced population | 10.28 / 15.49 | 7.38 / 12.08 | 9 |
| 10,000 | Approve sourced population | 12.76 / 38.13 | 9.33 / 16.46 | 15 |
| 10,000 | English alternative name, EXACT | — | 6.35 / 9.32 | 1 |
| 10,000 | PREFIX + governorate + type | — | 6.07 / 7.32 | 1 |
| 10,000 | Governorate-only page | — | 41.12 / 48.80 | 2 |
| 10,000 | Descending broad page | — | 86.08 / 91.24 | 2 |
| 10,000 | Identity candidates | — | 4.30 / 5.92 | 2 |
| 10,000 | Arabic alternative name, EXACT | — | 5.17 / 5.57 | 1 |
| 10,000 | Arabic canonical name, EXACT | — | 5.70 / 6.08 | 1 |
| 10,000 | Arabic canonical name, CONTAINS | — | 102.13 / 107.93 | 1 |
| 10,000 | Arabic broad CONTAINS page | — | 98.42 / 106.99 | 2 |

These small local runs vary with JIT, caching and background machine load. Earlier
after-run selective-CONTAINS p95 was 47.79 ms; the final retained run is 87.00 ms.
The table deliberately reports the final run, including slower paths, and makes
no blanket speedup or capacity claim. Added Unicode processing increases scan
work; an ASCII branch avoids unnecessary Unicode/Arabic processing while keeping
the same normalization output. Broad counts and offset pages remain linear costs.

### Actual PostgreSQL plans and index decision

`BackendBenchmark` captures the actual Hibernate prepared SQL and bindings from
anonymous API search requests, outside timed samples, then runs
`EXPLAIN (ANALYZE, BUFFERS)` on those statements. The raw operations
`actual-api-exact-1` and `actual-api-contains-1` are actual API SQL, rather than
only simplified candidate queries. Additional representative queries cover count,
alias, prefix, filters and Arabic names. Normal planner settings are used.

| 10,000-row statement | Actual execution | Evidence |
|---|---:|---|
| Actual API EXACT, full SQL + metadata | 0.143 ms | Three normalized-name indexes, locality PK and metadata PK; 14 shared buffer hits |
| Actual API CONTAINS, full SQL + metadata | 51.398 ms | Ordered village scan with filter plus alias sequential scan; 377 shared buffer hits |
| Exact English canonical lookup | 0.026 ms | `idx_search_normalized_en` |
| Exact Arabic canonical lookup, Arabic phase | 0.029 ms | `idx_search_normalized_ar` |
| Exact Arabic alias | 0.027 ms | `idx_search_normalized_alias` |
| PREFIX + governorate/type | 0.158 ms | Narrow indexed name candidate set, metadata lookup |
| Broad count | 36.476 ms | Sequential scan; a limited result page does not make a total count free |

V12 changes normalization and rebuilds the three existing V11 expression indexes.
This is required for correct existing keys, not a new performance index. Exact
lookup plans already narrow effectively; no new index or extension was justified
or added for this milestone. A candidate UNION rewrite of substring lookup took
59.227 ms versus 40.787 ms for the correlated compatibility SQL in the same final
probe, so it was not adopted. Leading-wildcard search still cannot be narrowed by
these B-tree name indexes; an ordered Index Scan must not be mistaken for an
indexed substring lookup. Trigram/materialized-search work needs its own measured
write/storage/traffic trade-off before adoption. Arabic scan latency remains an
explicit limit, not hidden by quoting only exact-search results.

Reproduce the current run with Java 25 on PATH:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\benchmark-local.ps1 -Label community-current
```

Both runners independently verify ownership and stop their own disposable clusters.
The benchmark's final Arabic phase modifies synthetic rows only, after comparable
English phases, and never modifies developer data. The historical evidence below
is retained with its original versions and date.

## Historical milestone: 2026-11-04

Measured locally on 2026-11-04 (Asia/Hebron). These are reproducible engineering
measurements, not a production capacity guarantee. All fixtures were created in
new disposable PostgreSQL clusters; the development database and `.env` were not
used. Raw results and actual plans are preserved in
[baseline.json](performance/baseline.json) and [after.json](performance/after.json).

## Environment and method

* Windows 11, Intel Core i7-12700H (14 cores / 20 logical processors).
* Java Temurin 21.0.12.1, Spring Boot 4.1.1, PostgreSQL 18.1.
* Same computer, loopback PostgreSQL/HTTP, PostgreSQL UTF-8 locale C, default server settings.
* Baseline used the original compiled `27b26e5` application with V1–V9 before
  search/schema changes. After used the milestone application with V1–V11.
* 1,000 then 10,000 deterministic synthetic locality rows, one alias and one
  metadata row each, plus the five migration seeds. Every tenth synthetic row
  receives one pending review fixture (about 100 / 1,000 pending rows).
* One profile has 20 population observations, 20 history events, 20 landmarks,
  an alias and a source reference. Names and URLs explicitly identify synthetic
  benchmark facts. No imported real-world data is represented by these fixtures.
* Actual Spring Boot HTTP requests use JDK HttpClient, authentication where
  applicable, five warmups then 20 sequential timed samples per operation/volume.
  Startup, fixture generation, `ANALYZE`, and connection setup are excluded.
* p50 is the upper middle sorted sample; p95 is the nearest-rank 19th of 20.
  These small sequential runs do not estimate heavy concurrent-load percentiles.
* After-run SQL counts use a benchmark-only DataSource proxy counting
  `prepareStatement` / `createStatement` calls, including JPA, direct JDBC and
  authentication. Counts exclude connection commit/rollback. No monitoring
  dependency or proxy was added to the application.

Submission/review measurements additionally create a separate synthetic locality
per volume and 25 sourced population contributions (five warmups, 20 samples).
Each uses its own year/source. Every review is made by a different VERIFIER from
the EDITOR. The harness checks 25 resulting publication records for each target.
These rows never enter the populated profile measurement; one additional target
row exists by the second read-volume stage.

## Reproduction

Run normal correctness verification separately:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
```

Run the current benchmark (compiles the application, runs migrations on its own
new cluster, starts a loopback HTTP server on an ephemeral port, then stops both):

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\benchmark-local.ps1 -Label current
```

The report is `target/performance-current.json`. `-PostgresBin` supports a different
PostgreSQL installation. A strict label allowlist prevents output path injection.
The PowerShell script and Java harness independently verify the sentinel, owned
data directory and actual PostgreSQL `SHOW data_directory` before starting the
application. No database is dropped; ignored cluster logs are retained.

The original baseline command was:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\benchmark-local.ps1 -Label baseline -UseExistingClasses
```

At that point `target/locality-build/classes` held the verified original V9
application. `-UseExistingClasses` intentionally avoids compilation and must only
be used with a known compiled revision. Reproducing that historical baseline
requires compiling `27b26e5` in a separate checkout and copying the benchmark
scripts there; it does not mean running today's sources with a baseline label.
The after command used the same option with the newly compiled milestone classes,
label `measured`. Full verification was not disabled to produce benchmark results.

## HTTP results

Times are milliseconds. The unchanged default substring paths are comparable
before/after. EXACT/PREFIX and typed fact writes are new capabilities, so they
have no historical HTTP baseline and no percentage improvement is asserted.

| Synthetic localities | Operation | Baseline p50 / p95 | After p50 / p95 | After SQL calls | Result bytes |
| ---: | --- | ---: | ---: | ---: | ---: |
| 1,000 | Selective CONTAINS (`fixture-000042`) | 12.24 / 14.01 | 12.38 / 15.66 | 1 | 291 |
| 10,000 | Selective CONTAINS | 41.91 / 50.25 | 41.24 / 47.41 | 1 | 291 |
| 1,000 | Broad CONTAINS, page 5, size 20 | 12.88 / 15.66 | 11.01 / 15.71 | 2 | 4,590 |
| 10,000 | Broad CONTAINS, page 5, size 20 | 32.37 / 34.24 | 27.79 / 29.53 | 2 | 4,592 |
| 1,000 | EXACT full canonical name | Not available | 7.83 / 9.80 | 1 | 291 |
| 10,000 | EXACT full canonical name | Not available | 3.64 / 5.00 | 1 | 291 |
| 1,000 | PREFIX, ten matching names | Not available | 8.30 / 13.07 | 1 | 2,317 |
| 10,000 | PREFIX, ten matching names | Not available | 4.20 / 5.05 | 1 | 2,317 |
| 1,000 | Profile, 60 attributed facts | 14.38 / 27.06 | 13.29 / 17.34 | 12 | 13,287 |
| 10,000 | Profile, 60 attributed facts | 10.11 / 17.51 | 7.87 / 9.69 | 12 | 13,287 |
| 1,000 | Pending review page, size 20 | 3.81 / 6.27 | 3.46 / 5.59 | 2 | 6,883 |
| 10,000 | Pending review page, size 20 | 3.17 / 4.47 | 3.17 / 5.33 | 2 | 6,883 |
| 1,000 | Submit sourced population contribution | Not available | 5.21 / 6.90 | 9 | 29 |
| 10,000 | Submit sourced population contribution | Not available | 4.66 / 6.13 | 9 | 30 |
| 1,000 | Approve and publish population contribution | Not available | 5.66 / 7.75 | 15 | 406 |
| 10,000 | Approve and publish population contribution | Not available | 5.00 / 7.58 | 15 | 407 |

JIT warmup and shared-machine noise explain why some second-volume operations are
faster. We did not optimize profile/pending code based on these timing differences
and do not claim their apparent changes as an improvement. Pending DTOs gained
category/source metadata, so their byte size changed from the 6,170-byte baseline.

Selective search needs one SQL statement when the short first page lets Spring
Data infer the total. A full/broad page also performs a count query: two statements,
not a repeated count per result. Profile SQL remains 12 statements for 60 facts;
the source entity graphs batch each collection rather than fetching one source per
fact. The profile response still grows with the number of facts for one locality.

## Measured index decision and query plans

Before optimization, the exact normalized English lookup could not use V9's
`qaryati_normalize` index because search uses a different expression. The harness
ran the **identical** SQL before and after V11:

```sql
SELECT id FROM villages
WHERE qaryati_search_normalize(name_en) = 'synthetic benchmark fixture-000042';
```

| Dataset | Baseline actual plan / time / shared buffers | After actual plan / time / shared buffers |
| --- | --- | --- |
| 1,000 synthetic rows | Sequential Scan / 1.325 ms / 18 hits | `idx_search_normalized_en` Index Scan / 0.019 ms / 3 hits |
| 10,000 synthetic rows | Sequential Scan / 11.540 ms / 173 hits | `idx_search_normalized_en` Index Scan / 0.016 ms / 3 hits |

Abbreviated actual 10,000-row plan (full SQL/plan is in the JSON):

```text
Before: Seq Scan on villages
        Rows Removed by Filter: 10004
        Buffers: shared hit=173
        Execution Time: 11.540 ms

After:  Index Scan using idx_search_normalized_en on villages
        Index Searches: 1
        Buffers: shared hit=3
        Execution Time: 0.016 ms
```

V11 adds three non-unique B-tree `text_pattern_ops` expression indexes on
`qaryati_search_normalize(name_ar/name_en/name)`. The new anchored HQL path unions
Arabic, English and alternative-name candidate IDs, allowing the three indexes
to serve exact/prefix matches before retrieving the locality. The measured
10,000-row complete exact candidate plan uses all three indexes, then the
locality primary key; see the `exact-all-name-candidates` raw plan. This is the
targeted, measured optimization. The additional indexes consume disk and add
maintenance work when names are published/imported.

We also compared a candidate UNION rewrite for default leading-wildcard substring
search. At 10,000 rows the baseline OR/alias predicate took 39.736 ms and the
candidate UNION took 35.646 ms, with neither able to narrow name scans using a
B-tree. That marginal result did not justify replacing the compatibility query.
No performance claim is made for unchanged CONTAINS search. Its scan complexity
remains approximately linear in names, while bounded pages cap result transfer.

## Integration latency and concurrency

The external integration agent measured one successful read-only live Wikidata
adapter fetch for `Q5252508` on this date: 1,106 ms including HttpClient creation,
TLS, response reading and mapping (revision `2527258022`, two names). This is a
single smoke observation, not a percentile or before/after comparison. Live
network time varies and normal tests use the loopback mocked HTTP server. See
[EXTERNAL_API_INTEGRATION.md](EXTERNAL_API_INTEGRATION.md) for failure handling,
timeouts and deterministic tests.

Concurrency correctness is tested separately from this sequential latency
benchmark: the integration suite races same-request approvals, approval/rejection
and competing corrections, asserting single review/publication and stale-baseline
conflicts. The publication transaction locks the request and exact locality/fact
rows. Serializing writes to one locality favors consistency; different localities
do not share a global contribution lock. This benchmark makes no throughput claim
for many editors or verifiers acting concurrently.

## Remaining limits

No load generator, CPU isolation, cold-cache run, allocation profiler, large-volume
fact-history profile or million-row dataset was used. Query plans are one actual
execution per case after warmup, so microsecond results are not statistical
capacity estimates. Names in these fixtures are ASCII synthetic strings; Arabic
normalization correctness is verified by the integration tests rather than by a
representative Arabic corpus performance test. Larger real-world datasets should
be measured before considering trigram indexes, keyset pagination, collection
paging or caching. No speculative infrastructure was added.
