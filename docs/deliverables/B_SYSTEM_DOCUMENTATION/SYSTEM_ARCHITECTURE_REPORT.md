# Deliverable B: System Documentation & Technology Stack Justification Report

**Course:** Advanced Software Engineering (Fall 2026)  
**Instructor:** Dr. Amjad AbuHassan  
**Group:** Group 11 — Palestinian Villages Knowledge Platform (*Qaryati*)  
**Authors:** Group 11 Development Team  
**Document Classification:** Deliverable B (System Architecture, Stack Evaluation & Design Principles)  
**Deliverable Path:** `docs/deliverables/B_SYSTEM_DOCUMENTATION/SYSTEM_ARCHITECTURE_REPORT.md`  

---

## Executive Summary

The **Qaryati** (قريتي) platform is an enterprise-grade digital knowledge base and geospatial archive dedicated to documenting, verifying, and preserving the historical, demographic, cultural, and geographical records of Palestinian localities. The platform models both currently inhabited cities, towns, and hamlets as well as historical, depopulated, and destroyed villages (such as those depopulated in the 1948 Nakba).

This report represents the formal submission for **Deliverable B (System Documentation)**. It provides a comprehensive analysis of the system architecture, component boundaries, database design, verification workflows, and resilience patterns. Furthermore, it delivers a rigorous, academic-grade **Technology Stack Justification** defending the choice of **Java 25 / Spring Boot 4.1.2** and **PostgreSQL 17** against prominent industry alternatives (**NestJS / Node.js** and **Django / Python**) across the five core software engineering dimensions mandated by the course evaluation criteria:
1. **Maintainability**
2. **Security**
3. **Testability**
4. **Scalability**
5. **Development Efficiency**

---

## 1. System Overview & Scope

### 1.1 Purpose & Vision
Palestinian geographic history faces significant documentation challenges, including fragmented archival records, transliteration ambiguities between Arabic and English, and historical discontinuity caused by displacement. The Qaryati platform provides:
- **Canonical Toponymic Gazetteers:** Standardized Arabic canonical names, English romanizations, and historical alias tracking without conflating homonymous localities.
- **Evidence-Attributed Relational Facts:** Every population census observation, historical timeline milestone, architectural landmark, agricultural crop, and public facility is explicitly linked to a verifiable bibliographic or archival citation.
- **Independent Moderation & Verification:** A strict four-eyes verification model where community-submitted proposals cannot be published without independent review by an authorized verifier or administrator.
- **Automated Discrepancy & Conflict Detection:** Real-time analysis scanning for contradictory historical records (e.g., competing population estimates for the same year) to flag discrepancies for scholarly adjudication.

### 1.2 System Actors & Role-Based Access Control (RBAC)

```mermaid
flowchart TD
    Visitor["Public Visitor\n(Unauthenticated)"] -->|"Search, Map, Read Profiles, Analytics"| PublicAPI["Public API Endpoints"]
    User["Registered Member\n(VISITOR / EDITOR)"] -->|"Submit Evidence-Backed Proposals"| ContribAPI["Contribution Pipeline"]
    Verifier["Authorized Verifier\n(VERIFIER)"] -->|"Review Proposals, Classify Sources, Resolve Conflicts"| ReviewAPI["Moderation & Quality Engine"]
    Admin["System Administrator\n(ADMIN)"] -->|"User Governance, Role Management, Audit Logs"| AdminAPI["Administrative Core"]
```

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
  **Spring Security** provides a battle-tested, standardized security filter chain. In Qaryati, we leverage dual-mode authentication:
  - Stateless Bearer JWT tokens for automated tools and external API consumers.
  - HttpOnly, `SameSite=Strict` session cookies for browser clients with automated protection against Cross-Site Scripting (XSS).
  - Explicit Cross-Site Request Forgery (CSRF) defenses requiring same-origin checks and custom headers (`X-Qaryati-Request: 1`).
  - Automated constant-time BCrypt matching with dummy work factor execution to prevent timing-attack username enumeration.
  - 100% parameterized SQL via JPA and `JdbcTemplate` eliminating SQL injection vectors.
* **NestJS (Node.js):**  
  Relies on third-party middleware (Passport.js, express-session, csurf). Many popular packages (such as `csurf`) have been deprecated or unmaintained, forcing development teams to build custom security layers with higher vulnerability surfaces.
* **Django (Python):**  
  Django includes robust default middleware (CSRF, clickjacking, session cookies). However, its tightly coupled template-centric authentication makes dual-mode APIs (JWT + Cookie with selective CSRF exemptions) complex to configure cleanly without leaky third-party extensions like `djangorestframework-simplejwt`.

#### Criterion 3: Testability
* **Spring Boot (Java 25):**  
  Offers the industry's most sophisticated testing framework. `spring-boot-starter-test` integrates JUnit 5, AssertJ, and `MockMvc` for slice testing. In Qaryati, the test suite executes **292 unit and integration tests** in isolated environments:
  - Temporary, disposable PostgreSQL database instances are spun up dynamically via `scripts/test-local.ps1` with real Flyway migrations applied from scratch.
  - `@Transactional` rollbacks guarantee test isolation without polluting data.
  - Virtual and platform threads simulate high-concurrency races (e.g. testing the `71311` PostgreSQL advisory lock and optimistic locking `baseHash` collisions).
* **NestJS (Node.js):**  
  Uses Jest. Asynchronous event loop timing can cause subtle flakiness in database integration tests. Spinning up real ephemeral PostgreSQL clusters requires external Docker orchestration, slowing down local developer verification.
* **Django (Python):**  
  `django.test.TestCase` wraps tests in transactions, which is efficient, but Python's Global Interpreter Lock (GIL) makes genuine multi-threaded concurrency testing (such as concurrent double-review races or Semaphore throttling) difficult or impossible to test reliably in-process.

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
| **Security Framework** | Spring Security (Enterprise-grade) | Passport.js + Ad-hoc Middleware | Django Built-in Security Middleware | **Spring Boot:** Unified JWT + Cookie CSRF defense. |
| **Integration Test Isolation** | JUnit 5 + Disposable PostgreSQL | Jest + Mocking / Docker | Pytest / Django Test Runner | **Spring Boot:** Headless real-database cluster tests. |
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
        BearerFilter["BearerTokenFilter (Stateless JWT)"]
        CSRFFilter["CSRF & Origin Header Validator"]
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
        VS["VillageService (Specification Pattern)"]
        VPS["VillageProfileService"]
        ERS["EditRequestService (Moderation Engine)"]
        FPS["FactProposalService (Strategy Pattern)"]
        DQS["DataQualityService & ConflictDetection"]
        EDS["ExternalEvidenceService (Decorator Pattern)"]
    end

    subgraph DataLayer [Persistence & Data Layer]
        JPA["Spring Data JPA Repositories"]
        JDBC["JdbcTemplate (Publication Locks & Advisory Locks)"]
        Flyway["Flyway Migrations (V1 - V19)"]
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
    EDS -.->|"Bounded HTTP + LRU Cache"| Wiki
```

### 3.2 Key Architectural Design Patterns Applied

To satisfy course engineering requirements (such as Instructor Rules 6, 8, and PDF guidelines), the backend applies established design patterns:

#### 1. Strategy Pattern (Typed Fact Publication — OCP / SRP) — *Refactored by AliFoq*
* **Problem:** Sourced factual contributions encompass multiple distinct categories (population censuses, historical events, landmarks, alternative names, agriculture, and facilities). Using monolithic `if-else` or `switch` blocks in `FactProposalService` violates the Open-Closed Principle (OCP) and Single Responsibility Principle (SRP).
* **Solution:** We introduced the `FactPublicationStrategy` interface. Each category implements its own strategy (`PopulationPublicationStrategy`, `HistoryPublicationStrategy`, `LandmarkPublicationStrategy`, `NamePublicationStrategy`, `AgriculturePublicationStrategy`, `FacilityPublicationStrategy`).
* **Benefit:** Adding a new factual domain requires creating an isolated strategy class without modifying the review transaction or proposal validation logic.

#### 2. Specification Pattern (Dynamic Directory Queries) — *Implemented by AliFoq*
* **Problem:** Searching Palestinian localities requires composing optional criteria (Arabic name, English name, governorate, locality classification, historical status, historical district) with dynamic sorting and pagination. Rigid JPQL queries led to query proliferation and join redundancy.
* **Solution:** We implemented `VillageSpecifications.java` extending Spring Data JPA's `JpaSpecificationExecutor`. Predicates are dynamically combined using `Specification.allOf(...)`, with helper `getOrCreateLocalityJoin` ensuring at most one `LEFT JOIN locality_metadata` is generated.
* **Benefit:** Safe, type-safe Criteria API queries that leverage PostgreSQL trigram indexes seamlessly.

#### 3. Decorator Pattern (External Provider Resilience) — *Implemented by AliFoq*
* **Problem:** Integrating external Wikidata candidate evidence exposes the system to third-party network failures, latency spikes, rate-limit bans, and payload memory exhaustion.
* **Solution:** Refactored `WikidataEvidenceAdapter` into a clean **Decorator Chain**:
  $$\text{CachingLocalityEvidencePort} \longrightarrow \text{ThrottledLocalityEvidencePort} \longrightarrow \text{HttpWikidataClient}$$
  - **Caching Decorator:** Intercepts calls with an in-memory synchronized LRU cache (1-minute TTL), returning cached candidates in $<5\text{ ms}$ without consuming network resources.
  - **Throttling Decorator:** Enforces strict concurrency limits using a `Semaphore(5)`, failing fast with HTTP 503 (`SERVICE_UNAVAILABLE`) under burst traffic.
  - **Core HTTP Transport:** Executes HTTP requests with bounded exponential backoff/jitter and response-body capping (`LimitedBodySubscriber` max 500 KB) to prevent memory exhaustion attacks.

### 3.3 Contribution Lifecycle State Machine

```mermaid
stateDiagram-v2
    [*] --> PENDING: Contributor Submits Proposal\n(with baseline hash & evidence)
    
    state PENDING {
        [*] --> UnderReview
        UnderReview --> ConflictDetected: Automated Conflict Scan
        UnderReview --> AwaitingDecision: Ready for Review
    }

    PENDING --> REJECTED: Verifier Rejects\n(mandatory reason, no fact published)
    PENDING --> APPROVED: Verifier Approves\n(independent review, baseline check)
    
    state APPROVED {
        [*] --> AtomicallyPublishFact
        AtomicallyPublishFact --> InvalidateStaleProposals
        InvalidateStaleProposals --> RecordVersionAudit
    }

    APPROVED --> [*]
    REJECTED --> [*]
```

### 3.4 Proposal Submission & Verification Sequence

```mermaid
sequenceDiagram
    autonumber
    actor Contributor as Contributor (VISITOR)
    participant API as EditRequestController
    participant Service as EditRequestService
    participant Strategy as FactPublicationStrategy
    participant DB as PostgreSQL 17
    actor Verifier as Verifier (VERIFIER)

    Contributor->>API: POST /api/v1/edit-requests (Draft, baseHash, Evidence)
    API->>Service: submit(proposal, principal)
    Service->>Strategy: computeBaseline(villageId, targetId)
    Strategy->>DB: SELECT current published fact
    Strategy-->>Service: baselineHash
    alt baseHash mismatch
        Service-->>API: 409 Conflict (Stale Baseline)
        API-->>Contributor: Error 409
    else baseHash valid
        Service->>DB: INSERT INTO edit_requests (status='PENDING')
        Service->>DB: INSERT INTO proposed_facts
        Service-->>API: 201 Created (requestId)
        API-->>Contributor: { id: 142, status: "PENDING" }
    end

    Note over Contributor, Verifier: Independent Moderation Phase

    Verifier->>API: POST /api/v1/edit-requests/142/review (decision='APPROVED')
    API->>Service: review(142, decision, comment, verifierPrincipal)
    Service->>DB: SELECT FOR UPDATE edit_requests WHERE id=142
    alt Verifier is same as Contributor
        Service-->>API: 400 Bad Request (Self-Review Forbidden)
        API-->>Verifier: Error 400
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

### 4.1 Schema Evolution (Flyway V1 – V19)
The Qaryati relational schema is strictly managed by **19 Flyway migration scripts**:
- `V1` – `V9`: Base tables, initial localities, population records, historical events, landmarks, sources, and locality metadata.
- `V10`: Typed relational proposal tables (`proposed_villages`, `proposed_population`, `proposed_history`, `proposed_landmarks`, `proposed_names`) and `contribution_publications`.
- `V11` – `V12`: Arabic normalization functions and anchored search indexes.
- `V13` – `V15`: Data sharing tables, user versioning/activation auditing, and administrator credential reset trails.
- `V16`: Source provenance classification tiers (`PRIMARY`, `SECONDARY`, `TERTIARY`) and automated conflict tracking flags.
- `V17`: Indexed timestamps for rapid administrative timeline reporting.
- `V18`: Agricultural crop proposals (`proposed_agriculture`) and public facility proposals (`proposed_facilities`) (*Authored by AliFoq*).
- `V19`: **Trigram Generalized Inverted Indexes (`pg_trgm` GIN)** on normalized canonical and alias names for sub-millisecond substring searching (*Authored by AliFoq*).

### 4.2 Comprehensive Entity-Relationship Diagram (ERD)

```mermaid
erDiagram
    villages ||--o| locality_metadata : "has metadata"
    villages ||--o{ village_names : "has aliases"
    villages ||--o{ village_population : "has census records"
    villages ||--o{ village_history : "has historical events"
    villages ||--o{ village_landmarks : "has landmarks"
    villages ||--o{ village_sources : "cites"
    villages ||--o{ village_agriculture : "cultivates"
    villages ||--o{ village_facilities : "operates"
    villages ||--o{ locality_external_ids : "mapped to"

    sources ||--o{ village_sources : "cited by"
    sources ||--o{ village_names : "attests"
    sources ||--o{ village_population : "documents"
    sources ||--o{ village_history : "records"
    sources ||--o{ village_landmarks : "cites"
    sources ||--o{ source_classifications : "classified under"
    sources ||--o{ source_classification_history : "audit"

    app_users ||--o{ edit_requests : "submits"
    app_users ||--o{ edit_reviews : "moderates"
    app_users ||--o{ user_account_changes : "governed by"
    app_users ||--o{ user_sessions : "holds"

    edit_requests ||--o| edit_reviews : "receives decision"
    edit_requests ||--o| proposed_villages : "contains"
    edit_requests ||--o| proposed_population : "contains"
    edit_requests ||--o| proposed_history : "contains"
    edit_requests ||--o| proposed_landmarks : "contains"
    edit_requests ||--o| proposed_names : "contains"
    edit_requests ||--o| proposed_agriculture : "contains"
    edit_requests ||--o| proposed_facilities : "contains"
    edit_requests ||--o| contribution_publications : "publishes snapshot"

    quality_conflict_flags }o--|| villages : "flags discrepancy on"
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
- **Prohibition of Self-Review:** The review transaction explicitly verifies:
  $$\text{request}.\text{contributorId} \neq \text{reviewer}.\text{principalId}$$
  Attempting to review one's own proposal throws HTTP 400 Bad Request, even for users holding the `ADMIN` role.
- **Optimistic Concurrency Control:** Every proposal targeting an existing fact computes a deterministic hash of the existing record:
  $$\text{baselineHash} = \text{MD5}(\text{targetRecordValues})$$
  If a concurrent review commits changes between proposal creation and moderation, the baseline hash check fails with HTTP 409 Conflict, completely eliminating lost-update anomalies.

### 5.3 Automated Conflict Detection Engine
The `ConflictDetectionService` continuously monitors relational facts and detects anomalies:
- **Discrepant Year Population:** Identifies multiple population census records claimed for the exact same reference year with conflicting headcounts.
- **Date Anachronisms:** Flags historical milestones dated prior to established settlement foundations.
- **Unverified Identity Merges:** Prevents merging two distinct localities sharing the same name (*homonyms*).

---

## 6. Architectural Decision Records (ADR) Summary

The evolution of Qaryati's software architecture is governed by four formal Architectural Decision Records:

```mermaid
flowchart LR
    ADR1["ADR-001\nModular Monolith\n(Domain Boundaries)"] --> ADR2["ADR-002\nHuman Verification\n(Atomic Publication)"]
    ADR2 --> ADR3["ADR-003\nLocality Identity\n(Stable IDs vs Names)"]
    ADR3 --> ADR4["ADR-004\nTrigram Search\n(GIN Indexing)"]
```

1. **[ADR-001: Preserve One Transactional Backend with Domain Package Boundaries](file:///d:/uni%20projects/qaryati/qaryati-group11/docs/architecture/ADR-001-backend-architecture.md)**
   - *Decision:* Evolve into a modular monolith rather than microservices to avoid distributed transaction failures during multi-table publication.
2. **[ADR-002: Human Review Publishes Typed, Sourced Contributions Atomically](file:///d:/uni%20projects/qaryati/qaryati-group11/docs/architecture/ADR-002-information-verification.md)**
   - *Decision:* Enforce independent verification, typed category proposal tables, and locked correction baselines.
3. **[ADR-003: Locality IDs Define Identity; Names Support Discovery](file:///d:/uni%20projects/qaryati/qaryati-group11/docs/architecture/ADR-003-village-identity.md)**
   - *Decision:* `villages.id` is the immutable primary key. Homonymous localities remain separate rows. Added historical locality extension allowing null modern governorates for 1948 depopulated villages (*Extension authored by AliFoq*).
4. **[ADR-004: Trigram GIN Indexing for Fast Normalized Substring Search](file:///d:/uni%20projects/qaryati/qaryati-group11/docs/architecture/ADR-004-trigram-search-indexing.md)**
   - *Decision:* Deploy PostgreSQL `pg_trgm` GIN indexes (`V19`) on normalized Arabic/English names, reducing substring query times to $<5\text{ ms}$ (*Authored by AliFoq*).

---

## 7. Deliverable B Submission Verification Checklist

- [x] **Comprehensive Architecture Report:** Complete overview of system purpose, boundaries, and modular monolith design.
- [x] **Formal Technology Stack Justification:** Thorough side-by-side defense of Spring Boot (Java 25) vs. NestJS and Django across Maintainability, Security, Testability, Scalability, and Development Efficiency.
- [x] **Design Patterns Catalogued:** Detailed analysis of Strategy (OCP/SRP), Specification (Criteria queries), and Decorator (Resilient external port).
- [x] **Lifecycle Visualizations:** Mermaid state machine and sequence diagrams illustrating atomic four-eyes verification and baseline conflict checks.
- [x] **Database Design & ERD:** Complete 33-table schema analysis covering migrations V1 through V19.
- [x] **Data Verification Policy:** Formal documentation of source tiers (Primary/Secondary/Tertiary), anti-collusion rules, and conflict detection.
- [x] **Full ADR Collection:** Synthesized ADR-001, ADR-002, ADR-003, and ADR-004.
