# ADR-002: Human review publishes typed, sourced contributions atomically

Status: Accepted. Date: 2026-11-04.

## Context

Existing `edit_requests` and unique `edit_reviews` already implement PENDING to
APPROVED/REJECTED for identity drafts. They prohibit self-review, lock requests
and detect stale village hashes. The central academic use case additionally
requires sourced population/history/landmark/name facts and traceability of
published corrections. A URL's syntax cannot establish factual truth.

## Decision

Extend the existing lifecycle instead of adding a competing contribution system.
Store typed proposal values in category-specific tables and retain existing
identity JSON compatibility. Facts target an exact locality ID. Separate
structural/domain/evidence checks from the verifier's factual assessment.

An active VISITOR, EDITOR, VERIFIER or ADMIN may submit. Every fact submission
requires evidence. Legacy identity submissions by EDITOR or ADMIN may defer
evidence until approval. A different VERIFIER or ADMIN reviews, with a
nonblank reason for either decision. Rejection leaves published facts intact.
Approval rechecks role, request state, evidence, duplicates and the locked correction baseline. A single
transaction writes the fact, source attribution/link, publication before/after
snapshot, terminal status and unique reviewer decision. A second terminal
decision returns 409. The request's row lock serializes approve/approve and
approve/reject races; published-row checks protect different corrections to the
same fact. No remote provider is called while these locks are held.

V10 adds relational proposal tables and `contribution_publications`; it does not
change the villages row shape that legacy hashes depend on. Audit JSON records
what changed; approved facts remain normalized relational records. Existing
requests and imported/seeded facts are preserved without fabricating review
history.

## Alternatives and consequences

Automatic publication after URL validation was rejected: it confuses structural
validity with evidence supporting a claim. Independent fact-specific review
workflows were rejected because permissions, races and audit rules would diverge.
A universal arbitrary JSON payload was rejected for new facts because it weakens
typed constraints and makes persistence/publication harder to reason about.
Additional DRAFT/CHANGES_REQUESTED states have no required use case and are not
introduced.

Human review creates a deliberate throughput limit and cannot guarantee historical
truth. Duplicate/conflict detection is conservative, not a semantic fact checker.
Stored snapshots are retained through the API/service but are not protected from
a privileged database administrator. See [verification policy](../VERIFICATION_POLICY.md)
for evidence requirements, exact transitions and limitations and [schema](../ERD.md)
for the actual guarantees of foreign/unique/check constraints.
