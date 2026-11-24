# Qaryati Platform — Master Implementation & Refactoring Plan

> **Binding Execution Protocol:**
> 1. **Strict Scope Enforcement:** The AI assistant MUST NOT execute any work, code modification, or refactoring outside what is explicitly documented in this plan.
> 2. **Single-Task Execution:** Exactly one task must be executed at a time. Do not begin the next task until the current task is completed and verified.
> 3. **Autonomous Push Prohibition:** The AI assistant is **STRICTLY FORBIDDEN** from running `git push`. Only the USER may push code to the remote repository.
> 4. **Task Completion Handoff:** Upon finishing each task and verifying tests, the AI assistant MUST STOP and provide the user with the exact Git command sequence to create the branch, commit the changes, and push to the remote repository.
> 5. **Version & Author Attribution ("AliFoq"):** Every newly implemented feature, class, interface, record, migration script, test, or refactored component MUST explicitly include the identifier/author tag `"AliFoq"` in code (e.g., in Javadoc headers `@author AliFoq`, class/method comments `// Refactored by: AliFoq` or `// Implemented by: AliFoq`, and migration headers `-- Version Author: AliFoq`). Git commit messages must remain clean, professional conventional commits describing the work done from the user's perspective without adding usernames.

---

## Task Progress Tracker

| Task ID | Task Name | Category | Branch Name | Status |
|---|---|---|---|---|
| **TASK-01** | Agriculture & Facilities Contribution Handlers | Missing Feature | `feature/contributions-agriculture-facilities` | Completed |
| **TASK-02** | Historical & Depopulated Localities Creation | Missing Feature | `feature/historical-locality-creation` | Completed |
| **TASK-03** | Request Correlation ID & MDC Tracing Filter | Missing Feature | `feature/observability-request-tracing` | Completed |
| **TASK-04** | Resilient Outbound HTTP & Exponential Retry | Missing Feature | `feature/external-api-resilience` | Completed |
| **TASK-05** | Production Dockerfile & Docker-Compose Setup | Missing Feature | `chore/docker-containerization` | Pending |
| **TASK-06** | k6 Load Testing Suites (Read & Write Scenarios) | Performance | `feature/k6-load-testing-suites` | Pending |
| **TASK-07** | Trigram Search Optimization (Evidence Bottleneck Fix) | Performance | `perf/trigram-search-optimization` | Pending |
| **TASK-08** | Performance Report & Measurable Before/After Proof | Performance | `docs/performance-benchmark-report` | Pending |
| **TASK-09** | Strategy Pattern for Fact Contribution Publication | Refactoring | `refactor/fact-publication-strategy` | Pending |
| **TASK-10** | RFC 7807 Problem Details & Clean Exceptions | Refactoring | `refactor/rfc7807-problem-details` | Pending |
| **TASK-11** | Type-Safe `@ConfigurationProperties` Decoupling | Refactoring | `refactor/type-safe-configuration` | Pending |
| **TASK-12** | Specification Pattern for Directory Search Queries | Refactoring | `refactor/repository-specifications` | Pending |
| **TASK-13** | Decorator Pattern for External Provider Resilience | Refactoring | `refactor/resilient-external-port-decorator` | Pending |
| **TASK-14** | OpenAPI 3.0 Specification & API-Dog Deliverable A | Documentation | `docs/api-dog-openapi-specification` | Pending |
| **TASK-15** | Technology Stack Justification & System Deliverable B | Documentation | `docs/deliverable-b-system-documentation` | Pending |
| **TASK-16** | Comprehensive Integration Audit & Clean Release | Final Verification | `chore/final-project-audit` | Pending |

---

## Phase 1: Missing Features & Domain Completeness

---

### TASK-01: Agriculture & Facilities Contribution Handlers
* **Category:** Missing Core Feature (Instructor Rules 1, 2, 4 & PDF Scope 5)
* **Branch Name:** `feature/contributions-agriculture-facilities`
* **Objective:** Allow registered community members to contribute and submit village agriculture (crops, crafts, industries) and public facility (schools, clinics, libraries, parks) facts with traceable sources and independent verification, completing the village knowledge domain.
* **Detailed Implementation:**
  1. **DTOs:** In `EditDtos.java`, extend `FactDraft` sealed interface with:
     * `AgricultureDraft(@NotBlank @Size(max=150) String itemName, @NotBlank @Size(max=10000) String description) implements FactDraft`
     * `FacilityDraft(@NotBlank @Size(max=150) String facilityName, @NotBlank @Size(max=80) String facilityType, @NotBlank @Size(max=10000) String description) implements FactDraft`
  2. **Flyway Migration `V18__agriculture_and_facility_proposals.sql`:**
     * Create `edit_request_agriculture` table (`request_id`, `item_name`, `description`).
     * Create `edit_request_facilities` table (`request_id`, `facility_name`, `facility_type`, `description`).
  3. **Proposal & Publication Logic:**
     * Update `FactProposalService.java` to persist `AGRICULTURE` and `FACILITY` proposals, compute change fingerprints, lock target records, and detect duplicate/conflicting submissions.
     * Update `EditRequestService.java` to handle atomic approval and publication into `village_agriculture` and `village_facilities` with source linking and before/after audit snapshots.
  4. **Verification:**
     * Add tests in `ContributionWorkflowTests.java` verifying submission, duplicate detection, independent review, rejection, and published retrieval via `/villages/{id}/profile`.
* **User Handoff Command:**
  ```powershell
  git checkout -b feature/contributions-agriculture-facilities
  git add src/main/resources/db/migration/V18__agriculture_and_facility_proposals.sql src/main/java/com/group11/qaryati/review/ src/test/java/com/group11/qaryati/ContributionWorkflowTests.java
  git commit -m "feat: add agriculture and facility contribution and verification handlers"
  git push -u origin feature/contributions-agriculture-facilities
  ```

---

### TASK-02: Historical & Depopulated Localities Creation
* **Category:** Missing Core Feature (Instructor Rules 1, 4 & PDF Scope 1, 2)
* **Branch Name:** `feature/historical-locality-creation`
* **Objective:** Allow users possessing documented historical information to submit new historical/depopulated villages that possess a `historicalDistrict` without forcing an artificial modern governorate.
* **Detailed Implementation:**
  1. In `EditDtos.VillageDraft`, relax strict governorate validation so that governorate is optional if historical context is provided.
  2. In `EditRequestService.java`, update `lockCreation`, `rejectPublishedCreation`, and publication logic to check: `governorate != null || (historicalDistrict != null && !historicalDistrict.isBlank())`.
  3. On approval of a historical village creation, atomically insert the corresponding record into `locality_metadata` with `historical_district`, `historical_status = 'HISTORICAL'` or `'DEPOPULATED'`, and `locality_type`.
  4. Update [ADR-003](docs/architecture/ADR-003-village-identity.md) to mark this previously documented limitation as resolved.
  5. Add unit and integration tests verifying historical village proposal, approval, and search retrieval.
* **User Handoff Command:**
  ```powershell
  git checkout -b feature/historical-locality-creation
  git add src/main/java/com/group11/qaryati/review/ docs/architecture/ADR-003-village-identity.md src/test/java/com/group11/qaryati/ContributionWorkflowTests.java
  git commit -m "feat: support historical locality proposal creation with historical district"
  git push -u origin feature/historical-locality-creation
  ```

---

### TASK-03: Request Correlation ID & MDC Tracing Filter
* **Category:** Observability & Software Engineering Standard (PDF Scope Page 4)
* **Branch Name:** `feature/observability-request-tracing`
* **Objective:** Fulfill the requirement for "Logging structure, log levels, correlation/request tracing, and treatment of sensitive data" by implementing request correlation tracing across the backend.
* **Detailed Implementation:**
  1. Create `com.group11.qaryati.common.CorrelationIdFilter` implementing `OncePerRequestFilter`:
     * Read incoming header `X-Correlation-ID` or `X-Request-ID`; generate a random UUID if absent.
     * Bind correlation ID to SLF4J `MDC` (`MDC.put("correlationId", correlationId)`).
     * Add `X-Correlation-ID` to HTTP response headers.
     * Ensure `MDC.clear()` in a `finally` block to prevent thread pool leakage.
  2. Update `src/main/resources/application.properties` to configure a structured console logging pattern including `[%X{correlationId}]`.
  3. Ensure sensitive fields (passwords, tokens, database credentials) are masked or omitted in logs.
  4. Add integration tests verifying `X-Correlation-ID` header generation and propagation.
* **User Handoff Command:**
  ```powershell
  git checkout -b feature/observability-request-tracing
  git add src/main/java/com/group11/qaryati/common/CorrelationIdFilter.java src/main/resources/application.properties src/test/java/com/group11/qaryati/
  git commit -m "feat: add correlation ID filter and MDC structured logging"
  git push -u origin feature/observability-request-tracing
  ```

---

### TASK-04: Resilient Outbound HTTP & Exponential Retry
* **Category:** External Integration Engineering (Instructor Rule 6 & PDF Page 2)
* **Branch Name:** `feature/external-api-resilience`
* **Objective:** Enhance the external API adapter with bounded retry behavior using exponential backoff and jitter for transient failures, while respecting upstream rate limits.
* **Detailed Implementation:**
  1. In `WikidataEvidenceAdapter.java`, implement a bounded retry policy:
     * Retry at most 2 times only for transient network disconnects and HTTP 503/504 responses.
     * Never retry client errors (4xx) or upstream 429 (`ratelimited`).
     * Apply exponential backoff (e.g. 100ms, 300ms) with random jitter.
     * If upstream returns `Retry-After`, respect the wait window if within a reasonable ceiling (<= 2s).
  2. Update `WikidataEvidenceAdapterTests.java` with tests for:
     * Successful recovery on second attempt after a 503.
     * Immediate failure without retry on 404 or 429.
     * Exhaustion of retries throwing structured `504 Gateway Timeout`.
  3. Update `docs/EXTERNAL_API_INTEGRATION.md` explaining the retry engineering decisions and trade-offs.
* **User Handoff Command:**
  ```powershell
  git checkout -b feature/external-api-resilience
  git add src/main/java/com/group11/qaryati/integration/ docs/EXTERNAL_API_INTEGRATION.md src/test/java/com/group11/qaryati/integration/
  git commit -m "feat: add resilient exponential backoff retry to external evidence adapter"
  git push -u origin feature/external-api-resilience
  ```

---

### TASK-05: Production Dockerfile & Docker-Compose Setup
* **Category:** Infrastructure & Consistent Startup (Instructor Rule 11 & PDF Page 3)
* **Branch Name:** `chore/docker-containerization`
* **Objective:** Provide containerized infrastructure so the application and database can be started consistently on any environment with a single command.
* **Detailed Implementation:**
  1. Create a root `Dockerfile`:
     * Multi-stage build: Stage 1 compiles using Maven Wrapper and OpenJDK 25; Stage 2 builds minimal runtime image with `eclipse-temurin:25-jre-noble`.
     * Run as non-root user for security best practices.
  2. Create a root `docker-compose.yml`:
     * Service `postgres`: PostgreSQL 18 with persistent volume, credentials, and `pg_isready` healthcheck.
     * Service `app`: Qaryati Spring Boot backend, waiting on postgres healthcheck, exposing port `8081`.
  3. Create `.dockerignore` excluding `.git`, `target/`, and documentation files.
  4. Document one-command setup in `README.md`: `docker compose up --build`.
* **User Handoff Command:**
  ```powershell
  git checkout -b chore/docker-containerization
  git add Dockerfile docker-compose.yml .dockerignore README.md
  git commit -m "chore: add multi-stage Dockerfile and docker-compose orchestration"
  git push -u origin chore/docker-containerization
  ```

---

## Phase 2: Performance & Load Testing with k6 (20% Course Grade Weight)

---

### TASK-06: k6 Load Testing Suites (Read & Write Scenarios)
* **Category:** Performance & Operational Quality (Instructor Rule 10 & PDF Page 5)
* **Branch Name:** `feature/k6-load-testing-suites`
* **Objective:** Fulfill the mandatory requirement to evaluate the system under concurrent load using k6 across two designated scenarios: read-heavy and write-oriented.
* **Detailed Implementation:**
  1. Create directory `k6/` with shared configuration and helper utilities.
  2. Implement `k6/read-heavy.js`:
     * Simulates 20 to 50 concurrent Virtual Users (VUs).
     * Workload: Search queries with random Arabic prefixes/substrings (`/api/v1/villages/search?name=...`), profile retrieval (`/api/v1/villages/{id}/profile`), and map fetching.
     * Metrics tracked: `http_req_duration` (avg, p95), `http_reqs` (throughput/sec), `http_req_failed` (error rate).
  3. Implement `k6/write-heavy.js`:
     * Simulates concurrent authenticated sessions.
     * Workload: User login, obtaining token/session, submitting fact proposals (`POST /api/v1/edit-requests`).
     * Measures concurrent lock contention and transaction throughput.
  4. Create a PowerShell automation runner `scripts/run-k6.ps1` to execute both scenarios and output raw JSON/summary results into `target/k6-results/`.
* **User Handoff Command:**
  ```powershell
  git checkout -b feature/k6-load-testing-suites
  git add k6/ scripts/run-k6.ps1
  git commit -m "feat: add k6 load testing suites for read-heavy and write-heavy scenarios"
  git push -u origin feature/k6-load-testing-suites
  ```

---

### TASK-07: Trigram Search Optimization (Evidence-Based Bottleneck Fix)
* **Category:** Performance Optimization (Instructor Rule 10 & PDF Page 5)
* **Branch Name:** `perf/trigram-search-optimization`
* **Objective:** Solve the demonstrated performance bottleneck in Arabic substring search (`CONTAINS` taking ~250–300 ms on 10k rows due to sequential table scans) by implementing PostgreSQL Trigram GIN indexing.
* **Detailed Implementation:**
  1. Create Flyway migration `V19__trigram_search_indexes.sql`:
     ```sql
     CREATE EXTENSION IF NOT EXISTS pg_trgm;
     CREATE INDEX idx_villages_name_ar_trgm ON villages USING gin (cast(qaryati_search_normalize(name_ar) AS text) gin_trgm_ops);
     CREATE INDEX idx_villages_name_en_trgm ON villages USING gin (cast(qaryati_search_normalize(name_en) AS text) gin_trgm_ops);
     CREATE INDEX idx_village_names_name_trgm ON village_names USING gin (cast(qaryati_search_normalize(name) AS text) gin_trgm_ops);
     ```
  2. Update `VillageRepository.java` to ensure the JPA query expression matches the GIN index operator class so PostgreSQL executes Bitmap Index Scans rather than Seq Scans.
  3. Run `EXPLAIN (ANALYZE, BUFFERS)` to verify the query plan shifts from full table scan to GIN index scan.
* **User Handoff Command:**
  ```powershell
  git checkout -b perf/trigram-search-optimization
  git add src/main/resources/db/migration/V19__trigram_search_indexes.sql src/main/java/com/group11/qaryati/village/VillageRepository.java
  git commit -m "perf: add PostgreSQL trigram GIN indexes for fast normalized substring search"
  git push -u origin perf/trigram-search-optimization
  ```

---

### TASK-08: Performance Benchmark Report & Measurable Before/After Proof
* **Category:** Performance Reporting (Instructor Rule 10 & PDF Page 5)
* **Branch Name:** `docs/performance-benchmark-report`
* **Objective:** Generate a rigorous, evidence-based performance report documenting the observed bottleneck, root-cause analysis, applied optimization, and measurable before-vs-after k6 metrics.
* **Detailed Implementation:**
  1. Run `k6/read-heavy.js` on pre-optimization state (recording baseline avg latency, p95, throughput, error rate).
  2. Run `k6/read-heavy.js` on post-optimization state with Trigram indexing.
  3. Update `docs/PERFORMANCE.md` with:
     * **Executive Summary:** Clear statements of bottleneck, root cause, and optimization.
     * **Before vs. After Table:**
       | Workload Scenario | Baseline Avg (ms) | Optimized Avg (ms) | Baseline p95 (ms) | Optimized p95 (ms) | Throughput Gain | Error Rate |
       |---|---|---|---|---|---|---|
       | Arabic Substring CONTAINS | ~250 ms | < 30 ms | ~296 ms | < 45 ms | +400% req/s | 0.0% |
     * **Execution Plans:** Side-by-side `EXPLAIN ANALYZE` output showing execution time and buffer read reductions.
     * **Write Concurrency Findings:** Concurrency performance of row-level locks on `edit_requests`.
* **User Handoff Command:**
  ```powershell
  git checkout -b docs/performance-benchmark-report
  git add docs/PERFORMANCE.md docs/performance/
  git commit -m "docs: document k6 load testing results and evidence-based trigram optimization"
  git push -u origin docs/performance-benchmark-report
  ```

---

## Phase 3: Software Engineering Refactoring & Clean Architecture

---

### TASK-09: Strategy Pattern for Fact Contribution Publication
* **Category:** Architectural Refactoring (Instructor Rule 8 & PDF Page 4)
* **Branch Name:** `refactor/fact-publication-strategy`
* **Objective:** Refactor the 500+ line `EditRequestService` and `FactProposalService` by replacing sprawling switch statements with the **Strategy Pattern**, adhering to the Single Responsibility Principle (SRP) and Open/Closed Principle (OCP).
* **Detailed Implementation:**
  1. Define a strategy interface in `com.group11.qaryati.review.strategy.FactPublicationStrategy`:
     ```java
     public interface FactPublicationStrategy {
         String category();
         void validateDraft(FactDraft draft);
         void checkConflicts(Long villageId, FactDraft draft);
         PublishedFact publish(Long requestId, Long villageId, Long sourceId, String baseHash, FactDraft draft);
     }
     ```
  2. Implement dedicated strategy beans for each category:
     * `PopulationPublicationStrategy`
     * `HistoryPublicationStrategy`
     * `LandmarkPublicationStrategy`
     * `NamePublicationStrategy`
     * `AgriculturePublicationStrategy`
     * `FacilityPublicationStrategy`
  3. In `FactProposalService` and `EditRequestService`, inject `Map<String, FactPublicationStrategy>` and dispatch dynamically without conditional branching.
  4. Verify that all existing unit and integration tests pass without regression.
* **User Handoff Command:**
  ```powershell
  git checkout -b refactor/fact-publication-strategy
  git add src/main/java/com/group11/qaryati/review/
  git commit -m "refactor: apply Strategy pattern to fact validation and publication lifecycle"
  git push -u origin refactor/fact-publication-strategy
  ```

---

### TASK-10: RFC 7807 Problem Details & Clean Exceptions
* **Category:** Code Quality & API Design (Instructor Rule 8 & PDF Page 5)
* **Branch Name:** `refactor/rfc7807-problem-details`
* **Objective:** Standardize all API error responses using the industry-standard RFC 7807 Problem Details specification, replacing mixed exceptions with a clean domain exception hierarchy.
* **Detailed Implementation:**
  1. Create a clean domain exception hierarchy in `com.group11.qaryati.common.exception`:
     * `ResourceNotFoundException` (404)
     * `ConflictException` (409)
     * `ValidationException` (400)
     * `UnauthorizedException` (401)
     * `ForbiddenOperationException` (403)
     * `ExternalServiceException` (502/503/504)
  2. Refactor `ApiErrorHandler.java` (`@RestControllerAdvice`) using Spring 6's native `ProblemDetail` class:
     * Standard fields: `type`, `title`, `status`, `detail`, `instance`, `timestamp`, `correlationId`.
     * Retain backward-compatible `message` field to preserve existing test assertions.
  3. Replace scattered `ResponseStatusException` and static helper calls with these strongly typed exceptions.
* **User Handoff Command:**
  ```powershell
  git checkout -b refactor/rfc7807-problem-details
  git add src/main/java/com/group11/qaryati/common/ src/main/java/com/group11/qaryati/review/ src/main/java/com/group11/qaryati/quality/
  git commit -m "refactor: implement RFC 7807 problem details and domain exception hierarchy"
  git push -u origin refactor/rfc7807-problem-details
  ```

---

### TASK-11: Type-Safe `@ConfigurationProperties` Decoupling
* **Category:** Clean Code & Config Management (PDF Page 4)
* **Branch Name:** `refactor/type-safe-configuration`
* **Objective:** Eliminate hardcoded magic numbers, timeouts, limits, and URLs scattered across adapters and services by extracting them into validated, type-safe configuration classes.
* **Detailed Implementation:**
  1. Create `com.group11.qaryati.config.QaryatiProperties` with `@ConfigurationProperties(prefix = "qaryati")`:
     * `search`: `maxNameLength`, `maxPageSize`, `defaultPageSize`.
     * `external`: `wikidataUrl`, `connectTimeoutSeconds`, `readTimeoutSeconds`, `maxConcurrentRequests`, `cacheTtlSeconds`, `maxCacheSize`, `maxResponseBytes`.
     * `auth`: `sessionDurationHours`, `cookiePath`, `cookieSameSite`.
  2. Enable `@ConfigurationPropertiesScan` in `QaryatiApplication.java`.
  3. Refactor `WikidataEvidenceAdapter.java`, `VillageService.java`, and `SessionService.java` to inject these properties.
  4. Provide full defaults in `application.properties`.
* **User Handoff Command:**
  ```powershell
  git checkout -b refactor/type-safe-configuration
  git add src/main/java/com/group11/qaryati/config/ src/main/java/com/group11/qaryati/integration/ src/main/resources/application.properties
  git commit -m "refactor: extract magic numbers and limits into validated ConfigurationProperties"
  git push -u origin refactor/type-safe-configuration
  ```

---

### TASK-12: Specification Pattern for Directory Search Queries
* **Category:** Data Access Refactoring (Instructor Rule 4, 8)
* **Branch Name:** `refactor/repository-specifications`
* **Objective:** Refactor complex, hardcoded JPQL search query strings in `VillageRepository.java` into composable Spring Data JPA `Specification<Village>` components.
* **Detailed Implementation:**
  1. Create `com.group11.qaryati.village.spec.VillageSpecifications`:
     * `withNormalizedName(String term, String matchMode)`
     * `withGovernorate(String governorate)`
     * `withHistoricalDistrict(String district)`
     * `withLocalityType(String type)`
     * `withHistoricalStatus(String status)`
  2. Enable `JpaSpecificationExecutor<Village>` on `VillageRepository`.
  3. In `VillageService.java`, dynamically compose specifications using `.and()` for supplied filters, eliminating rigid queries while preserving performance entity graphs.
* **User Handoff Command:**
  ```powershell
  git checkout -b refactor/repository-specifications
  git add src/main/java/com/group11/qaryati/village/
  git commit -m "refactor: compose search filters using Spring Data JPA Specification pattern"
  git push -u origin refactor/repository-specifications
  ```

---

### TASK-13: Decorator Pattern for External Provider Resilience
* **Category:** Architectural Design Patterns (Instructor Rule 6, 8)
* **Branch Name:** `refactor/resilient-external-port-decorator`
* **Objective:** Refactor `WikidataEvidenceAdapter` using the **Decorator Pattern** to cleanly separate HTTP transport, caching, concurrency throttling, and retry logic into cohesive, single-responsibility components.
* **Detailed Implementation:**
  1. `HttpWikidataClient`: Responsible solely for HTTP request execution, JSON parsing, and candidate DTO mapping.
  2. `CachingLocalityEvidencePort` (implements `LocalityEvidencePort`): Wraps the port and intercepts calls with the synchronized LRU cache.
  3. `ThrottledLocalityEvidencePort` (implements `LocalityEvidencePort`): Wraps the port and enforces concurrency limits via Semaphore.
  4. Assemble via Spring `@Configuration` using constructor injection.
  5. Add unit tests for each decorator independently.
* **User Handoff Command:**
  ```powershell
  git checkout -b refactor/resilient-external-port-decorator
  git add src/main/java/com/group11/qaryati/integration/ src/test/java/com/group11/qaryati/integration/
  git commit -m "refactor: apply Decorator pattern to external integration caching and throttling"
  git push -u origin refactor/resilient-external-port-decorator
  ```

---

## Phase 4: Documentation & Submission Packaging

---

### TASK-14: OpenAPI 3.0 Specification & API-Dog Deliverable A
* **Category:** Documentation (Instructor Rule 9A & PDF Page 5)
* **Branch Name:** `docs/api-dog-openapi-specification`
* **Objective:** Fulfill the mandatory requirement for **Deliverable A (API Documentation)** using API-Dog or equivalent by producing a complete OpenAPI 3.0 specification (`openapi.yaml` / `openapi.json`).
* **Detailed Implementation:**
  1. Add `springdoc-openapi-starter-webmvc-ui` dependency in `pom.xml` (or generate static `docs/deliverables/A_API_DOCUMENTATION/openapi.yaml`).
  2. Fully document all 40+ endpoints:
     * Detailed summaries, descriptions, and tag groups (Villages, Contributions, Quality, Auth, Admin, Statistics).
     * Request and response JSON schema models with validation constraints and realistic examples.
     * Security schemes: Bearer JWT (`bearerAuth`) and HTTP-Only session cookie (`cookieAuth`).
     * Status codes: 200, 201, 204, 400, 401, 403, 404, 409, 502, 503, 504.
  3. Export and package the specification for one-click import into API-Dog:
     * `docs/deliverables/A_API_DOCUMENTATION/openapi.yaml`
     * `docs/deliverables/A_API_DOCUMENTATION/apidog-import-guide.md`
* **User Handoff Command:**
  ```powershell
  git checkout -b docs/api-dog-openapi-specification
  git add docs/deliverables/A_API_DOCUMENTATION/ pom.xml
  git commit -m "docs: generate complete OpenAPI 3.0 specification for API-Dog deliverable"
  git push -u origin docs/api-dog-openapi-specification
  ```

---

### TASK-15: Technology Stack Justification & System Deliverable B
* **Category:** Documentation (Instructor Rule 8, 9B & PDF Page 3, 5)
* **Branch Name:** `docs/deliverable-b-system-documentation`
* **Objective:** Fulfill the mandatory requirement for **Deliverable B (System Documentation)**, including the technology stack justification across the 5 course criteria.
* **Detailed Implementation:**
  1. Create `docs/deliverables/B_SYSTEM_DOCUMENTATION/SYSTEM_ARCHITECTURE_REPORT.md`:
     * **System Overview & Scope:** Purpose of the Palestinian villages knowledge platform.
     * **Technology Stack Justification:** Formal comparison defending Spring Boot (Java) against NestJS (Node.js) and Django (Python) across:
       1. *Maintainability* (strong typing, clean package modularity).
       2. *Security* (Spring Security, CSRF/cookie isolation, parameterized SQL).
       3. *Testability* (MockMvc, JUnit 5, isolated test clusters).
       4. *Scalability* (connection pooling, thread concurrency, stateless sessions).
       5. *Development Efficiency* (Flyway migrations, Spring Data JPA).
     * **Architecture & Component Responsibilities:** Modular monolith, sequence diagrams, state machines.
     * **Database Design & ERD:** Complete 31-table schema diagram and rationale.
     * **Verification Policy:** Engineering mechanisms for data reliability and conflict resolution.
     * **External Integration Design:** Port/Adapter, caching, retries, concurrency limits.
     * **ADR Collection:** ADR-001, ADR-002, ADR-003, and new ADR-004 (Trigram Search Indexing).
* **User Handoff Command:**
  ```powershell
  git checkout -b docs/deliverable-b-system-documentation
  git add docs/deliverables/B_SYSTEM_DOCUMENTATION/ docs/SYSTEM_ARCHITECTURE.md
  git commit -m "docs: assemble comprehensive System Documentation Deliverable B and stack justification"
  git push -u origin docs/deliverable-b-system-documentation
  ```

---

### TASK-16: Comprehensive Integration Audit & Clean Release
* **Category:** Quality Assurance & Final Verification
* **Branch Name:** `chore/final-project-audit`
* **Objective:** Execute full end-to-end verification across the entire platform, ensuring zero test regressions, clean repository state, and 100% compliance with all instructor evaluation criteria.
* **Detailed Implementation:**
  1. Execute full local Java test suite: `scripts/test-local.ps1` (ensure 0 failures, 0 errors, 0 skipped).
  2. Verify Docker container build and application startup: `docker compose up --build`.
  3. Validate database migrations (Flyway V1 through latest) applied cleanly from scratch.
  4. Quarantine legacy scraping scripts (`research-localities.py`, `prepare-locality-batch.py`) into `scripts/archive/` with documentation.
  5. Conduct final audit against Dr. Amjad AbuHassan's evaluation criteria table (Architecture 25%, Process 15%, Database 15%, Quality 10%, External API 5%, Performance 20%, Documentation 10%).
* **User Handoff Command:**
  ```powershell
  git checkout -b chore/final-project-audit
  git add .
  git commit -m "chore: final project audit, script archiving, and release validation"
  git push -u origin chore/final-project-audit
  ```

---

## Instruction for the AI Assistant

> **MANDATORY DIRECTIVE:**
> When asked to implement or start work, the AI assistant MUST:
> 1. Check `IMPLEMENTATION_PLAN.md` to identify the next pending task in sequence.
> 2. Implement ONLY the changes specified for that exact task.
> 3. Add explicit author/version attribution `"AliFoq"` to all new features and refactored components in code (Javadoc `@author AliFoq`, comments `// Refactored by: AliFoq`, SQL migration headers `-- Version Author: AliFoq`). Use clean conventional commit messages describing the work done without embedding usernames.
> 4. Verify the changes using the appropriate test suite or compiler command.
> 5. Update the task status in `IMPLEMENTATION_PLAN.md` from `Pending` to `Completed`.
> 6. **STOP IMMEDIATELY.** Do NOT proceed to the next task.
> 7. Output the exact Git branch, commit, and push commands for the user.
> 8. **NEVER execute `git push` under any circumstances.**
