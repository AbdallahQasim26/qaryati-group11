# Qaryati backend architecture

Updated 2026-12-07. This document describes the implementation in this
repository. See [Deliverable B System Architecture Report](deliverables/B_SYSTEM_DOCUMENTATION/SYSTEM_ARCHITECTURE_REPORT.md),
[ADR-001](architecture/ADR-001-backend-architecture.md), [ADR-002](architecture/ADR-002-information-verification.md),
[ADR-003](architecture/ADR-003-village-identity.md), [ADR-004](architecture/ADR-004-trigram-search-indexing.md),
[ADR-005](architecture/ADR-005-caching-and-rate-limiting.md),
[verification policy](VERIFICATION_POLICY.md), [API contract](API.md),
[schema](ERD.md), [search design](SEARCH_DESIGN.md) and [measurements](PERFORMANCE.md).

The Qais backend audit on 2026-11-06 retains this architecture and the fifteen
existing migrations. Its only application behavior change normalizes map
classification filters before enum validation, matching the directory contract.
It adds search regression coverage and mixed-data PostgreSQL measurements;
no dashboard feature, schema migration, search service or publication path is
introduced. See [the milestone evidence](QAIS_BACKEND_MILESTONE_AR.md).

## Purpose and actors

Qaryati stores source-attributed knowledge about Palestinian localities. The
central use case is a registered member proposing a fact about an exact existing locality,
followed by a different authorized verifier assessing evidence and publishing or
rejecting the proposal. Name similarity helps discovery; it does not prove identity
or authorize a merge. The system preserves current and historical administrative
contexts without inventing coordinates or governorates.

| Actor | Use cases and limits |
| --- | --- |
| Public visitor | Search/read identities, profiles, fact citations, maps and aggregate statistics |
| Authenticated VISITOR | Submit evidence-backed identity/fact proposals and inspect own requests; no publishing, review or role administration |
| EDITOR | Community submission rights plus compatibility with legacy uncited identity drafts; these still require evidence before approval |
| VERIFIER | Contribute with evidence; inspect pending proposals/evidence/current records and review another person's proposal |
| ADMIN | Dashboard statistics, user search/roles/activation, contribution filters, quality signals and unified audit; contribute/review subject to the same self-review prohibition |
| Local dataset operator | Explicit offline reviewed-checksum import; no public import endpoint |

The administration extension reuses `AdminService`, session authentication and
`EditRequestService`; it does not add a direct publication path. V14 adds account
activation/version fields and account-state audit while preserving all existing
records. Serialized role/account changes revalidate the current active actor,
retain an active administrator and revoke sessions atomically. All dashboard
data endpoints enforce ADMIN authorization; their public static shell contains
no account data. Read-only quality signals never merge localities or publish
unverified information. See [administration contracts and limits](ADMINISTRATION.md).

`AdminDashboardService` reads totals, recent events and daily activity from one
PostgreSQL repeatable-read snapshot. Submissions use `edit_requests.created_at`
and decisions use `edit_reviews.reviewed_at`. V17 indexes both timestamps for
bounded range scans. The database groups events by UTC date and fills quiet days
with zeroes. The browser renders the returned buckets on a shared count scale.

Account and moderation transactions write their original history tables. The
audit query combines those tables by event ID and projects the actor, target,
time and reason. Credential-reset events identify the target by user ID. Admin
list queries bind filter values and map sort fields to predefined SQL columns.
Each page count and its rows share a transaction snapshot.

Existing Admin email/password maintenance is an explicit offline DB-owner tool,
separate from first-account bootstrap. It reuses the project password policy and
encoder, targets the exact existing active Admin ID/email/version, serializes with
role administration, and commits the credential change, session revocation and
V15 private audit together. It has no HTTP endpoint, automatic migration or startup
reset. See [local maintenance](LOCAL_ADMIN_RESET_AR.md) and
[Java 25 / IDE verification](JAVA_DIAGNOSTICS.md).

## Architectural drivers and choice

The backend is an **evolutionary modular monolith**: one Spring Boot process,
one PostgreSQL database and package-oriented ownership boundaries. Controllers
delegate to services; JPA supports relational reads; explicit JDBC supports
publication locks, typed proposal persistence and aggregate SQL. The external
evidence boundary uses a focused port/adapter. These boundaries are conventions
and dependency choices, not separately compiled modules or a claim of complete
domain isolation.

This fits the critical invariant: a publication, evidence links, terminal request
state, decision and audit must commit together. Splitting them across services
would introduce distributed consistency and operational work without an identified
need. The existing working code, frontend URLs, authentication and importer are
retained. No new message broker, search service or deployment system is
required. Bounded in-process TTL caches are used for read-only Wikidata evidence (`CachingLocalityEvidencePort`), public read endpoints (`BoundedTtlCacheManager` with `AFTER_COMMIT` eviction on publication), and authentication sessions (`SessionService` 30 second cache with immediate eviction on role/status change); per-IP API quotas are enforced by `RateLimitingFilter` when enabled.

| Alternative | Assessment for this backend |
| --- | --- |
| Traditional layered architecture only | Lowest initial complexity and familiar tests, but controller/service/repository folders alone do not explain ownership of review, identity and evidence. Retain useful layers inside the package boundaries. |
| Modular monolith (chosen) | Low local operational cost, simple database transactions, recognizable domain ownership and direct integration tests. Package boundaries require review discipline because the compiler does not forbid cross-package dependencies. |
| Full hexagonal redesign | Ports improve uncertain external integrations. Wrapping every repository/domain interaction would add interfaces without current substitution needs; use the pattern selectively. |
| Microservices | Independent deployment/scaling could help a much larger organization. Today they add service authentication, network failures, duplicated contracts and distributed publication consistency; poor fit for a locally run university backend. |

## System context

```mermaid
flowchart LR
    visitor[Public visitor / API client] -->|Search and read| backend[Qaryati Spring Boot backend]
    editor[Registered community member] -->|Submit evidence-backed proposal| backend
    verifier[VERIFIER / ADMIN] -->|Inspect evidence and review| backend
    backend -->|JPA and parameterized JDBC| pg[(Local PostgreSQL)]
    backend -->|Read candidate evidence only| wikidata[Wikidata public API]
    operator[Local operator] -->|Reviewed SHA-256 and explicit apply| importer[LocalityImportCli]
    importer -->|Separate serializable import transaction| pg
```

The browser is an existing API client. Its contribution form now collects all four
typed fact categories, safe corrections and complete URL/print/existing-source
citations. The existing layout and authentication experience are retained.
The public API supplies data; review authority is always enforced on the server.

## Packages, ownership and dependencies

| Package | Actual responsibilities | Dependency rule |
| --- | --- | --- |
| `auth` | Account/password policy, DB-backed sessions, cookie/CSRF filter, role administration and audit | Supplies `ApiPrincipal`; publication rechecks current role inside its transaction |
| `village` | Stable locality identity, `NameSearch` spelling/validation rules, directory/search DTOs and repository | Never merges identities based on normalized names; directory/map share the domain helper without depending on the offline importer |
| `village.details` | Published names/population/history/landmarks/source links and complete profile | Reads published tables, not pending proposals |
| `export` | Public JSON/CSV locality export with name/governorate filters and optional published detail categories | One repeatable-read snapshot; paged identities and batched category queries; excludes proposal and account tables |
| `village.map` | Bounded map/nearby queries and coordinate citation matching | A source applies only while stored coordinates match cited coordinates |
| `review` | `EditRequestService` lifecycle/audit, `FactProposalService` typed fact persistence/conflicts and `EvidenceService` traceable citation resolution | Owns submission/review transaction; HTTP controllers delegate business decisions |
| `source` | JPA source catalog read model | Facts reference source identities; evidence assessment belongs to review |
| `integration` | `LocalityEvidencePort`, `WikidataEvidenceAdapter`, `ExternalEvidenceService` candidate mapping and `ExternalEvidenceController` | Does not write approved locality/fact tables |
| `locality` | Metadata, bounded published identity candidates and explicitly invoked offline importer | Name candidates never select/merge a target; import CLI is not a startup hook or HTTP mutation route |
| `statistics` | Aggregate public read models | Uses independent aggregates to avoid multiplying joined fact counts |
| `common` | `ApiErrorHandler` exception mapping and `SecurityErrors` filter responses | Does not expose SQL/stack traces/credentials; security responses retain the compatibility `error` alias |

The code deliberately shares PostgreSQL transaction management between JDBC and
JPA. Avoid a review-to-controller dependency, calling an external HTTP provider
while holding a publication lock, or introducing a cycle from authentication into
review. A published fact has one table owner even when several read endpoints
expose it. Agricultural/facility data remain relational read models; there is no
claim that this milestone implements their contribution categories.

```mermaid
flowchart TB
    request[HTTP request] --> security[SecurityConfig / BearerTokenFilter]
    security --> http[REST controllers]
    http --> identity[VillageService / VillageProfileService]
    http --> export[LocalityExportController / LocalityExportService]
    http --> review[EditRequestService and typed fact publication]
    http --> integration[External evidence service and adapter]
    security --> sessions[SessionService / SessionCookies]
    identity --> reads[VillageRepository and detail repositories]
    identity --> jdbc[JdbcTemplate]
    export --> exportReads[LocalityExportRepository]
    review --> facts[FactProposalService / EvidenceService]
    facts --> jdbc
    review --> jdbc
    reads --> pg[(PostgreSQL)]
    exportReads --> pg
    jdbc --> pg
    sessions --> pg
    integration --> external[Wikidata API]
```

The public `GET /api/v1/villages/export` read model combines the locality's
published identity with optional alternative names, population observations,
history and public source references. Identity pages are capped at 1,000 rows;
related rows are fetched in category batches with a 20,000-row combined ceiling
and response bodies have a 10 MiB ceiling. CSV cells keep multi-record categories
as JSON arrays. The endpoint does not query `edit_requests`, user or session
tables, and coordinates are returned only when the current coordinate source
record is verified. It adds no schema or migration dependency; see the [API
contract](API.md#public-locality-export).

## Identity and persistence

`villages.id` is the internal identity. Arabic canonical name, optional English
name and aliases are attributes; homonyms are allowed. `locality_metadata`
separates the geographic region, current governorate and historical district. Supported types are CITY, TOWN,
VILLAGE, HAMLET, CAMP and OTHER. External identifiers have database uniqueness per provider
and per locality/provider. Fact proposals require exact locality IDs; adding an
alias does not create or rename a locality. See [ADR-003](architecture/ADR-003-village-identity.md).

The identity workflow accepts a historical locality without a current governorate when a supported historical status and a documented district are provided. A reviewed version 1 import can supply an explicit geographic region and stable provider IDs. The discovery CLI has no database connection or publication authority. Its optional draft goes to the same contribution API and independent review queue as the browser wizard.

Published facts have typed relational columns and source foreign keys. Typed fact
proposal tables extend `edit_requests`; legacy identity drafts retain their
existing JSON snapshot for API compatibility. Audit before/after JSON is a
retained description of the publication, not a replacement for the relational
knowledge model. `edit_reviews.request_id` and
`contribution_publications.request_id` are unique, supporting at-most-once review
and publication. [ERD.md](ERD.md) documents exact columns and constraints.

## Contribution data flow and transactions

```mermaid
sequenceDiagram
    actor E as Registered member
    participant C as EditRequestController
    participant S as EditRequestService
    participant DB as PostgreSQL
    actor V as Different VERIFIER
    E->>C: POST edit-requests (exact locality ID, typed fact, evidence)
    C->>S: Authenticated, validated request
    S->>DB: Check current role, locality, evidence, duplicate and baseline
    S->>DB: Store PENDING request and typed proposal
    DB-->>E: 201 request ID; published fact unchanged
    V->>C: GET pending / request details
    C-->>V: Proposed data, evidence, current data and conflicts
    V->>C: POST request/{id}/review
    C->>S: Review decision and principal
    S->>DB: Transaction: lock request, recheck role and self-review
    alt APPROVED with valid evidence and fresh baseline
        S->>DB: Lock locality/target as needed; publish typed data
        S->>DB: Source link, publication snapshot, status and unique review
    else REJECTED with reason
        S->>DB: Status and unique review only; no published fact mutation
    end
    DB-->>V: Commit one terminal decision
```

Submission and review are separate transactions. Submission never applies the
draft to approved fact tables. Review owns publication plus review/audit writes;
failure rolls the entire operation back. External candidate retrieval happens
before submission/review and does not enlist an HTTP provider in a DB transaction.
Request detail uses a read-only REPEATABLE_READ transaction so proposal, current
fact, evidence and publication audit come from one database snapshot. Full profile
reads likewise use repeatable-read; separate HTTP calls do not share a snapshot.

Fact submission requires a traceable source and claim-specific note. VISITOR and
VERIFIER identity submissions also require evidence. Legacy EDITOR/ADMIN identity
drafts can still be submitted without evidence, preserving old clients,
but approval requires evidence. A reviewer can supply evidence on approval only
when the request has none; submitted evidence cannot silently be replaced during
review. Citation metadata can be stored at submission, while published facts and
their locality/source publication links remain unchanged until approval.
An unchanged canonical/English name retains any existing source when an unrelated
identity field is approved; renamed Arabic canonical names retain their former
name/citation, and new names receive the publication source. Fact period rules
are rechecked on publication: future population years require PROJECTION, and
history cannot describe a future year (comparison uses the current UTC year).

Request row locks serialize two decisions on the same request. The losing caller
sees a terminal state and receives 409. Corrections compare a saved row hash with
the locked current row; changes since submission return 409 instead of silently
overwriting. Identity UPDATE hashes the entire `villages` row; typed corrections
use the corresponding fact row. Adding columns to `villages` would invalidate
legacy hashes, so V10 preserves that row shape. These are change detectors, not
cryptographic proof of authorship or evidence truth.

```mermaid
stateDiagram-v2
    [*] --> PENDING: Valid authorized submission
    PENDING --> APPROVED: Different authorized reviewer / valid evidence / no conflict
    PENDING --> REJECTED: Different authorized reviewer / nonblank reason
    APPROVED --> [*]
    REJECTED --> [*]
```

There is no hidden autoapproval, draft or changes-requested state. A rejected
proposal remains available; resubmission is a new request. Full conditions and
duplicate/conflict rules are in [VERIFICATION_POLICY.md](VERIFICATION_POLICY.md).

## Security and failure behavior

Sessions use random credentials with only SHA-256 token hashes in PostgreSQL.
The browser cookie is HttpOnly, SameSite=Strict, path `/api`, and Secure for HTTPS.
Cookie mutations require `X-Qaryati-Request` and the existing origin check. An
explicit invalid bearer credential does not fall back to a cookie. Role changes
are audited and revoke target sessions. Contributions/reviews additionally check
current database role while holding a shared user lock in the transaction, and
bind the attributed actor ID to the authenticated security context. Private reads
recheck current reviewer roles. Both review decisions require a recorded reason.

Public reads expose citations and approved facts. An editor can inspect only
their own request; verifiers/admins can inspect review material. No HTTP route
allows direct approved-fact writes. No one, including an ADMIN, can review their
own request. Input shape/ranges/URLs are structural checks; a verifier still
assesses whether the cited evidence supports the claim.

Malformed input returns 400; absent/invalid authentication 401; insufficient
permissions/self-review 403; missing resource 404; stale/duplicate/terminal review
409. External transport/mapping failures use the external integration contract.
Unexpected errors return safe server responses; database exception messages and
stack traces must not be returned. The API documents the exact error bodies,
including security-filter behavior.

## Testing, performance and trade-offs

`scripts/test-local.ps1` creates a UUID-owned loopback PostgreSQL cluster under
ignored `target/`, validates its actual `data_directory`, runs Flyway and Maven
verification, then stops only that owned process. It does not use `.env` or the
developer database. New schema/provenance/concurrency assertions use this same
isolation. Mock upstream tests do not depend on a live public API. Live API access
is reported separately from adapter correctness.

Search preserves default CONTAINS behavior and offers explicit EXACT/PREFIX modes.
The selected allowlisted field plus ID defines ordering; there is no hidden
relevance ranking. V11 adds nonunique expression indexes for exact/prefix search.
Search uses bounded pages and stable ID tie-breakers. Profiles fetch source
relations deliberately; query-count/latency fixtures reveal repeated reads and
N+1 regressions. Exact counts and offset pagination have growing cost on large
datasets, and substring search is not an unlimited-scale search engine. Index
choices and actual measured effects are in [PERFORMANCE.md](PERFORMANCE.md).

Search read responsibilities remain explicit: `VillageService` validates directory
pagination/sort/match inputs, `NameSearch` builds literal normalized patterns,
and `VillageRepository` selects/counts identities with an entity graph for optional
metadata. `VillageMapService` uses bounded parameterized JDBC and the same spelling
and classification rules. `LocalityIdentityService` uses exact normalized candidate
IDs and a repeatable-read transaction for its candidate/evidence response. Directory
and map queries do not promise a shared snapshot across separate HTTP pages;
their content/count statements also retain the existing READ COMMITTED behavior
under concurrent publication. Stable ordering prevents arbitrary tie ordering,
not changes caused by concurrent writers. Names and filters never authorize writes.

The real ER diagram remains the 28 application tables and 44 FK relationships
validated from PostgreSQL catalogs. No locality-to-locality FK is created by
discovery; multiple matched names fan into one immutable locality ID, while
homonyms remain independent. The candidate UNION removes name fanout before
pagination; the substring path's EXISTS predicate avoids join multiplication.

Known limitations: package/module boundaries are not enforced with separate Maven
modules; DB audit rows are application-retained records, not tamper-proof storage
against privileged database administrators; polymorphic audit record IDs rely on
the typed publication service rather than a cross-table foreign key; legacy
imported/seeded facts are not retroactively declared reviewed by a human. The
offline reviewed import is a separate administrative ingestion path with its own
audit and safeguards. Factual truth and conflicting interpretations require
qualified human judgment.

### Reviewed locality photographs

Flyway V22 adds sourced locality photographs and integrates their stable synchronization keys with V3 shared data. Approved photograph metadata links to the existing village and source records. The photo endpoints expose public references and same-origin derivative paths; the browser reuses them for the cover and gallery without contacting the original host. Photo files are distributed with the repository. Private account and workflow records are outside the public snapshot. The independent review and V3 team workflows are documented in the [data import guide](DATA_IMPORT_GUIDE.md).
