# Deliverable B — System architecture and technology choices

Advanced Software Engineering · Group 11 · Qaryati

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
```

## Key classes and patterns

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

The [catalog-checked ERD](../../ERD.md) is the complete ER diagram for Flyway V1–V20. `villages.id` identifies a locality, `village_names` stores alternate names, facts cite `sources`, and review/publication rows are tied to their request. V19 adds trigram indexes to the canonical and alternate normalized names; V20 adds domain completeness and read indexes. Review snapshots use JSONB while published facts have typed tables and foreign keys.

[Requirements traceability](REQUIREMENTS_TRACEABILITY.md) links claims to code, API contracts, constraints and tests. [Performance report](../../PERFORMANCE.md) gives measured workloads and limitations. [Deliverable A](../A_API_DOCUMENTATION/apidog-import-guide.md) gives the API demonstration steps. [Arabic defense guide](../../ACADEMIC_DEFENSE_AR.md) includes the demo and discussion questions.

[ADR-001 — Monolith](../../architecture/ADR-001-backend-architecture.md) · [ADR-002 — Verification](../../architecture/ADR-002-information-verification.md) · [ADR-003 — Stable identity](../../architecture/ADR-003-village-identity.md) · [ADR-004 — Search indexing](../../architecture/ADR-004-trigram-search-indexing.md)
