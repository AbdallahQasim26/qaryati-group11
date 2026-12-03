# ADR-005: Bounded Read Caching, Session Caching, and API Rate Limiting

Status: Accepted
Date: 2026-11-27

V24 amendment, 2026-12-03. The authentication session cache described below was removed. Authenticated requests verify their opaque token against the indexed shared session table. Password changes and global sign-out must take effect on subsequent requests to any application instance, including Vercel instances. Public and external-evidence read caches remain available. The historical measurements in this ADR predate the amendment.

## Context

In our project, public endpoints such as `/api/v1/villages/map`, `/api/v1/villages/{id}/profile`, and `/api/v1/statistics/overview` receive most of the traffic. Before this change, every call to `/statistics/overview` ran several count and aggregate queries, every call to `/villages/{id}/profile` queried the database more than 12 times, and every authenticated API call queried `auth_sessions` joined with `app_users` even when the user was browsing page after page with the same cookie or bearer token. At the same time, public search, login, registration, and Wikidata proxy routes had no request quota protection against brute force or scraping bursts.

## Decision

We kept the architecture lightweight and self contained inside Spring Boot without adding Redis or external cache brokers, which fits a university modular monolith running with PostgreSQL.

1. Read caching (`CacheConfig` and `LocalityCacheEvictionListener`): We enabled Spring `@EnableCaching` backed by an in-memory `BoundedTtlCacheManager` with a 60 second TTL and a 512 entry cap per cache (`statisticsOverview`, `villageProfiles`, `mapDefault`, `villagesList`). Read caches skip uncommitted read write transactions (`@cacheGuard.shouldCache()`) so rolled back test transactions never leave synthetic test rows in shared memory. When a contribution is approved in `EditRequestService`, `LocalityPublishedEvent` clears `statisticsOverview`, `mapDefault`, `villagesList`, and the affected village entry in `villageProfiles` using `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`.
2. Authentication session cache (`SessionService`): We added a bounded 30 second TTL `ConcurrentHashMap` (up to 4,096 entries) keyed by SHA-256 token hash. Role updates, account deactivations in `AdminService`, logouts, and new logins evict entries immediately, and a 15 minute `@Scheduled` cleanup task deletes expired rows from `auth_sessions`.
3. Tiered rate limiting (`RateLimitingFilter`): We added a bounded fixed window counter filter (capped at 10,000 client keys) configured by `qaryati.rate-limit.*`. When enabled (for example in the `prod` profile), it enforces separate per minute limits for authentication writes, Wikidata evidence requests, and public read discovery endpoints, returning HTTP `429` with a `Retry-After` header and an RFC 7807 `ProblemDetail` body.

## Consequences

1. Positive: Repeated profile, statistics, map, and authenticated requests avoid repeated database round trips without adding external services to run locally.
2. Positive: `AFTER_COMMIT` event eviction and direct revocation hooks in `AdminService` prevent stale permissions or stale published facts from lingering.
3. Trade off: Because caches live in application memory, a multi instance deployment behind a load balancer would later need a shared cache such as Redis. For our single server architecture, bounded in-memory caches are easy to run, test, and reason about.
