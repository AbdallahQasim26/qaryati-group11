# Deliverable B — System architecture and technology choices

<<<<<<< HEAD
**Course:** Advanced Software Engineering (Fall 2026)  
**Instructor:** Dr. Amjad AbuHassan  
**Group:** Group 11: Palestinian Villages Knowledge Platform (*Qaryati*)  
**Authors:** Group 11 Development Team  
**Document Classification:** Deliverable B (System Architecture, Stack Evaluation & Design Principles)  
**Deliverable Path:** `docs/deliverables/B_SYSTEM_DOCUMENTATION/SYSTEM_ARCHITECTURE_REPORT.md`  
=======
Advanced Software Engineering · Group 11 · Qaryati
>>>>>>> refs/remotes/origin/main

Qaryati documents Palestinian localities, including historical and depopulated places. Public readers discover published knowledge. Registered contributors attach evidence to proposals. An independent verifier or administrator decides whether a proposal should be published. The source and the publication history are available for traceability.

## Technology choices

The team's submission checklist identifies the five evaluation dimensions below. The original instructor rubric was unavailable during preparation. The comparison describes architectural trade-offs without comparative throughput estimates.

| Dimension | Java 25 and Spring Boot | NestJS / TypeScript | Django / Python |
| --- | --- | --- | --- |
| Maintainability | Constructor injection, records for API contracts, and a sealed draft type make workflow dependencies and input variants visible. JPA and JDBC both require clear ownership. | Module boundaries and TypeScript make dependencies explicit. Runtime DTO validation and transaction behavior still require design. | Apps and ORM make domain packaging approachable. Strong API contracts require explicit serializers and validation. |
| Security | Spring Security handles HTTP access and method guards. The app implements opaque database sessions, cookie CSRF and database-backed ownership checks. | Guards and DI can express the same rules. The team would select the session, cookie and CSRF implementation. | Authentication and CSRF middleware cover typical browser flows; API permissions and object ownership still need explicit rules. |
| Testability | The Maven wrapper runs JUnit against an owned PostgreSQL cluster, including real locks and direct catalog assertions. | Jest can test isolated modules. PostgreSQL would still be needed to verify locking and the real schema. | Django's test tools support request and model tests; race tests need separate live transactions in PostgreSQL. |
| Scalability | A single application uses PostgreSQL indexes and a connection pool. Behavior is measured per workload. | Async I/O fits network workloads; database capacity and password hashing still affect throughput. | WSGI/ASGI support multiple concurrency choices; database and query behavior depend on the actual implementation. |
| Development efficiency | Spring Data supplies common queries, and `JdbcTemplate` exposes locking and reporting SQL where useful. | Modules and decorators can be concise for REST. Migration and ORM choices add implementation decisions. | The ORM and built-in admin support rapid CRUD; Qaryati's review and publication still need dedicated transactions. |

PostgreSQL supports the project's composite keys, partial indexes, JSONB audit snapshots, row and advisory locks, and `pg_trgm`. Keeping identity, publication and audit in one database makes atomic publication and recovery from a failed decision easy to demonstrate. A separate search engine would add synchronization and a second availability boundary. [System context and ADRs](../../SYSTEM_ARCHITECTURE.md) · [ERD and isolation](../../ERD.md)

## Use cases

```mermaid
flowchart LR
    publicReader[Public reader] --> discover([Discover localities and read sourced profiles])
    member[Registered contributor] --> propose([Submit evidence and check own proposals])
    reviewer[Verifier or administrator] --> decide([Review another contributor's proposal])
    reviewer --> quality([Classify a source or review a conflict flag])
    admin[Administrator] --> governance([Manage roles and inspect audit])
    decide --> provenance([Record decision and publication provenance])
```

<<<<<<< HEAD
| Role | Permissions & Operational Boundaries |
| :--- | :--- |
| **Public Visitor** | Read-only access to published directory, profile views, interactive maps, proximity queries, and platform-wide aggregate statistics. |
| **Authenticated Visitor** | Can register and submit evidence-backed locality drafts or typed relational fact proposals (`ADD_FACT`, `CORRECT_FACT`). Can inspect personal submission history. Cannot review or publish. |
| **Editor** | Established community contributor with permission to submit both sourced facts and legacy locality drafts. Subject to mandatory independent peer review. |
| **Verifier** | Authorized subject-matter reviewer. Inspects proposal diffs, reviews citations against published baselines, approves or rejects proposals atomically, classifies bibliographic sources, and reviews detected conflict flags. Strictly forbidden from reviewing own submissions. |
| **Administrator** | Super-user role. Oversees user accounts, toggles activation, modifies roles via advisory-locked workflows, inspects unified security audit trails, runs system-wide conflict detection scans, and participates in peer verification. |

---

## 2. Technology Stack Justification

A central requirement of Deliverable B is justifying the selected technology stack across the **five course evaluation criteria**, explicitly comparing **Spring Boot (Java)** against **NestJS (Node.js/TypeScript)** and **Django (Python)**.

```mermaid
quadrantChart
    title Backend Framework Evaluation Matrix
    x-axis Low Performance / Concurrency --> High Performance / Concurrency
    y-axis Dynamic / Weak Guarantees --> Static / Strong Enterprise Guarantees
    quadrant-1 Enterprise Standard (Spring Boot)
    quadrant-2 Structured Dynamic (NestJS)
    quadrant-3 Rapid Scripting (Django)
    quadrant-4 Raw Compute
    "Django (Python)": [0.30, 0.45]
    "NestJS (Node.js)": [0.65, 0.70]
    "Spring Boot (Java 25)": [0.88, 0.95]
```

### 2.1 Comparative Analysis Across the 5 Course Criteria

#### Criterion 1: Maintainability
* **Spring Boot (Java 25):**  
  Strong, nominal static typing with modern Java 25 features (records, sealed interfaces, pattern matching) guarantees that data-transfer contracts and relational models are verified at compile-time. Package-private encapsulation enforces modular boundaries between domains (`village`, `review`, `quality`, `auth`). Large-scale refactoring is deterministic with zero risk of silent attribute typos.
* **NestJS (Node.js/TypeScript):**  
  Provides TypeScript interfaces and decorators, but type safety is erased at runtime. TypeScript's structural typing allows subtle object shaping discrepancies, and npm dependency fragmentation (the "left-pad" problem and frequent breaking changes in minor packages) increases long-term maintenance overhead.
* **Django (Python):**  
  Python's dynamic nature defers attribute and type errors to runtime. While Django's ORM is feature-rich, maintaining complex multi-table domain invariants across 33+ tables without compile-time guarantees requires extensive defensive runtime checks, significantly reducing maintainability in academic team environments.

#### Criterion 2: Security
* **Spring Boot (Java 25):**  
  **Spring Security** handles our security filter chain. In Qaryati, we implemented dual mode authentication:
  1. Opaque 256-bit Bearer tokens (43 URL-safe characters stored hashed with SHA-256 in `auth_sessions`) for automated tools and external API clients.
  2. HttpOnly, `SameSite=Strict` session cookies scoped to `/api` for browser clients, with `accessToken` redacted (`null`) in the JSON login response when `X-Qaryati-Request` is present so page scripts never touch raw tokens.
  3. Cross-Site Request Forgery (CSRF) checks requiring custom header `X-Qaryati-Request: 1` alongside same-host `Origin` and `Referer` validation, plus `Forwarded` header handling (`server.forward-headers-strategy=framework`).
  4. Constant-time BCrypt matching with a precomputed dummy hash to avoid username enumeration timing leaks, tiered per-IP rate limiting (`RateLimitingFilter`), and `@NoControlChars` input validation.
  5. Parameterized SQL across JPA and `JdbcTemplate` so user input never gets concatenated into SQL.
* **NestJS (Node.js):**  
  Often depends on third party middleware packages (Passport.js, express-session, custom CSRF helpers) where maintaining consistent cookie/header rules takes extra boilerplate.
* **Django (Python):**  
  Django includes strong built-in session and CSRF middleware for HTML forms, though supporting both opaque API Bearer tokens and cookie based CSRF rules for a single page frontend adds extra configuration.

#### Criterion 3: Testability
* **Spring Boot (Java 25):**  
  `spring-boot-starter-test` integrates JUnit 5, AssertJ, and `MockMvc`. In Qaryati, our suite runs **312 unit and integration tests** in an isolated setup:
  1. Disposable local PostgreSQL 17 database clusters are started via `scripts/test-local.ps1` with all Flyway migrations (`V1` through `V20`) applied from scratch.
  2. `@Transactional` rollbacks keep normal integration tests isolated without touching `.env` or developer data.
  3. Concurrent test threads exercise database locks, per-village conflict detection, and session invalidation against real PostgreSQL transactions.
* **NestJS (Node.js):**  
  Uses Jest, where mocked unit tests are fast but testing real PostgreSQL advisory locks and row locks requires extra local DB setup scripts.
* **Django (Python):**  
  `django.test.TestCase` works well for sequential tests, while testing multi-threaded database lock contention in Python runs into threading limits around shared connections and the GIL.

#### Criterion 4: Scalability & Concurrency
* **Spring Boot (Java 25):**  
  Leverages the **Java Virtual Machine (JVM)** with the **HikariCP** high-performance connection pool. Java 25 features modern garbage collection (ZGC / G1) and lightweight virtual thread concurrency, enabling thousands of concurrent requests with low latency. Real-world benchmarks in `PERFORMANCE.md` demonstrate indexed directory queries executing in under **$3.5\text{ ms}$**.
* **NestJS (Node.js):**  
  Operates on a single-threaded event loop. While Node.js excels at lightweight asynchronous I/O, heavy CPU-bound tasks (such as cryptographic baseline hashing, JSON diff computation, and complex Arabic string normalization) block the event loop, causing severe latency spikes for concurrent users unless offloaded to worker threads.
* **Django (Python):**  
  Traditionally bound by the synchronous WSGI model and Python's GIL. Running at scale requires running multi-process Gunicorn / uWSGI workers, which consume substantial memory per worker process (100–200 MB per worker) compared to the shared memory threading model of the JVM.

#### Criterion 5: Development Efficiency
* **Spring Boot (Java 25):**  
  Provides seamless integration of database migration versioning (**Flyway**), declarative transactions (`@Transactional`), composable criteria specifications (`JpaSpecificationExecutor`), and automated schema documentation. Rapid prototyping is achieved through Spring Boot Starters without sacrificing structural rigidity.
* **NestJS (Node.js):**  
  Requires assembling disparate libraries for ORM (Prisma, TypeORM, or MikroORM), validation (class-validator), and migrations. Schema synchronization mismatches between TypeScript entities and migration files frequently create development friction.
* **Django (Python):**  
  Django offers the fastest initial "out of the box" scaffolding via its built-in admin panel and auto-generated migrations. However, as business logic grows beyond basic CRUD into complex state machines (independent four-eyes moderation, conflict detection algorithms, and Decorator-based external throttling), Django's rigid monolithic conventions become an impediment.

### 2.2 Framework Comparison Summary Matrix

| Evaluation Dimension | Spring Boot 4.1.2 (Java 25) | NestJS 10.x (Node.js) | Django 5.x (Python) | Qaryati Advantage |
| :--- | :--- | :--- | :--- | :--- |
| **Typing & Compiler Safety** | Nominal Static (Compile-time) | Structural Static (Erased at runtime) | Dynamic (Runtime only) | **Spring Boot:** Eliminates runtime model regressions. |
| **Concurrency Model** | Multi-threaded + HikariCP Pool | Single-threaded Event Loop | Multi-process WSGI / Async ASGI | **Spring Boot:** Superior CPU-bound hashing & throughput. |
| **Database Migrations** | Flyway (Explicit SQL Versioning) | TypeORM / Prisma Migrations | Django ORM Migrations (Auto-diff) | **Spring Boot:** 100% deterministic, audit-compliant SQL. |
| **Security Framework** | Spring Security | Passport.js and Express middleware | Django Security Middleware | **Spring Boot:** Unified opaque Bearer tokens plus cookie CSRF rules. |
| **Integration Test Isolation** | JUnit 5 and Disposable PostgreSQL | Jest and local test DB setup | Pytest / Django Test Runner | **Spring Boot:** Headless real database cluster tests (`test-local.ps1`). |
| **Design Pattern Support** | First-class DI, Strategy, Decorator | DI Container, Module-based | Class-based Views / Mixins | **Spring Boot:** Clean OCP / SRP pattern implementation. |

---

## 3. Architecture & Component Responsibilities

### 3.1 The Evolutionary Modular Monolith

Qaryati is implemented as an **Evolutionary Modular Monolith**. All capabilities execute within a single Spring Boot application process sharing one PostgreSQL database, divided by strict domain package boundaries.

```mermaid
flowchart TB
    subgraph ClientLayer [Presentation & Client Layer]
        WebClient["Desktop / Mobile Browser (RTL Arabic UI)"]
        APIDog["API-Dog / Automated Test Suite"]
    end

    subgraph SecurityBoundary [Security & Filter Layer]
        SecFilter["SecurityConfig & SessionCookies"]
        RateLimit["RateLimitingFilter (Fixed Window)"]
        BearerFilter["BearerTokenFilter (Opaque Token + Cookie CSRF)"]
    end

    subgraph ControllerLayer [REST API Controllers]
        VC["VillageController / ProfileController"]
        MC["VillageMapController"]
        AC["AuthController / AdminController"]
        RC["EditRequestController / PublishedFactController"]
        QC["DataQualityController"]
        SC["StatisticsController"]
    end

    subgraph ServiceLayer [Domain Service Layer]
        VS["VillageService (Specification + UNION Search)"]
        VPS["VillageProfileService (ProfileQueryRepository)"]
        AS["AuthService & Cached SessionService"]
        ERS["EditRequestService + Proposal Handlers"]
        FPS["FactProposalService (FactInspector / Strategy)"]
        DQS["DataQualityService & Per-Village ConflictDetection"]
        EDS["ExternalEvidenceService (Decorator Chain)"]
    end

    subgraph DataLayer [Persistence & Data Layer]
        JPA["Spring Data JPA Repositories"]
        JDBC["JdbcTemplate (Publication Locks & Advisory Locks)"]
        Flyway["Flyway Migrations (V1 to V20)"]
    end

    subgraph Storage [Database & External]
        PG[("PostgreSQL 17 Relational Database")]
        Wiki["Wikidata Action API"]
    end

    ClientLayer --> SecurityBoundary
    SecurityBoundary --> ControllerLayer
    ControllerLayer --> ServiceLayer
    ServiceLayer --> DataLayer
    DataLayer --> PG
    EDS -.->|"Bounded HTTP + Singleflight Cache"| Wiki
=======
## Components

```mermaid
flowchart TB
    client[RTL pages and REST clients] --> security[Spring Security and BearerTokenFilter]
    security --> auth[AuthController]
    security --> api[REST controllers and DTO validation]
    auth --> account[AuthenticationService and SessionService]
    api --> read[VillageService and read services]
    api --> review[EditRequestService]
    api --> evidence[ExternalEvidenceService]
    read --> jpa[JPA repositories and specifications]
    review --> facts[EvidenceService and FactProposalService]
    evidence --> port[LocalityEvidencePort decorators]
    port --> wikidata[Wikidata]
    jpa --> pg[(PostgreSQL)]
    review --> pg
    facts --> pg
    account --> pg
>>>>>>> refs/remotes/origin/main
```

## Key classes and patterns

<<<<<<< HEAD
Our backend applies several core design patterns to keep each domain clean and testable:

#### 1. Strategy and ISP Split (Typed Fact Inspection and Publication)
We wanted to add new contribution categories (such as agriculture and public facilities in `V18`) without editing giant conditional branches in `FactProposalService` or `EditRequestService`.
1. Read-only inspection and baseline checks are separated into `FactInspector` (Interface Segregation Principle).
2. Write staging, validation, conflict checks, and publication extend it in `FactPublicationStrategy`, implemented by `PopulationPublicationStrategy`, `HistoryPublicationStrategy`, `LandmarkPublicationStrategy`, `NamePublicationStrategy`, `AgriculturePublicationStrategy`, and `FacilityPublicationStrategy`.
3. Adding another fact table only requires registering a new strategy bean, and `EditRequestService` itself stays focused by delegating role checks, queue queries, and village drafts to `ContributionAccessGuard`, `ContributionQueryRepository`, and `VillageIdentityProposalHandler`.

#### 2. Specification Pattern and `UNION` Search
`VillageSpecifications.java` composes optional filters (governorate, historical district, locality type, historical status, normalized name) using `Specification.allOf(...)` while reusing a single `LEFT JOIN locality_metadata`. For name queries, `VillageSearchRepository` resolves candidate locality IDs using a 3-way `UNION` over Arabic names, English names, and aliases so PostgreSQL uses `V11` B-tree indexes (`EXACT` equality / `PREFIX`) and `V19` trigram GIN indexes (`CONTAINS`).

#### 3. Decorator Pattern (External Wikidata Integration)
`ExternalIntegrationConfig` builds the `LocalityEvidencePort` chain from `QaryatiProperties`:
$$\text{CachingLocalityEvidencePort} \longrightarrow \text{ThrottledLocalityEvidencePort} \longrightarrow \text{HttpWikidataClient}$$
1. **Caching Decorator:** Uses a lock-free `ConcurrentHashMap` with 60 second TTL, bounded LRU eviction (up to 256 entries), and optional singleflight `CompletableFuture` coalescing on concurrent misses.
2. **Throttling Decorator:** Bounds concurrent upstream requests with `Semaphore(4)`, returning HTTP 503 (`SERVICE_UNAVAILABLE`) when slots are exhausted.
3. **Core HTTP Transport:** Enforces connect/read timeouts (`2s` / `5s`), bounded exponential backoff/jitter (`maxRetries = 2`), and a streaming body cap (`LimitedBodySubscriber`, max 256 KiB).
=======
```mermaid
classDiagram
    AuthController --> AuthenticationService : verify credentials
    AuthController --> SessionService : manage session
    AuthenticationService --> AuthAttemptLimiter : check budget
    EditRequestController --> EditRequestService : submit and review
    EditRequestService --> EvidenceService : resolve evidence
    EditRequestService --> FactProposalService : publish typed fact
    FactProposalService --> FactPublicationStrategy : select by category
    FactPublicationStrategy <|.. AbstractFactPublicationStrategy
    AbstractFactPublicationStrategy <|-- PopulationPublicationStrategy
    AbstractFactPublicationStrategy <|-- FacilityPublicationStrategy
    VillageService --> VillageSpecifications : compose search
    ExternalEvidenceService --> LocalityEvidencePort : request evidence
    LocalityEvidencePort <|.. CachingLocalityEvidencePort
    LocalityEvidencePort <|.. ThrottledLocalityEvidencePort
```

- **Strategy.** `FactProposalService.publish` selects a strategy by category, retrieves its proposed value, and calls `strategy.publish(...)`. Population, names, landmarks, historical events, agriculture and facilities have distinct validation and storage rules. `EditRequestService` controls actor checks and the surrounding transaction. New categories also require DTO and database changes. [Selection and dispatch](../../../src/main/java/com/group11/qaryati/review/FactProposalService.java)
- **Specification.** `VillageService` composes normalized name, region and classification filters, then supplies a `Pageable` to the repository. Normalized names select candidate IDs and preserve stable ordering and total counts. [Specification](../../../src/main/java/com/group11/qaryati/village/spec/VillageSpecifications.java) · [Search semantics](../../SEARCH_DESIGN.md)
- **Decorator.** The Wikidata adapter puts bounded caching and throttling around the upstream HTTP client. Cache hits do not need the upstream connection. Timeout, retry and response validation stay in the transport adapter. The candidate is returned for human verification. [Adapter assembly](../../../src/main/java/com/group11/qaryati/integration/WikidataEvidenceAdapter.java) · [Failure behavior](../../EXTERNAL_API_INTEGRATION.md)

The account controller handles HTTP input and cookies. `AuthenticationService` validates credentials and `SessionService` owns session persistence. `EditRequestService` coordinates the request lifecycle, manages legacy identity writes, and assembles review detail. `FactProposalService` selects publication strategies. The remaining coupling is between lifecycle coordination and review-detail reads. The transaction currently groups role, request, locality and fact locks with the write and audit operations. Those invariants govern any future extraction.

## Decision sequence and states
>>>>>>> refs/remotes/origin/main

```mermaid
sequenceDiagram
    participant M as Contributor
    participant R as Independent reviewer
    participant S as EditRequestService
    participant P as PostgreSQL
    M->>S: Submit typed proposal with evidence
    S->>P: Validate identity and insert PENDING proposal
    R->>S: Review proposal ID with reason
    S->>P: Check actor and lock request
    alt Pending approval with valid evidence and current baseline
        S->>P: Lock target and compare baseline when correcting
        S->>P: Publish fact and record decision and snapshot
        P-->>S: Commit atomically
        S-->>R: 200 with final decision
    else Pending rejection with reason
        S->>P: Record the rejection and reviewer
        P-->>S: Commit atomically
        S-->>R: 200 with final decision
    else Already decided or stale
        S-->>R: 409 Conflict
    end
```

```mermaid
stateDiagram-v2
    [*] --> PENDING: Accepted submission
    PENDING --> APPROVED: Independent review with reason and atomic publication
    PENDING --> REJECTED: Independent review with reason
    APPROVED --> [*]
    REJECTED --> [*]
```

Request locks serialize decisions on the same request. Locality locks, baseline comparisons and uniqueness constraints protect competing proposals. Publication snapshots provide an audit trail of changes. Changed account privileges revoke existing sessions. Source classification and discrepancy flags assist the reviewer and leave the published fact to the contribution workflow. [Complete transaction and evidence rules](../../VERIFICATION_POLICY.md) · [Administration](../../ADMINISTRATION.md)

## Database and evidence

The [catalog-checked ERD](../../ERD.md) is the complete ER diagram for Flyway V1–V19. `villages.id` identifies a locality, `village_names` stores alternate names, facts cite `sources`, and review/publication rows are tied to their request. V19 adds trigram indexes to the canonical and alternate normalized names. Review snapshots use JSONB while published facts have typed tables and foreign keys.

[Requirements traceability](REQUIREMENTS_TRACEABILITY.md) links claims to code, API contracts, constraints and tests. [Performance report](../../PERFORMANCE.md) gives measured workloads and limitations. [Deliverable A](../A_API_DOCUMENTATION/apidog-import-guide.md) gives the API demonstration steps. [Arabic defense guide](../../ACADEMIC_DEFENSE_AR.md) includes the demo and discussion questions.

<<<<<<< HEAD
    Verifier->>API: POST /api/v1/edit-requests/142/review (decision='APPROVED')
    API->>Service: review(142, decision, comment, verifierPrincipal)
    Service->>DB: SELECT FOR UPDATE edit_requests WHERE id=142
    alt Verifier is same as Contributor
        Service-->>API: 403 Forbidden (Self-Review Forbidden)
        API-->>Verifier: Error 403
    else Independent Verifier
        Service->>Strategy: publish(draft, villageId, sourceId)
        Strategy->>DB: INSERT/UPDATE published fact table
        Strategy->>DB: INSERT INTO contribution_publications (diff snapshot)
        Service->>DB: UPDATE edit_requests SET status='APPROVED'
        Service->>DB: INSERT INTO edit_reviews (audit log)
        Service-->>API: 200 OK (Published Summary)
        API-->>Verifier: { id: 142, status: "APPROVED" }
    end
```

---

## 4. Database Design & Entity Relationship Architecture

### 4.1 Schema Evolution (Flyway V1 to V20)
The Qaryati relational schema is managed by **20 Flyway migration scripts** (`docs/ERD.md` is verified column by column against PostgreSQL by `SchemaContractTests`):
1. `V1` to `V9`: Core tables (`villages`, `village_names`, `village_population`, `village_history_events`, `village_landmarks`, `village_agriculture`, `village_facilities`, `sources`, `village_sources`, `village_location_sources`, `locality_metadata`, `locality_external_ids`, `app_users`, `edit_requests`).
2. `V10`: Typed relational proposal tables (`edit_population_proposals`, `edit_history_proposals`, `edit_landmark_proposals`, `edit_name_proposals`) and `contribution_publications`.
3. `V11` to `V12`: Unicode Arabic/English normalization (`qaryati_search_normalize`, `qaryati_region_key`) and anchored search indexes.
4. `V13` to `V15`: Data sharing checkpoint tables, account activation and role auditing, and local Admin credential change logs.
5. `V16`: Source classification (`source_classifications`, `source_classification_changes`) and conflict review flags (`fact_conflict_flags`).
6. `V17`: Admin activity timeline indexes.
7. `V18`: Typed agriculture (`edit_agriculture_proposals`) and facility (`edit_facility_proposals`) proposals.
8. `V19`: Trigram GIN indexes (`pg_trgm`) on normalized canonical and alias names.
9. `V20`: Extended metadata fields on `locality_metadata` (`historical_overview`, `municipal_affiliation`, `sub_district`, `topography`, `elevation_meters`, `land_area_dunums`), the new `village_cultural_heritage` table, and region key expression indexes (`idx_villages_region_key`, `idx_locality_district_key`).

### 4.2 High Level Entity Relationship Overview

```mermaid
erDiagram
    villages ||--o| locality_metadata : "has metadata"
    villages ||--o{ village_names : "has aliases"
    villages ||--o{ village_population : "has census records"
    villages ||--o{ village_history_events : "has historical events"
    villages ||--o{ village_landmarks : "has landmarks"
    villages ||--o{ village_sources : "cites"
    villages ||--o{ village_agriculture : "cultivates"
    villages ||--o{ village_facilities : "operates"
    villages ||--o{ village_cultural_heritage : "preserves heritage"
    villages ||--o{ locality_external_ids : "mapped to"

    sources ||--o{ village_sources : "cited by"
    sources ||--o{ village_names : "attests"
    sources ||--o{ village_population : "documents"
    sources ||--o{ village_history_events : "records"
    sources ||--o{ village_landmarks : "cites"
    sources ||--o| source_classifications : "classified under"
    sources ||--o{ source_classification_changes : "audit"

    app_users ||--o{ edit_requests : "submits"
    app_users ||--o{ edit_reviews : "moderates"
    app_users ||--o{ user_account_changes : "governed by"
    app_users ||--o{ auth_sessions : "holds"

    edit_requests ||--o| edit_reviews : "receives decision"
    edit_requests ||--o| edit_population_proposals : "contains"
    edit_requests ||--o| edit_history_proposals : "contains"
    edit_requests ||--o| edit_landmark_proposals : "contains"
    edit_requests ||--o| edit_name_proposals : "contains"
    edit_requests ||--o| edit_agriculture_proposals : "contains"
    edit_requests ||--o| edit_facility_proposals : "contains"
    edit_requests ||--o| contribution_publications : "publishes snapshot"

    fact_conflict_flags }o--|| villages : "flags discrepancy on"
```

---

## 5. Verification Policy & Factual Integrity

Academic gazetteers must enforce strict verification controls to prevent vandalism, misinformation, and unverified data merges.

### 5.1 Three-Tier Source Classification Framework
Each bibliographic citation in `sources` is categorized into a formal provenance tier:

| Provenance Tier | Description | Examples | Evaluation Weight |
| :--- | :--- | :--- | :--- |
| **PRIMARY** | Eyewitness testimony, official government gazettes, British Mandate census ledgers, or primary archival documents. | *Village Statistics of 1945*, Ottoman tax registers (*Defter-i Mufassal*). | Highest evidential authority; overrides lower tiers. |
| **SECONDARY** | Scholarly academic gazetteers, peer-reviewed historical monographs, and institutional reference works. | *All That Remains* (Walid Khalidi), *The Survey of Western Palestine* (Conder & Kitchener). | Standard reference baseline for locality historical status. |
| **TERTIARY** | General encyclopedias, compiled community web portals, and unreviewed oral summaries. | Community websites, Wikipedia, unverified surveys. | Insufficient on its own to resolve conflicting primary records. |

### 5.2 Independent Review & Anti-Collusion Enforcement
1. **Prohibition of Self-Review:** The review transaction verifies `request.editorId != reviewer.id`. Attempting to review your own proposal throws HTTP `403 Forbidden`, even for `ADMIN` users.
2. **Optimistic Concurrency Control:** Every proposal targeting an existing fact computes an MD5 hash of the current database row (`baseHash`). If a concurrent review updates the record before moderation, the baseline check fails with HTTP `409 Conflict`.

### 5.3 Conflict Detection Engine
`ConflictDetectionService` scans published facts for disagreements using a per-village PostgreSQL advisory lock and village-scoped CTE branches, and only ever writes conflict flags (`OPEN`, `DISMISSED`, `CORRECTION_REQUESTED`, `OBSOLETE`) without editing facts:
1. **Population Value Disagreement:** Flags multiple population records for the same locality and `reference_year` whose counts differ.
2. **History Date Disagreement:** Flags dated `village_history_events` in the same locality whose normalized titles match while their `event_year` values differ.
3. **Landmark Category Disagreement:** Flags `village_landmarks` in the same locality whose normalized names match while their normalized `category` values differ.

---

## 6. Architectural Decision Records (ADR) Summary

Our architecture is documented across five ADRs:

```mermaid
flowchart LR
    ADR1["ADR-001\nModular Monolith"] --> ADR2["ADR-002\nHuman Verification"]
    ADR2 --> ADR3["ADR-003\nLocality Identity"]
    ADR3 --> ADR4["ADR-004\nTrigram Search"]
    ADR4 --> ADR5["ADR-005\nCaching & Rate Limits"]
```

1. **[ADR-001: Preserve One Transactional Backend with Domain Package Boundaries](docs/architecture/ADR-001-backend-architecture.md):** Single modular Spring Boot backend so multi table publication stays atomic.
2. **[ADR-002: Human Review Publishes Typed, Sourced Contributions Atomically](docs/architecture/ADR-002-information-verification.md):** Independent verification, typed proposal tables, and baseline locks.
3. **[ADR-003: Locality IDs Define Identity; Names Support Discovery](docs/architecture/ADR-003-village-identity.md):** `villages.id` is immutable; homonymous localities remain distinct rows.
4. **[ADR-004: Trigram GIN Indexing for Fast Normalized Substring Search](docs/architecture/ADR-004-trigram-search-indexing.md):** `pg_trgm` GIN indexes (`V19`) for substring search.
5. **[ADR-005: Bounded Read Caching, Session Caching, and API Rate Limiting](docs/architecture/ADR-005-caching-and-rate-limiting.md):** In-memory bounded TTL caches, `AFTER_COMMIT` invalidation, session lookup cache, and tiered IP rate limiting.

---

## 7. Deliverable B Verification Summary

1. **Architecture and Stack Defense:** Comparison of Spring Boot (Java 25), NestJS, and Django across Maintainability, Security, Testability, Scalability, and Development Efficiency.
2. **Design Patterns:** Strategy plus ISP (`FactInspector` / `FactPublicationStrategy`), Specification (`VillageSpecifications`), Decorator (`ExternalIntegrationConfig` pipeline), and repository/handler separation (`EditRequestService`).
3. **Schema Coverage:** Complete 34 table ERD aligned with Flyway `V1` through `V20`.
4. **Verification Rules:** Source tiers, `403` self-review check, `409` baseline conflict checks, and per-village conflict scanning.
=======
[ADR-001 — Monolith](../../architecture/ADR-001-backend-architecture.md) · [ADR-002 — Verification](../../architecture/ADR-002-information-verification.md) · [ADR-003 — Stable identity](../../architecture/ADR-003-village-identity.md) · [ADR-004 — Search indexing](../../architecture/ADR-004-trigram-search-indexing.md)
>>>>>>> refs/remotes/origin/main
