# Backend requirements audit

Audit date: 2026-11-04 (Asia/Hebron). Starting commit `27b26e5`, branch
`feature/palestinian-localities-data`. Initial working tree/staging area clean;
no merge in progress. Java 25 LTS / Spring Boot 4.1.2 / PostgreSQL / Maven wrapper.
No frontend work, deployment, commit, push, bulk import or development database
write is authorized by this milestone.

## Initial audit (before implementation)

The table records the starting state, not a claim that planned work is finished.
The baseline disposable PostgreSQL test run was started after inspection of
`scripts/test-local.ps1`; its server ownership checks were retained.

| Professor requirement | Existing implementation | Problem/gap and classification | Planned engineering improvement | Verification method |
|---|---|---|---|---|
| User contributions | `EditRequestService`, authenticated EDITOR/ADMIN CREATE/UPDATE village drafts | PARTIALLY IMPLEMENTED: no sourced population/history/landmark/alias proposals | Extend the same request/review lifecycle with typed fact proposals | HTTP submit/read/review/profile tests |
| Trustworthy verification | Bean validation, current-role checks, no self-review, rejection reason | NEEDS IMPROVEMENT: no evidence contract or fact consistency policy | Explicit evidence, duplicate, conflict and review policy | Negative tests and `VERIFICATION_POLICY.md` |
| Exactly-once publication | Request `FOR UPDATE`, unique review, village snapshot hash, transactional review | PARTIALLY IMPLEMENTED: existing identity workflow protected, new facts absent | Reuse locks/transaction, add fact baseline checks and publication snapshots | Concurrent approve/approve and approve/reject, rollback tests |
| Stable locality identity | `villages.id`; names not globally unique; V9 metadata/external identifiers | PARTIALLY IMPLEMENTED: model sound, contribution categories absent | Require exact locality ID for facts; preserve aliases/IDs and historical districts | Homonym/alias/correction tests; FK tests |
| Relational storage | V1-V9: 19 application tables; sources, names, population, history, landmarks, agriculture, facilities | NEEDS IMPROVEMENT: published facts relational, proposals only village JSON | Typed proposal tables and publication audit with evidence FKs | Fresh Flyway + upgrade compatibility + schema catalog tests |
| Search contract | Normalized Arabic/English/alias substring, literal LIKE escaping, filters and stable pagination | PARTIALLY IMPLEMENTED: unbounded input length, no deliberate matching modes, indexing mismatch | Document and test explicit semantics; measure useful index changes | Search tests and disposable benchmark plans |
| Internal REST workflow | Controllers, DTOs, service transactions, safe errors, public profiles | PARTIALLY IMPLEMENTED: identity flow covered, typed fact/evidence/history missing | Extend existing API with typed submission and auditable detail | End-to-end MockMvc and real PostgreSQL |
| External API integration | Curated JSON importer and optional Python research; no Java runtime adapter | MISSING: no end-to-end adapter failure/provenance contract | Fixed-host Wikidata evidence adapter; never publish automatically | Deterministic mock upstream tests; separate live-access note |
| Architecture justification | Package-oriented layered monolith, JPA reads plus JDBC transaction services | MISSING: no decision/trade-off record | Evolutionary modular monolith, selective external port/adapter | Actual dependency/transaction review and ADRs |
| API/system documentation | Existing API/data/import documentation | PARTIALLY IMPLEMENTED: missing milestone contracts and diagrams | Update API; add architecture, policy, search and accurate ERD | Compare docs with controllers/migrations and schema catalog |
| Performance | Bounded search, source entity graphs, indexes; no reproducible milestone benchmark | MISSING: no current baseline/after evidence | Isolated synthetic benchmark, read/write latency and EXPLAIN | Owned disposable PostgreSQL only; report measured limits |
| Security | DB session hashes, HttpOnly SameSite=Strict cookie `/api`, HTTPS Secure, cookie mutation header/origin checks | PARTIALLY IMPLEMENTED pending rerun: no fact endpoints yet | Preserve auth, enforce same roles/object ownership on additions | Existing cookie/CSRF suite plus negative fact tests |
| Locality expansion safety | V9 separate metadata avoids changing village hash; explicit reviewed-SHA importer | IMPLEMENTED at code inspection; current tests pending | Preserve importer and V1-V9 byte-for-byte, no data expansion | Existing import tests; Git diff migration checks |
| Local DB isolation | Test runner creates owned UUID cluster, verifies data_directory before migrations | IMPLEMENTED at code inspection; current run pending | Reuse isolation for tests/benchmarks | Actual runner reports, no `.env` connection |

## Inspected implementation

Controllers/DTOs/services/repositories under `auth`, `review`, `village`,
`village.details`, `village.map`, `locality`, `statistics`, `common`; all V1-V9
migrations; existing Java integration/unit tests; local runners; API, model,
source and import documentation. `.env` was inspected only for redacted key
names and loopback database identity: localhost:5432 / qaryati_test_db. Its
credentials were not printed, copied or used. The developer database is distinct
from every test cluster even though both use that historical database name.

## Implementation outcome

Final safe run on 2026-11-04: **163 tests, 0 failures, 0 errors, 0 skipped;
BUILD SUCCESS**. Baseline before implementation: **111/0/0/0**. The 52 added
tests are 16 contribution workflow, 4 contribution concurrency, 15 external
adapter, 5 external API/workflow, 8 search and 4 schema/upgrade tests.

Command: `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1`.
Final local log: `target/backend-verification-final.log`; authoritative per-suite
XML: `target/locality-build/surefire-reports/TEST-*.xml`. These ignored artifacts
are retained locally. Browser automation was not run for this backend milestone;
the zero skipped count refers to the complete Java suite, not browser tests.

| Requirement | Final classification | Verified outcome |
|---|---|---|
| Sourced contributions and human verification | IMPLEMENTED AND VERIFIED | Existing queue handles 4 typed fact categories, exact target IDs, mandatory fact evidence, independent review, rejection, public attributed reads |
| Concurrent/transactional publication | IMPLEMENTED AND VERIFIED | Same-request approve/approve and approve/reject; different-request duplicates; competing corrections; simultaneous duplicate submission; final audit failure rollback |
| Stable identity | IMPLEMENTED AND VERIFIED within supported API scope | Homonyms stay separate, aliases do not overwrite canonical identity, corrections retain IDs, unrelated base edits preserve canonical-name provenance, V9 upgrade preserves village hashes/IDs |
| Relational integrity/provenance | IMPLEMENTED AND VERIFIED | V10 typed proposals/target FKs/evidence/audit; real PostgreSQL catalog matches every documented table/column/FK; V1-V9 untouched |
| Search | IMPLEMENTED AND VERIFIED | EXACT/PREFIX/CONTAINS, Arabic/English/aliases, homonyms, literal wildcards, filters, stable pages, bounded invalid inputs; V11 indexes |
| External integration | IMPLEMENTED AND VERIFIED | Fixed-host Wikidata names adapter; deterministic failure tests, API-to-reviewed-publication test, separate successful live smoke |
| Architecture/API/system/ER documentation | IMPLEMENTED AND VERIFIED | Concrete class/package diagrams, actual schema, trade-offs/ADRs and request/response/error/lifecycle contracts |
| Performance | IMPLEMENTED AND VERIFIED within measured limits | Real HTTP and EXPLAIN at 1k/10k synthetic localities; preserved baseline/after JSON, 50 measured population publications, no speculative substring speedup |
| Authentication/authorization/CSRF | IMPLEMENTED AND VERIFIED | Existing cookie/session behavior and negative tests pass; uniform safe error fields added with compatibility alias |
| Import/local DB/Git scope safety | IMPLEMENTED AND VERIFIED | No import, developer DB write, Neon, frontend edit, deployment, commit, push or staging; owned test/benchmark clusters stopped |

The first expanded run exposed two fixture-source leaks and an old metadata test
that lacked a schema filter. Cleanup was corrected and the assertion scoped to
`public`; no production assertion was disabled. A subsequent run reached the
PostgreSQL connection ceiling because many cached test contexts each retained a
default pool. Shared test properties now bound each pool to 4 connections/1 idle,
enough for genuine competing transactions. The final complete rerun passed all
163 tests. No tests were skipped or disabled to obtain success.

## Deliberate limits / remaining work

* The existing browser form has no typed fact/evidence fields. Use the documented
  API workflow; legacy uncited village proposals remain submittable but require
  review evidence before approval. No visual redesign was made.
* Village CREATE still creates the existing current/unclassified base identity
  with a required governorate. Creating a new historical identity/classification
  through the contribution API is not implemented; the explicit reviewed importer
  supports those records. Existing historical identities retain their correct
  district/null governorate and support contributions. No invented governorate is
  assigned automatically.
* Agriculture/facilities remain relational sourced reads without new contribution
  handlers. External integration is intentionally name evidence, not population
  truth or automatic matching/publication.
* Human source assessment is required. Legacy seeds/imports are not retroactively
  labeled human-reviewed. Audit is application-retained, not tamper-proof against
  privileged database access. JSON snapshots are qualified audit copies; the
  polymorphic result pointer is not a cross-table FK.
* Full profile collections and leading-wildcard substring search remain potential
  growth bottlenecks. Measurements cover small sequential local runs up to 10k
  synthetic identities, not production throughput, million-row load or provider
  availability. See `PERFORMANCE.md` for reproducible conditions and raw plans.
* No OpenAPI/Swagger dependency was added. The maintained API contract is
  `docs/API.md`, including all central request/response/error examples.
