# Backend performance evidence

## Village detail section pagination — 7 December 2026

Paginated village detail sections now apply `LIMIT` and `OFFSET` in PostgreSQL
before DTO mapping. The endpoint contract and ordering remain the same. The
benchmark uses the repository's verified, disposable loopback PostgreSQL runner;
it makes 5 warmups and 20 measured HTTP requests for a history page of 5 rows
from a synthetic 20-row history section. No production database is involved.

| Synthetic localities | Before p50 / p95 (ms) | After p50 / p95 (ms) | Median SQL statements | Response bytes |
| ---: | ---: | ---: | ---: | ---: |
| 1,000 | 9.91 / 12.48 | 10.77 / 12.98 | 2 / 2 | 986 / 986 |
| 10,000 | 8.71 / 10.47 | 7.25 / 8.29 | 2 / 2 | 986 / 986 |

The 10,000-locality sample was about 17% lower at p50 and 21% lower at p95;
the 1,000-locality sample was slightly slower after the change. These timings
are small-sample HTTP measurements and do not establish a general latency win.
The deterministic reduction is in database rows returned and DTOs mapped for
this page: 20 to 5 (75%). The query count and JSON response size are unchanged.
The benchmark asserts that every measured request still returns exactly five
items. Raw runs are in `target/performance-profile-before.json` and
`target/performance-profile-after.json`.

## Academic assessment · 26 November 2026

Baseline application `38fac7e` and the assessment implementation ran with the same benchmark driver, migrations, fixtures, compiler, JVM and PostgreSQL configuration on one Windows 11 machine (Intel i7-12700H, 20 logical CPUs, about 15.6 GiB RAM, Temurin Java 25.0.5, PostgreSQL 18.1, k6 2.4.0). Both used separate disposable PostgreSQL clusters and loopback HTTP. Each fixture phase adds 1,000 or 10,000 synthetic localities to the migration data and analyzes the tables. The later mixed phase includes Arabic names, aliases, null names and region/classification filters. Sequential HTTP measurements use five warmups and 20 samples per operation. The load scenario ramps to 50 VUs over four seconds, holds for 15 seconds, ramps down over three seconds, and checks result counts for exact, prefix, substring and broad sorted pages.

## Change under test

The baseline used canonical `OR` plus alias `IN`. In the final implementation, exact and prefix matches and longer substrings use three independently planned candidate ID branches combined by `UNION`. The outer query retains the same criteria, sort, metadata and pagination. The all-`UNION` trial raised the 10,000-row broad page p95 from 24.15 to 164.17 ms, so the final implementation retains the original predicate for short substrings. The 12 normalized non-space character cutoff is a heuristic. Broad results can still make counts and sorting expensive. [Search design](SEARCH_DESIGN.md) · [ADR-004](architecture/ADR-004-trigram-search-indexing.md)

### Sequential HTTP

| Synthetic records | Workload | Before p50 / p95 (ms) | Final p50 / p95 (ms) |
| ---: | --- | ---: | ---: |
| 1,000 | Selective substring | 15.69 / 24.81 | 12.29 / 19.17 |
| 1,000 | Exact canonical | 17.98 / 23.28 | 10.47 / 13.83 |
| 1,000 | Broad page with count | 14.77 / 22.04 | 17.37 / 27.64 |
| 10,000 | Selective substring | 32.84 / 35.52 | 7.47 / 13.85 |
| 10,000 | Exact canonical | 30.86 / 34.24 | 5.36 / 6.81 |
| 10,000 | Prefix | 33.46 / 41.65 | 5.58 / 7.58 |
| 10,000 | Exact English alias | 32.63 / 36.03 | 2.25 / 2.58 |
| 10,000 | Broad page with count | 19.72 / 24.15 | 24.65 / 29.28 |
| 10,000 | Mixed Arabic substring | 99.12 / 112.03 | 65.85 / 73.51 |
| 10,000 | Mixed broad page with count | 126.40 / 154.87 | 103.53 / 125.37 |
| 10,000 | Mixed descending with null English names | 228.56 / 290.51 | 178.65 / 221.28 |

### Actual HTTP SQL, `EXPLAIN (ANALYZE, BUFFERS)`

The benchmark captures the bound SQL issued by Hibernate and explains it on the same fixture. This is a database plan measurement. The HTTP table includes the application and loopback client.

| Recorded SQL statement | Before (ms) | Final (ms) | Observed plan |
| --- | ---: | ---: | --- |
| Selective substring, 1,000 | 8.753 | 6.857 | Final planner chose small-table scans on the three branches. |
| Selective substring, 10,000 | 34.101 | 3.883 | Final planner used a bitmap index scan on each of the three trigram indexes. |
| Broad count, 10,000 | 14.694 | 23.789 | Both plans used a sequential scan of canonical rows. |
| Mixed Arabic substring, 10,000 | 113.799 | 66.029 | Final plan used a canonical Arabic scan and trigram bitmap scans for English and aliases. |

### k6 search workload

| Synthetic records | Variant | HTTP requests | Requests/s | HTTP p50 / p95 (ms) | HTTP errors |
| ---: | --- | ---: | ---: | ---: | ---: |
| 1,000 | Before | 4,452 | 200.79 | 7.01 / 16.92 | 0 |
| 1,000 | Final | 4,433 | 199.25 | 4.78 / 24.96 | 0 |
| 10,000 | Before | 2,003 | 89.82 | 270.08 / 439.49 | 0 |
| 10,000 | Final | 2,624 | 116.76 | 109.04 / 438.28 | 0 |

The 10,000-record load run increased throughput by about 30%. The tail stayed nearly the same and the 1,000-record tail rose. Broad exact counts remain a cost. The short runs are local evidence with small sample windows, and there was no repeated load series for confidence intervals. The current comparison measures workload and query-shape effects with V19 present in both runs. It cannot establish the standalone effect of introducing V19 or capacity under remote traffic. Previous milestone files in `docs/performance/` remain historical records. The reported earlier headline speedups are excluded from this assessment.

## Final quality pass

The search implementation from `283dd60` was measured twice on fresh isolated PostgreSQL clusters, using the same Java, PostgreSQL and k6 versions, fixture sizes and ramp. The driver now captures the exact broad k6 URL, including governorate, descending English-name sort and offset. Tagged k6 metrics report each workload separately. k6 verified totals and page lengths for all four operations. Every threshold passed in both runs.

| Records | Sequential HTTP workload | Pre-optimization p50 / p95 (ms) | Final assessment p50 / p95 (ms) | Repeat 1 p50 / p95 (ms) | Repeat 2 p50 / p95 (ms) |
| ---: | --- | ---: | ---: | ---: | ---: |
| 1,000 | Selective substring | 15.69 / 24.81 | 12.29 / 19.17 | 32.25 / 64.08 | 15.82 / 25.02 |
| 1,000 | Broad page and count | 14.77 / 22.04 | 17.37 / 27.64 | 27.37 / 46.08 | 18.60 / 32.52 |
| 1,000 | Broad sorted k6 URL | — | — | 41.04 / 48.19 | 19.91 / 22.50 |
| 10,000 | Selective substring | 32.84 / 35.52 | 7.47 / 13.85 | 8.17 / 11.22 | 7.72 / 11.93 |
| 10,000 | Broad page and count | 19.72 / 24.15 | 24.65 / 29.28 | 37.31 / 45.62 | 28.13 / 34.79 |
| 10,000 | Broad sorted k6 URL | — | — | 128.58 / 160.57 | 152.16 / 216.56 |

| Records | k6 workload | Repeat 1 p50 / p95 (ms) | Repeat 2 p50 / p95 (ms) |
| ---: | --- | ---: | ---: |
| 1,000 | Overall | 10.65 / 81.67 | 2.88 / 14.92 |
| 1,000 | Selective substring | 6.63 / 45.20 | 2.08 / 4.26 |
| 1,000 | Broad sorted page | 34.29 / 138.10 | 12.10 / 19.05 |
| 10,000 | Overall | 42.31 / 300.63 | 91.85 / 387.40 |
| 10,000 | Selective substring | 19.77 / 155.26 | 59.48 / 186.06 |
| 10,000 | Broad sorted page | 225.56 / 381.59 | 308.05 / 486.96 |

Throughput across the two repeats was 185.99 and 204.15 requests/s at 1,000 rows, and 141.96 and 125.46 at 10,000 rows. The 1,000-row overall p95 moved above and below the original 16.92 ms on the same application code. That variability prevents attributing the earlier k6 increase to the query change. The 10,000-row selective p95 stayed below the original 35.52 ms in sequential tests. Broad sequential p95 stayed above the original readings across these samples even though the short-term SQL predicate was retained. Dedicated-host repeats would be needed to isolate a small change in broad latency from machine variation.

For the 10,000-row broad sorted URL, PostgreSQL matched all 10,000 synthetic localities. It used a sequential scan for the page and another for the exact count, including canonical and region normalization. The page used top-N heapsort (87 kB). The alias GIN scan returned zero rows in this fixture. The page and count execution times were 83.07 and 64.92 ms in repeat 1 and 60.78 and 60.38 ms in repeat 2. These are individual `EXPLAIN (ANALYZE, BUFFERS)` executions. k6 mixes these expensive requests with selective requests on the same application and database.

The project keeps the exact total, stable ordering, locality deduplication and existing query paths. The earlier unconditional UNION regressed broad queries. This pass adds regression coverage for the same filtered pages, alias deduplication and totals on both paths. A future proposal to share the page and count scan would need matched evidence for empty pages, narrow terms and query planning under load.

## Reproduce in a disposable database

Use Java 25, PostgreSQL 18 and k6 on Windows. From the project root, run the same driver against the baseline in a separate matching checkout and then against the assessment version. For the baseline, copy only `scripts/benchmark/BackendBenchmark.java` and `k6/academic-search.js` from the assessment into that checkout to use the same instrumentation and load. Keep the baseline application code and migrations at `38fac7e`. Use the same host, Java, PostgreSQL and k6 versions, and complete one run before starting the other.

```powershell
$env:QARYATI_BENCHMARK_K6 = (Get-Command k6.exe).Source
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\benchmark-local.ps1 -Label academic-before
# In the assessment workspace with the same environment
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\benchmark-local.ps1 -Label academic-final
```

The runner checks the process and database directory it created. The optional k6 runner targets this application's ephemeral loopback port. The raw outputs are `target/performance-academic-before.json`, `target/performance-academic-final.json`, and `target/k6-academic-{before,final}-{1000,10000}.json`. Omit `QARYATI_BENCHMARK_K6` for the sequential and SQL measurements alone. See [benchmark driver](../scripts/benchmark/BackendBenchmark.java) and [load scenario](../k6/academic-search.js).

For the final quality repeat on the current implementation, use `-Label quality-baseline-1` and then `-Label quality-baseline-2`. The reports are `target/performance-quality-baseline-{1,2}.json` and `target/k6-quality-baseline-{1,2}-{1000,10000}.json`.


---

## Historical measurements

The sections below describe earlier revisions and environments. Use the assessment tables above for the current implementation.

## Qais backend audit: 2026-11-06

Current raw evidence: [qais-2026-11-06.json](performance/qais-2026-11-06.json),
recorded at 18:00:54 +02:00 on Qais's computer. The report retains HTTP timings,
SQL counts, actual prepared SQL and bindings, `EXPLAIN (ANALYZE, BUFFERS)` plans,
verified fixture result counts and index inventory. This is a new measurement of
the current implementation, not a before/after speedup claim.

Environment: Windows 11, Intel i7-12700H (14 cores / 20 logical processors),
Temurin 25.0.5, Maven Wrapper 3.10.0, Spring Boot 4.1.2 and PostgreSQL 18.6.
The owned, disposable loopback cluster uses UTF-8 / locale C. No tests ran in
parallel with the benchmark; ordinary desktop background activity was not disabled.
Five warmups precede 20 sequential timed HTTP requests per workload. p50 is the
11th sorted sample and p95 the 19th. Startup, fixture changes, ANALYZE and plan
capture are excluded from timed samples. No development database or live upstream
API is used. Historical measurements below used different runtime versions and
must not be treated as a controlled comparison with this run.

### Representative fixtures and HTTP results

The existing common phases use 1,000 then 10,000 synthetic identities, an English
alias and metadata per identity, followed by 100 Arabic aliases and 10,000 Arabic
canonical names. Five Flyway seed identities and two contribution-test targets
remain separate: the final database contains 10,007 localities. The added final
phase models uneven and missing data across the 10,000 synthetic identities:

* 6,000 Nablus, 2,000 Bethlehem and 2,000 null governorates;
* 1,000 null English names, 100 homonyms with identical Arabic canonical names;
* 2,000 CURRENT towns, 6,000 CURRENT villages, 1,500 DEPOPULATED villages and
  500 without metadata (UNKNOWN);
* 10,300 aliases: 10,000 English alternatives, 100 Arabic alternatives, plus
  FORMER and TRANSLITERATION rows sharing one Arabic name across 100 identities.

These are synthetic search distributions, not a claim about real-world locality
counts or demographics. The final phase checks each API's expected total before
timing: exact 1, prefix 10, selective contains 1, broad 10,000, filtered prefix 3,
shared alias 100 and absent name 0. Matching multiple aliases never increases
the identity count.

All rows below use 10,000 synthetic identities. The English rows precede the
mixed phase; the remaining rows use the mixed Arabic/English data. Times are ms.

| HTTP workload | p50 | p95 | Median SQL statements |
|---|---:|---:|---:|
| English canonical EXACT | 30.56 | 36.02 | 1 |
| English alternative name EXACT | 25.79 | 32.50 | 1 |
| Mixed Arabic canonical EXACT | 23.38 | 29.26 | 1 |
| Mixed Arabic PREFIX | 21.64 | 27.61 | 1 |
| Mixed Arabic selective CONTAINS | 248.88 | 296.12 | 1 |
| Mixed broad CONTAINS, page 5 + count | 268.66 | 282.28 | 2 |
| Mixed PREFIX + governorate/type/status | 19.21 | 25.86 | 1 |
| Shared Arabic alias EXACT, page 1 + count | 32.33 | 41.94 | 2 |
| Absent EXACT term | 22.07 | 36.01 | 1 |
| Mixed broad CONTAINS, English DESC, page 5 + count | 416.86 | 470.51 | 2 |

The absent-name run includes a 289.83 ms maximum even though p95 is 36.01 ms;
the raw report preserves this outlier. Twenty samples do not characterize rare
tail latency. No blanket latency reduction is claimed.

### Actual API SQL plans and index decision

The added `actual-api-mixed-*` records replay the actual Hibernate SQL and bound
values captured from an untimed request for each workload. `-1` is the content
statement; `-2`, when present, is its total-count statement. Plans are separate
executions after HTTP timing; their sum is not an HTTP measurement or a replay
of a cached server-side generic plan. Both statements and buffers are retained.

| Mixed workload | Content execution ms | Count execution ms | Top-level shared buffer hits, content / count |
|---|---:|---:|---:|
| Arabic EXACT | 0.239 | — | 18 / — |
| Arabic PREFIX | 1.581 | — | 101 / — |
| Arabic selective CONTAINS | 247.929 | — | 457 / — |
| Broad CONTAINS page | 37.082 | 147.475 | 498 / 619 |
| Filtered PREFIX | 0.679 | — | 65 / — |
| Shared alias EXACT page | 5.875 | 3.191 | 797 / 212 |
| Absent EXACT | 0.160 | — | 7 / — |
| Broad CONTAINS with English DESC | 178.733 | 139.742 | 675 / 619 |

Exact/prefix candidate plans use the existing `idx_search_normalized_ar`,
`idx_search_normalized_en` and `idx_search_normalized_alias`, then load identities
and optional metadata. The shared-alias case uses a bitmap index scan for 200
matching alias rows but returns/counts only 100 identities. The selective
substring plan scans/filter-evaluates names and aliases. An ordering index scan
is not an indexed substring match. Broad counts and non-default sorting remain
material costs even with a 20-row response.

No application query, index, extension or migration was changed for performance.
Existing anchored-name indexes demonstrably serve precise lookups. A simplified
substring UNION probe was **82.907 ms vs 98.704 ms** for the compatibility probe
at 10,000 rows, but **14.040 ms vs 11.848 ms** at 1,000. Those are single plan
probes on the earlier English fixture phase, without the full API projection,
metadata/filter/count workloads or repeated HTTP samples. They do not establish
a consistent end-to-end improvement, so this rewrite was not adopted. No
trigram index was evaluated; its storage, write cost and comparative latency
remain unmeasured. The measured Arabic substring/descending paths remain an
explicit limitation and a target for a separate controlled optimization exercise.

The method follows PostgreSQL's [EXPLAIN guidance](https://www.postgresql.org/docs/18/sql-explain.html):
ANALYZE executes the query and adds instrumentation overhead, so SQL execution
and HTTP percentiles are reported separately. Reproduce using the owned-cluster
runner, with Java 25 and PostgreSQL tools available:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\benchmark-local.ps1 -Label qais-current
```

Browser prerequisites remain in [README.md](../README.md). The benchmark's added
final mutations affect only its synthetic records in its owned cluster. Each
runner verifies the actual server data directory and stops only its own process.

## Prior community milestone: 2026-11-05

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

## Backend refactoring, benchmark validation, and k6 load test results (2026-11-27)

After finishing the baseline work above, we audited the backend for query and locking bottlenecks and fixed the main hot paths across search, profiles, maps, auth sessions, quality checks, and conflict scanning. We then validated all changes on Windows 11 with Java 25 and an isolated PostgreSQL 17.6 cluster using both `scripts/benchmark-local.ps1` (10,000 synthetic localities plus mixed Arabic and English aliases) and `scripts/run-k6.ps1` (`read-heavy` up to 50 virtual users and `write-heavy` up to 25 virtual users against 1,005 localities).

### Summary of backend optimizations

1. **Profile query consolidation (`VillageProfileQueryRepository`):** `VillageProfileService.getProfile()` previously ran six redundant `requireVillage()` existence lookups alongside separate joins and lazy JPA `Source` loads. Moving those reads into `VillageProfileQueryRepository` loads the village row, revision hash, `locality_metadata`, `village_location_sources`, and `locality_sources` in one query, removes the six duplicate village lookups (`ReadPerformanceAndDomainTests` verifies `existsById` is never called during `getProfile()`), and fetches all sub collections with direct SQL joins.
2. **Search `UNION`, hybrid escaping, and `V20` indexes (`VillageSearchRepository`, `VillageSpecifications`, `V20`):** Name discovery in `VillageService` resolves candidate IDs through a 3 way SQL `UNION` across canonical Arabic, English, and alias names (`EXACT` uses equality on `qaryati_search_normalize`, `PREFIX` keeps `ESCAPE '!'` so PostgreSQL preserves custom `text_pattern_ops` B-tree scans on `idx_search_normalized_*`, and `CONTAINS` uses default backslash `LIKE` matching so `pg_trgm` GIN indexes `idx_villages_name_*_trgm` can accelerate selective substring matches). When we tested removing `ESCAPE '!'` from `PREFIX`, `search-prefix` jumped from `4.65 ms` to `39.24 ms` p50 because generic/trigram plans scanned shared synthetic prefixes, so keeping `ESCAPE '!'` on `PREFIX` made prefix lookups over 8x faster. `V20` also adds `idx_villages_region_key` and `idx_locality_district_key` on `qaryati_region_key(...)`.
3. **Per-village conflict scanning (`ConflictDetectionService`):** Previously, every approved contribution acquired a global PostgreSQL advisory lock (`hashtextextended('qaryati-conflict-scan', 0)`) and evaluated the conflict CTE three times without filtering by `village_id` inside each union branch. We switched approvals to a per-village advisory lock (`hashtextextended('qaryati-conflict-scan:' || ?, 0)`), pushed `WHERE village_id = ?` inside the `village_population`, `village_history_events`, and `village_landmarks` branches, and combined detection, upsert, and obsolescence into one writable CTE pass plus one `OPEN` count query. Parallel approvals across distinct villages are verified in `ConflictConcurrencyAndIntegrationTests`.
4. **Nearby coordinates, provenance, and quality queries:** `VillageMapService.getNearbyVillages()` filters `v.longitude BETWEEN ? AND ?` on non-antimeridian boxes so `idx_locality_coordinates` can narrow candidates before computing `distance_km` once in SQL. `SourceProvenanceService.load()` consolidates 9 separate `count(*)` table scans into one scalar-subquery row, and `AdminDashboardService.quality()` computes overview counts and the filtered page total in one CTE pass.
5. **Bounded read, session, and Wikidata caching:** We added a bounded 60 second TTL read cache (`statisticsOverview`, `villageProfiles`, `mapDefault`, `villagesList`) with `AFTER_COMMIT` event eviction, a 30 second TTL session lookup cache in `SessionService` with immediate invalidation on role or status changes, and lock-free `ConcurrentHashMap` reads plus optional singleflight coalescing in `CachingLocalityEvidencePort`.

### Verified BackendBenchmark measurements (`target/performance-v20-final.json`, 2026-11-27)

Run conditions: local PostgreSQL 17.6, Java 25, Windows 11, 12 processors, 5 warmups and 20 sequential loopback HTTP/1.1 samples per operation, ending with 10,000 synthetic localities and mixed Arabic and English names.

| Workload | p50 (ms) | p95 (ms) | SQL statements median | Observed behavior and query plan notes |
|---|---:|---:|---:|---|
| `search-exact` | 3.88 | 4.58 | 2 | `0.037 ms` DB candidate execution via `idx_search_normalized_ar`, `idx_search_normalized_en`, `idx_search_normalized_alias` |
| `search-prefix` | 4.65 | 5.32 | 2 | Uses `text_pattern_ops` B-tree range scan with `ESCAPE '!'` |
| `search-filtered-prefix` | 4.77 | 5.65 | 2 | Prefix candidate resolution plus governorate and `localityType` filtering |
| `search-governorate-page` | 5.08 | 6.28 | 2 | Filtered region pagination using `V20` functional region key |
| `mixed-arabic-exact` | 2.07 | 2.37 | 2 | `0.041 ms` DB candidate lookup via exact `idx_search_normalized_*` index scans |
| `mixed-arabic-prefix` | 3.01 | 3.36 | 2 | `0.132 ms` DB candidate lookup using `~>=~` and `~<~` bounds on `idx_search_normalized_*` |
| `mixed-filtered-prefix` | 3.26 | 3.94 | 2 | Arabic prefix with governorate, `localityType`, and `historicalStatus` filters |
| `mixed-alias-page-count` | 3.47 | 5.05 | 3 | `0.121 ms` DB candidate lookup using `Bitmap Index Scan on idx_search_normalized_alias` |
| `mixed-arabic-contains` | 46.39 | 48.37 | 2 | `name_en` uses `Bitmap Index Scan on idx_villages_name_en_trgm` (`0.514 ms`), while `name_ar` and `village_names` use `Seq Scan` on repeated synthetic Arabic prefixes (`42.14 ms` DB) |
| `mixed-broad-page-count` | 116.29 | 119.38 | 3 | Exceeds candidate ID threshold (> 2,000 matches) and falls back to JPA Specification (`41.79 ms` count query) |
| `profile-20-population-20-events-20-landmarks` | 1.22 | 1.37 | 0 | Served from warmed 60 second TTL profile read cache |
| `pending-review-page` | 3.06 | 3.99 | 2 | Indexed pending moderation page query |
| `submit-population-contribution` | 5.33 | 7.10 | 8 | Auth check, duplicate check, source resolution, insert, and audit write |
| `approve-population-contribution` | 8.16 | 13.23 | 17 | Transactional publication plus per-village writable CTE conflict detection |

### Verified k6 load test measurements (2026-11-27)

Run conditions: local Spring Boot backend connected to an isolated PostgreSQL 17.6 cluster seeded with the 5 Flyway base localities plus 1,000 synthetic localities and metadata (`ANALYZE` run prior to load), with `RATE_LIMIT_ENABLED=false` so single-IP loopback virtual users were not throttled by the per-IP rate limiter.

1. **`k6/read-heavy.js` (ramping up to 50 VUs over 50s, 50% substring search, 25% profile, 15% sorted directory page, 10% map):**
   * Total requests: `5,487` (`109.21 req/sec`), `0.00%` failures (`0 / 5,487`), `100.00%` checks passed (`8,273 / 8,273`), `100.00%` correlation headers present (`4,155 / 4,155`).
   * Overall `http_req_duration`: avg `3.14 ms`, median `3.36 ms`, p90 `5.72 ms`, p95 `7.04 ms`, max `179.04 ms` (thresholds: avg `< 200 ms`, p95 `< 500 ms`).
   * Endpoint latencies: `search_duration` avg `4.65 ms`, median `4.10 ms`, p95 `7.88 ms` (threshold `< 400 ms`); `profile_duration` avg `0.86 ms`, median `0.60 ms`, p95 `2.17 ms`; `map_duration` avg `0.80 ms`, median `0.61 ms`, p95 `2.14 ms`.
2. **`k6/write-heavy.js` (ramping up to 25 VUs over 50s, register, login, auth/me, `ADD_FACT` submit, and `mine` poll):**
   * Total requests: `7,140` (`142.74 req/sec`, `1,428` complete iterations), `0.00%` failures (`0 / 7,140`), `100.00%` checks passed (`9,996 / 9,996`), `100.00%` auth success (`1,428 / 1,428`), `100.00%` proposal success (`1,428 / 1,428`).
   * Overall `http_req_duration`: avg `25.99 ms`, median `2.30 ms`, p90 `65.62 ms`, p95 `67.88 ms`, max `257.93 ms` (thresholds: avg `< 300 ms`, p95 `< 800 ms`).
   * Endpoint latencies: `login_duration` avg `62.64 ms`, p95 `69.84 ms` (dominated by BCrypt password hashing as expected); `proposal_duration` avg `2.44 ms`, median `2.24 ms`, p95 `3.64 ms` (threshold `< 600 ms`).


## Geographic filtering benchmark, 2026-11-28

Two disposable PostgreSQL 18.1 runs used the same synthetic fixture and loopback HTTP workload, five warmups and 20 timed requests per operation. One third of the fixture was assigned to each supported geographic region. Figures are p50/p95 in milliseconds. CPU contention varied between runs, so the same-run SQL comparison is the stronger evidence for the change.

| Rows | Endpoint | Initial geographic implementation | Explicit region first |
| ---: | --- | ---: | ---: |
| 1,000 | Broad search with region | 25.80 / 28.65 | 20.24 / 30.29 |
| 1,000 | Filtered map, 200 results | 16.67 / 19.66 | 7.23 / 9.44 |
| 1,000 | Coverage aggregate | 7.95 / 11.98 | 3.75 / 4.32 |
| 10,000 | Broad search with region | 240.59 / 261.15 | 84.34 / 92.08 |
| 10,000 | Filtered map, 200 results | 159.31 / 179.80 | 14.43 / 17.16 |
| 10,000 | Coverage aggregate | 72.06 / 79.54 | 5.73 / 8.21 |

In the optimized run, `EXPLAIN (ANALYZE, BUFFERS)` measured the same region count at 4.247 vs 0.728 ms for 1,000 rows, and 32.387 vs 4.561 ms for 10,000. Resolving the explicit column in SQL `COALESCE` before calling the legacy resolver avoids executing the fallback for every classified row. The 10,000-row unfiltered broad-search control was 56.07 / 64.45 ms in that run. No new index was needed for the measured workload. These figures describe fixtures with explicit regions; legacy rows still use the fallback. The map remains bounded and clustered. Peak process memory and bulk import throughput were not measured in this run.

`k6/academic-search.js` exercised the existing concurrent search mix. The optimized run reported p50/p95 of 5.97/25.92 ms (4,435 requests) at 1,000 rows and 5.20/196.38 ms (3,834 requests) at 10,000 rows, with zero request failures. The earlier run measured 2.52/12.54 and 5.35/196.63 ms. Those scenarios do not include the new region filter and do not demonstrate an improvement for the existing search mix. Full evidence is generated locally as `target/performance-geography-optimized.json` and `target/k6-geography-optimized-*.json`.

```powershell
$env:QARYATI_BENCHMARK_K6 = (Get-Command k6).Source
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\benchmark-local.ps1 -Label geography-optimized
```

## Locality photographs and profiles

Photograph derivatives are served as static same-origin JPEGs. Browse surfaces batch cover metadata (up to 30 IDs) and load the small thumbnail instead of the display image. Profile galleries fetch only their own locality metadata and defer additional images. In the 103-record reviewed release, 330-pixel variants totaled 3,204,084 bytes versus 21,209,392 bytes for the display variants (85% smaller in aggregate).

On the local development application, ten sequential requests per endpoint after two warm-ups measured p50/p95 at 3.81/6.23 ms for the Haris profile, 2.27/3.05 ms for its photo metadata, and 3.03/3.73 ms for a six-ID cover metadata call. Responses were 8,242, 632 and 3,786 bytes. These are local observations with the application cache enabled, without simulated public traffic or a comparable pre-change timing.
