# Information verification policy

Implemented by `EditRequestService`, `FactProposalService`, `EvidenceService`,
`EditDtos`, the security filter chain and V10. This policy distinguishes valid
structure, consistent records, traceable evidence and human assessment of truth.
A URL, Wikidata revision or syntactically valid contribution never proves a claim.

## Actors and lifecycle

Any registered VISITOR, EDITOR, VERIFIER or ADMIN can submit with evidence. A different VERIFIER or ADMIN reviews. Self-review is
forbidden even for administrators; an administrator who contributes must obtain
another eligible review. VISITOR accounts cannot review, publish or administer roles. The
authenticated contributor/reviewer IDs come from the session, not request JSON.
Current database roles are locked `FOR SHARE` until the mutation transaction ends,
so a revoked role captured earlier cannot authorize publication.
Contribution service calls also bind their actor/owner argument to the authenticated
security context. Private detail and pending-queue reads recheck current database
roles, rather than trusting a previously captured reviewer role.

```mermaid
stateDiagram-v2
    [*] --> PENDING: validated submission and evidence persistence
    PENDING --> APPROVED: independent authorized review and atomic publication
    PENDING --> REJECTED: independent authorized review with reason
    APPROVED --> [*]
    REJECTED --> [*]
```

There is no draft, auto-approval, delete, reopen or edit-after-submission state.
`PENDING` means submitted and waiting for human review. A stale/conflicting
approval returns 409 and leaves the request pending; it can still be rejected.
A contributor submits a new corrected proposal after rejection. Terminal requests
cannot be reviewed twice; repeated HTTP review calls return 409, not another write.

## 1. Structural validation

Bean validation runs at HTTP boundaries and again in the contribution service.
Fact categories use a closed Jackson type discriminator (`category`), separate
record DTOs and separate relational proposal tables. Arbitrary fact JSON and
unsupported categories are refused. Supplying both `draft` and `fact` is invalid.

* `POPULATION`: nonnegative count; year 1800–2200; explicit observation type
  CENSUS/ESTIMATE/PROJECTION/UNKNOWN; optional notes up to 10,000 characters.
* `HISTORY`: required title (220) and description (10,000); optional year
  -10000–2200. A missing year means undated, not an inferred date.
* `LANDMARK`: required name (200), category (80), description (10,000).
* `ALTERNATIVE_NAME`: required name (180), language ar/en, and
  FORMER/ALTERNATIVE/TRANSLITERATION. CURRENT is an identity edit, not an alias.
* Identity drafts retain existing name/coordinate/length rules. A historical
  locality with documented district/status may retain its null governorate;
  CREATE and current identities require a governorate.

The upper population year accommodates projections and matches existing schema.
The domain layer permits future population years only for PROJECTION and refuses
future historical events (relative to the current UTC year), on both submission
and publication. Reviewers assess method and reference period. Coordinates are
range-validated and never invented. Identity coordinates must be supplied as a pair
(or both omitted); this is checked again when publishing older pending drafts.
Fractional JSON values for IDs, counts and years are rejected, never truncated.

## 2. Domain consistency and identity

Facts require an exact `villageId`. The service never looks up a target by name.
Homonymous localities remain distinct. ADD_FACT has no target/baseline;
CORRECT_FACT requires a published `targetRecordId` from the same locality and
category. Its MD5 row baseline is captured at submission; an optional supplied
`baseHash` must match then. Approval compares the baseline again under locks.
The baseline is a change detector, not a password or proof of authenticity.

Corrections update that published fact's ID and preserve before/after snapshots.
An unchanged correction is refused. A CURRENT Arabic name cannot be corrected as
an alias: use a village UPDATE, retaining the village ID. Alias addition does not
replace canonical names, governorates or external identifiers.

Duplicate/conflict keys are deliberate:

| Category | Same-observation key within a locality | Result |
|---|---|---|
| Population | source ID + reference year | Identical values → duplicate; differing values → conflict, use correction |
| History | source ID + year (including undated) + normalized title | Duplicate or conflicting account → 409 |
| Landmark | source ID + normalized name | Duplicate or conflicting description/category → 409 |
| Alternative name | normalized name + language, regardless of name kind/source | Already represented → 409; canonical-equivalent alias also refused |

Population observations from different years or different sources remain distinct;
they are not rejected because a newer figure differs. Normalization of duplicate
name/title keys uses conservative `qaryati_normalize`, never a locality merge.
Within one editor's pending queue, a SHA-256 fingerprint of trimmed typed
values, exact target, category and source rejects repeated identical submissions.
A partial unique index backs this guarantee. Different contributors can propose
the same fact, but publication rechecks duplicates under the locality lock, so
only one can publish the same observation. Rejected proposals do not block a
new submission. Identity CREATE/UPDATE also reject repeated complete pending drafts
by the same editor, including matching older rows with no fingerprint. Unchanged
UPDATEs and CREATEs identical to an already published complete draft return 409.
Whitespace and coordinate precision are canonicalized for these checks. Creation
checks run again at approval under a draft-specific transaction lock, so concurrent
identical CREATE approvals publish one identity. Homonyms with different full
identity data remain possible; no records are merged based on names, and the human
reviewer must investigate near matches and differently worded duplicates.

## 3. Evidence and provenance

All new fact submissions require `evidence.note` (nonblank, up to 4,000), describing
how the citation supports this particular claim. Either reference `sourceId`, or
supply an inline source title and HTTP(S) URL. Print/offline sources instead
require title, publisher and publication year (1800–2200); page/section/edition
identification belongs in the claim-specific note. Missing sources return 404;
untraceable citations return 400. URLs with user information, absent hosts or
non-HTTP(S) schemes are rejected. Citation validation never downloads user URLs.

Existing URL catalog entries are reused without overwriting their metadata.
Identical print citations are reused for same-locality submissions. Multiple
historical editions/revisions can have distinct source identities. A URL alone
does not establish independence, relevance or reliability: the verifier must read
the source and compare locality, date, population method and claim context.

Legacy EDITOR/ADMIN village draft clients can still submit without evidence.
Community VISITOR/VERIFIER submissions require it for village drafts as well as facts. Such an uncited legacy request
cannot be approved until a reviewer supplies `review.evidence`; rejection needs
no citation. Once a request has evidence, review cannot replace it. This is a
deliberate compatibility boundary. The existing interface now collects complete
evidence for all categories and provides reviewer evidence controls for uncited
legacy drafts. The layout was extended without an authentication/frontend redesign.

On publication each fact retains `source_id`; identity names retain the applicable
source, and a `village_sources` association is added. `contribution_publications`
links the request, locality, resulting category/record, source, timestamp and
before/after JSON snapshots. Request + unique review identify contributor,
verifier, evidence note, decision and time. Source associations do not assert
that every statement in a locality profile is covered by that source.

Wikidata evidence retrieval returns candidates only. Its suggested note preserves
provider, external ID, revision, retrieval date and CC0 license; the source URL is
pinned to that revision. Selecting it still requires normal submission/review.
The curated importer is an explicit offline, reviewed-checksum administrative
ingestion path with its own provenance/import-run audit, not a public auto-approval
API. Existing seeds/imported rows are not retroactively labeled human-reviewed.

## 4. Review and publication conditions

Before approving, the verifier must examine the typed proposal, current value,
baseline conflict flag, citation and claim-specific note through request detail.
The reviewer assesses evidence relevance, source credibility and whether the
exact locality is intended. Population year/method, undated history and similarly
named localities deserve particular attention. An approval action attests to that
assessment; both approval and rejection require a nonblank reason up to 2,000
characters. The trimmed reason is retained in the unique review record.

Approval requires: current eligible role; another person's pending request;
traceable evidence; supported category; valid target; unchanged baseline for a
correction; no duplicate/conflicting published observation. It applies one
change, source association, publication snapshot, terminal status and review in
one database transaction. Rejection changes no published fact or source association.

## 5. Concurrency, rollback and audit guarantees

`FOR UPDATE` on the request serializes decisions about that request. Facts also
lock the exact locality during submission/publication, then lock correction rows
before checking their baseline. This serializes duplicate checks and competing
corrections for one locality; independent localities do not use a global lock.
Identity UPDATE locks the village during submission and before checking its existing
whole-row hash at approval. CREATE uses a transaction advisory lock of the complete
canonical draft because no target row exists yet. Locality/creation locks precede
source resolution in both submission and publication, avoiding inverted lock order.
V10/V11 leave that row shape unchanged to preserve pending V9 hashes.

Unique `edit_reviews.request_id` and publication `request_id` permit one decision
and one resulting publication per request. A failed insert anywhere rolls back
published changes, source associations, audit snapshots and status. A losing
approve/approve or approve/reject race receives 409. Deadlock/serialization
failures receive a safe 409 for reload/retry. No external network call runs inside
the publication transaction. Full evidence/audit is visible to its contributor
and reviewers; another editor cannot inspect it. Public profiles expose approved
facts and citations, not private pending submissions.

The database enforces evidence FKs, fact-evidence nullability, permitted enums,
typed target FKs, numeric checks, pending fingerprint uniqueness and review/
publication uniqueness. Request category/table agreement and same-locality target
ownership are service invariants. The publication record ID is a category-qualified
audit pointer; it is not falsely presented as a cross-table foreign key.

## Limits and verification evidence

No automatic method proves historical truth, source independence or contributor
expertise. Colluding humans and inaccurate upstream records remain possible.
There is no quorum, appeals workflow, automatic source-content crawler or
tamper-proof external ledger. Database-owner access can alter stored audit data;
the application exposes no audit deletion or direct fact-write endpoint.
Agriculture/facilities remain sourced relational reads, without contribution
handlers in this milestone. Full profile collections remain unpaged.

`ContributionWorkflowTests`, `ContributionConcurrencyTests`, `QaryatiApplicationTests`,
`ExternalEvidenceApiTests`, `WikidataEvidenceAdapterTests`, `AuthCookieTests` and
`SchemaContractTests` cover the lifecycle, source attribution, rejection, roles,
duplicate/conflict rules, stale baselines, races, rollback, CSRF and real schema.
Actual execution totals are recorded in `BACKEND_REQUIREMENTS_AUDIT.md` after the
complete safe runner succeeds; a test's existence alone is not verification.
