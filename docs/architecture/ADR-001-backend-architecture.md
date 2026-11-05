# ADR-001: Preserve one transactional backend with domain package boundaries

Status: Accepted. Date: 2026-11-04.

## Context

The existing Spring Boot 4.1.1 / Java 21 application has working authentication,
public profiles, a PostgreSQL schema maintained by Flyway V1-V9, JPA read models
and JDBC review services. The milestone needs sourced fact proposals, review
conflict handling and an external evidence boundary. Rewriting these working
features or splitting publication across services creates unnecessary migration
and consistency risks.

## Decision

Evolve the package-oriented monolith into explicit domain ownership boundaries:
identity/published information (`village`, `village.details`, `locality`), review
and publication (`review`), sources, authentication, search/statistics reads and
external evidence integration. Retain controllers-to-services layering and shared
PostgreSQL transaction management. Use a port/adapter where external behavior is
variable and tests need deterministic substitution; do not wrap every class in
an interface.

The `EditRequestService` review transaction owns published data, source links,
terminal request status, review metadata and publication snapshots. It never
relies on a remote API to commit a decision. External evidence arrives as a
candidate for a person to assess. The importer remains an explicitly invoked
offline tool rather than a second public publication endpoint.

## Alternatives and consequences

| Alternative | Benefit | Reason not selected as the overall architecture |
| --- | --- | --- |
| Layer folders alone | Familiar, low abstraction overhead | Does not establish who owns identity, evidence and review invariants; layers are retained within meaningful package ownership |
| Full hexagonal rewrite | Strong substitution/isolation boundaries | Most current local repositories have no substitution need; a rewrite would add adapters without improving publication guarantees |
| Microservices | Independent release/scaling/teams | Adds network failures, distributed transactions, service auth and operational burden to a local university backend |

One process and one database simplify testing, atomic publication and local
running. The cost is that packages are not separately deployed or compiler
isolated. Shared schema evolution requires discipline. Future extraction should
start with an independent read/integration capability, not divide the atomic
review/publication operation prematurely.

## Evidence and follow-up

See [system architecture](../SYSTEM_ARCHITECTURE.md) for actual class/package
dependencies and sequence diagrams. PostgreSQL integration tests validate atomic
publication and races; [performance evidence](../PERFORMANCE.md) determines
whether scaling complexity is warranted. No deployment infrastructure was added.
