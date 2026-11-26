# External name evidence: Wikidata

Qaryati uses the documented [Wikibase Action API](https://www.mediawiki.org/wiki/Wikibase/API)
to retrieve Arabic/English name candidates for an existing, explicitly identified locality.
Wikidata's [structured entity data is CC0](https://www.wikidata.org/wiki/Wikidata:Licensing).
This permission does not imply that a community-maintained label is factually correct.
The previous Python research script and append-only offline importer remain separate,
operator-controlled tools; normal application startup never imports localities.

## Contract and boundaries

`GET /api/v1/edit-requests/evidence/wikidata/{villageId}` requires an authenticated
VISITOR, EDITOR, VERIFIER or ADMIN. `{villageId}` is Qaryati's immutable numeric identity.
`ExternalEvidenceService` resolves its existing `locality_external_ids` row with
provider `WIKIDATA`. The endpoint accepts neither an arbitrary URL nor a village
name. A missing village or absent documented external ID returns 404 before any
network request. Zero/negative IDs return 400.

The service calls the `LocalityEvidencePort`, implemented by
`WikidataEvidenceAdapter`. The fixed HTTPS request uses `action=wbgetentities`,
one validated `Q[1-9][0-9]{0,18}` identifier, `props=labels|aliases|info`,
`languages=ar|en`, JSON output and `maxlag=5`. No API credentials are needed.
No redirects are followed. A descriptive User-Agent identifies the academic
application and repository. Upstream requests are bounded by a resilient retry policy
that handles transient network disconnects and HTTP 503/504 responses while failing fast
on rate limits or non-retryable errors.

The response includes:

- `villageId` and `requiresHumanReview: true`.
- `evidence.provider`, `externalId`, numeric `revision`, and `fetchedAt` in UTC.
- `evidence.source`: title, publisher, immutable revision URL, `retrievedOn` and CC0 license.
- `evidence.names`: AR/EN `name`, `languageCode`, and `origin` (`LABEL` or `ALIAS`).
- `suggestedEvidence`: `title`, `publisher`, `url`, and `note`, directly compatible
  with the normal contribution evidence DTO. The note records revision,
  retrieval date, license and the need for human review.

Names are trimmed, limited to the domain's 180 characters, checked for control
characters and deduplicated by exact language/name. Missing optional labels or
aliases yield an empty candidate set. Unexpected types, mismatched entity IDs,
invalid languages or missing/invalid revision metadata fail closed with 502.
The adapter does not infer locality type, coordinates, population or historical truth.

Example response (synthetic fixture):

```json
{
  "villageId": 1,
  "requiresHumanReview": true,
  "evidence": {
    "provider": "WIKIDATA",
    "externalId": "Q5252508",
    "revision": 123456,
    "fetchedAt": "2026-11-04T12:00:00Z",
    "source": {
      "title": "Wikidata Q5252508 revision 123456",
      "publisher": "Wikidata contributors",
      "url": "https://www.wikidata.org/w/index.php?title=Q5252508&oldid=123456",
      "retrievedOn": "2026-11-04",
      "license": "CC0"
    },
    "names": [{"name": "Dayr Istiya", "languageCode": "en", "origin": "ALIAS"}]
  },
  "suggestedEvidence": {
    "title": "Wikidata Q5252508 revision 123456",
    "publisher": "Wikidata contributors",
    "url": "https://www.wikidata.org/w/index.php?title=Q5252508&oldid=123456",
    "note": "Wikidata Q5252508 revision 123456; retrieved 2026-11-04; structured data CC0. Candidate name requires independent human identity/evidence review."
  }
}
```

## Complete use case

1. A registered community member chooses the existing locality ID and requests external evidence.
2. The backend authenticates/authorizes, resolves the stored external ID, fetches
   bounded provider JSON, validates the schema and returns mapped candidates.
3. The member assesses the candidate and sends the chosen name through the existing
   `POST /api/v1/edit-requests` workflow, using `changeType: ADD_FACT`, the exact
   `villageId`, `fact: {category: ALTERNATIVE_NAME, name, languageCode, nameKind}`,
   and the returned `suggestedEvidence` as `evidence`.
4. Submission stores a pending proposal and its evidence. Fetching alone does not
   insert a source, proposal or published name. Submission does not publish the name.
5. A different eligible human verifier inspects identity, evidence and duplicates,
   then approves or rejects via the normal review endpoint. Accepted names retain
   the revision source URL through `village_names.source_id` and the contribution
   audit. The provider can never bypass this process.

No database transaction or lock spans the external request. Locality identity
and publication are revalidated by the contribution workflow, rather than trusting
an earlier remote response. Provider values are untrusted data, never executable code.

## Failure behavior

| Condition | Qaryati HTTP status | Behavior |
|---|---:|---|
| Missing authentication / ineligible role | 401 / 403 | No provider call |
| Invalid locality or external ID syntax | 400 | No provider call |
| Locality, external mapping or remote entity missing | 404 | No publication |
| Provider HTTP 429, JSON `maxlag`/`ratelimited`/`readonly`, or local concurrency limit | 503 | Safe retry-later message; fails fast with no automatic retry to respect rate limits |
| Transient upstream HTTP 503 / 504 / transport disconnect (IOException) | Retried (up to 2 retries) | Retries with exponential backoff & jitter; structured 502 / 504 upon exhaustion |
| Connect/whole-response deadline exceeded | 504 | Cancel request; no mutation |
| Network error, redirect, other non-200, wrong content type/schema | 502 | Safe generic message; upstream payload is not exposed |
| Body exceeds 262,144 bytes | 502 | Cancel subscription, including chunked bodies |

By default the connect timeout is two seconds. The five-second deadline applies
per attempt and covers the entire body, including a slow body after headers.
An eligible fetch with retries also incurs the time for those attempts and
backoff. Alias lists are capped
at 100 per supported language. The adapter permits at most four simultaneous
upstream requests per application instance. Successful results are cached for
one minute in a synchronized LRU map capped at 256 entities. Cached responses keep
their original fetchedAt/retrievedOn and revision, so a cache hit cannot claim a
new retrieval. Errors are not cached; slots are released on every outcome. There
is no distributed cache or claim of global/per-user rate limiting.
The service also rejects a provider-port response for a different external identity.
JSON media type must match exactly, and revisions must fit a positive signed long.

Errors use the same `{time,status,message}` application error model. The endpoint
does not expose remote stack traces or log credentials.

## Resilient Retry Engineering Policy

To satisfy course engineering standards for robust external API integration, `WikidataEvidenceAdapter`
incorporates a bounded, resilient retry policy (`MAX_RETRIES = 2`, allowing up to 3 total attempts):

1. **Transient Server Errors:** Only transient network transport drops (`IOException`, e.g. connection reset)
   and upstream HTTP 503 (Service Unavailable) or HTTP 504 (Gateway Timeout) trigger automatic retries.
2. **Fast-Failure on Client Errors & Rate Limits:** Upstream HTTP 429 (`ratelimited`), 404 (Not Found),
   and 4xx client errors fail immediately without retry to avoid spamming the provider, exhausting rate limits,
   or delaying client responses. Wikibase JSON `maxlag` / `readonly` also fails immediately with 503.
3. **Exponential Backoff with Random Jitter:** Retries follow an exponential schedule
   (`100ms * 2^attempt`) supplemented by randomized jitter (10–30ms) to prevent synchronization storms
   (thundering herd effect) across concurrent threads.
4. **Retry-After Ceiling Enforcement:** If upstream returns a `Retry-After` header specifying an integer delay
   within a reasonable ceiling (`<= 2s`), the adapter respects this window. If the requested wait exceeds 2s,
   the request fails immediately with HTTP 502/503 rather than holding scarce thread resources.
5. **Structured Exhaustion Responses:** Exhaustion of retries on 504 returns a structured HTTP 504 Gateway Timeout;
   exhaustion on 503 or persistent network failure returns HTTP 502 Bad Gateway.
6. **Zero-Flakiness Testability:** A package-private `Sleeper` functional interface seam allows unit tests
   to execute instantly with deterministic verification without artificial sleep delays or flakiness.

## Verification and limitations

On 2026-11-04 a read-only request from Windows HTTPS to the documented Action API
for `Q5252508` succeeded with HTTP 200, returned entity `Q5252508`, revision
`2527258022`, and English label `Deir Istiya`. The actual production Java adapter
was then invoked independently of Spring/database startup:
`new WikidataEvidenceAdapter().fetchNames("Q5252508")`. It successfully mapped
revision `2527258022` and two name candidates in **1,106 ms** (one request; includes
client construction, TLS and mapping). This is a live-access smoke measurement,
not a latency percentile or before/after optimization claim. It verifies source
access and a real response shape at that time; it is not an availability guarantee
or an independent factual verification of every name. No live request changes the database.

`WikidataEvidenceAdapterTests` uses an in-process loopback HTTP fixture and fixed
clock. It covers request construction, bilingual mapping, deduplication, revision
provenance, input injection, missing entities, rate limits, maxlag, non-200 responses,
invalid content types/payloads, wrong entity/revision/language, oversized chunked
bodies, redirects, revision overflow, strict media types, cache lifetime/provenance,
failure recovery, concurrency bounds and a slow response-body timeout. Normal automated tests never
contact Wikidata.

Targeted execution on 2026-11-04:
`mvnw.cmd -Plocality-tools -Dtest=com.group11.qaryati.integration.WikidataEvidenceAdapterTests test`
completed with BUILD SUCCESS: **15 tests, 0 failures, 0 errors, 0 skipped**;
fixture suite duration 1.306 seconds. This command also compiled all current main
and test sources. It does not replace the complete isolated database suite.

`ExternalEvidenceApiTests` uses the project's verified disposable PostgreSQL
workflow and a mocked provider port. It covers authentication/role checks, missing
locality/mapping, safe errors, absence of mutations during fetch, and an entire
candidate → pending proposal → independent approval → public attributed name flow.

Run the complete backend suite with:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
```

The complete database-suite outcome is recorded in the final milestone report.
Live availability can change independently of deterministic tests.
