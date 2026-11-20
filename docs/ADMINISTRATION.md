# Secure administration

The Arabic dashboard is `/admin.html`, linked as **الإدارة** for authenticated
ADMIN accounts. It uses the existing Qaryati fonts, colors, session owner,
confirmation dialog and evidence controls. The legacy `/review.html#adminSection`
forms and all existing API paths remain supported. Only the empty static shell
is public; every data endpoint checks authorization on the server. Hiding a
section or forging browser storage never grants access.

Both administration and account pages use top section tabs with one visible panel,
hash deep links, RTL keyboard navigation and retained form/filter state. Existing
hashes remain aliases. See [section navigation](UI_SECTION_TABS.md) for the shared
controller, canonical URLs and browser checks.

## Accounts and concurrency

All existing users remain active. V14 only adds `active` and `admin_version` to
accounts, optional reasons to the existing role audit, and a new
`user_account_changes` audit table. Historical rows, passwords, roles, requests,
publication snapshots and public locality hashes are preserved. V1–V13 are
unchanged. No delete-account or delete-audit API is provided.

Only a currently active ADMIN may administer accounts. Transactions share the
existing PostgreSQL advisory lock `71311` with bootstrap and re-read the actor
after acquiring it. Actor/target row locks, last-active-admin checks and
self-demotion/deactivation checks prevent concurrent administrators from removing
each other's final privilege. A demoted/deactivated actor waiting for the lock
is refused. Bootstrap never silently promotes an existing account.

The dashboard sends the loaded user's `version` as `expectedVersion`. Role and
activation changes share this version, increment it once per actual change and
return 409 on stale input, including a stale repeated action. An unchanged,
current-version request is a no-op. The legacy role endpoint accepts a body
containing only `role`. It reads the target version before waiting for the admin
lock and returns 409 if another writer commits a change while it waits.
Clients should send `expectedVersion` to detect changes since they loaded the user.
The new activation endpoint always requires it. Dashboard changes require a
reason; activation reasons are also mandatory on the server. Role reasons stay
optional for existing clients. A new role change without a reason records
`No reason provided`. Historical rows retain their original values.

Changes and their audit insert commit together with deletion of all target
sessions. Inactive users cannot log in, authenticate with an existing bearer or
cookie, or submit/review with stale service authorities. Session issuance locks
the account and rechecks its current activation/role, so a concurrent login
cannot leave a new session behind after deactivation. Reactivation permits a new
login; it does not revive old sessions. Cookie mutations retain the existing
same-origin/custom-header CSRF rules and SameSite=Strict HttpOnly cookie.

## API contract

All paths below have prefix `/api/v1`, require active ADMIN authorization and
return 401 for an absent/revoked session or 403 for insufficient permissions.
Search text is at most 200 characters. `%`, `_` and `!` are treated literally;
SQL parameters are bound. Page defaults are `page=0&size=20`; page must be
nonnegative and size 1–100. Results use a unique ID to break sort ties, with an internally
consistent repeatable-read snapshot for counts and records. Pages fetched at
different times may reflect intervening changes.

| Method/path | Parameters/body | Response |
| --- | --- | --- |
| GET `/admin/overview` | `days` from 1 to 90, default 7 | `{users,activeUsers,localities,pending,approved,rejected,recentActivity,contributions,moderationDecisions,dailyActivity}` |
| GET `/admin/users` | `q` searches display name/email, optional `role`, `active=true/false`, page/size, sort | Page of `{id,email,displayName,role,active,version,createdAt}`. Default sort `id` |
| PATCH `/admin/users/{id}/role` | `{role,reason?,expectedVersion?}` | Updated admin user DTO; valid roles VISITOR/EDITOR/VERIFIER/ADMIN |
| PATCH `/admin/users/{id}/active` | `{active:boolean,reason:string,expectedVersion:integer}` | Updated admin user DTO; reason trimmed and nonblank, ≤2,000; version ≥0 |
| GET `/admin/contributions` | `q` searches contributor display name and published or proposed Arabic/English locality names. Optional `status=PENDING/APPROVED/REJECTED`, positive `villageId`, positive `contributorId`, page/size, sort | Page of request summaries. Default sort `-id` |
| GET `/admin/audit` | `q` searches actor display name, reason, target ID, event key and displayed before/after values. Optional `action`, positive `actorId`, `targetType`, positive `targetId`, page/size, sort | Page of audit events. Default sort `-occurredAt` |
| GET `/admin/data-quality` | Optional `q` searches locality names/regions, `issue` below, page/size | `{incomplete,missingEvidence,unverifiedLocation,possibleDuplicates,records:Page<Quality>}`; summary counts respect `q` across all issue categories; records additionally respect `issue` |

Page shape remains `{content,number,size,totalElements,totalPages,first,last}`.
Use a field name for ascending order and prefix it with `-` for descending
order. Users accept `id`, `displayName`, `role` and `createdAt`. Contributions
accept `id`, `status` and `createdAt`. Audit accepts `occurredAt`, `action` and
`targetId`. Unsupported sorts return HTTP 400. For example,
`/api/v1/admin/audit?targetType=USER&targetId=42&sort=occurredAt` returns that
account's events in chronological order.

Overview totals cover all stored records. `contributions` counts requests,
`pending`, `approved` and `rejected` describe their current status, and
`moderationDecisions` counts recorded reviews. `recentActivity` contains up to
ten events, newest first. `dailyActivity` contains one
`{date,submitted,approved,rejected}` entry per UTC day through today, oldest
first, including days with zero activity. A later review counts on its own date.
The time window applies to the chart alone. A visible overview refreshes every
minute and when the browser tab becomes visible again. The refresh button and
successful dashboard mutations also request fresh data.

The existing users GET and role PATCH retain all previous response fields and
add activation/version metadata. Password hashes, session hashes/raw tokens,
configuration and private proposal payloads never appear in these DTOs.

Audit event shape:
`{eventId,action,actorId,actorName,targetType,targetId,reason,previousValue,newValue,occurredAt}`.
`eventId` is a namespaced key (e.g. `review:42`), not a universal numeric ID.
Actions are ROLE_CHANGED, ACCOUNT_CHANGED, SUBMITTED, APPROVED, REJECTED,
LOCALITY_IMPORT, SHARED_EXPORT and SHARED_IMPORT. Target types are USER,
CONTRIBUTION, IMPORT_RUN and SHARED_RUN. Offline dataset events have a null
actor; the CLI never recorded an application user and the dashboard does not
invent one. The unified history reads original role/review/submission/import
tables rather than copying or changing old audit rows. A submission event
always describes its original PENDING state. Historical missing reasons remain
null. Audit cannot be changed through this interface.

V15 adds the private `admin_credential_changes` table and `CREDENTIAL_RESET`
action for an explicit local DB-owner operation. It stores identity/version/time
history only, with no secret or password hash. The actor is null and target is
USER. Admins can find reset events by target ID or exact current email. The
event response returns null for both credential values. Historical email
addresses stay in the private audit table. The existing Admin account is updated in place, its sessions are revoked,
and prior audit remains intact. No public reset endpoint or automatic startup
reset is added. See [the local recovery procedure](LOCAL_ADMIN_RESET_AR.md).

Unknown users return 404; invalid filters/body/roles/self-removal return 400;
stale versions and storage/concurrency conflicts return 409. No successful
mutation is reported after a failed transaction. Responses use the existing
safe error envelope, without SQL details or credentials.

## Contribution decisions and evidence

The contribution list delegates to the existing `EditRequestService`. Details
use GET `/edit-requests/{id}` and decisions use POST
`/edit-requests/{id}/review`, including `{decision,comment,evidence?}`. There is
no alternate admin publication implementation. Both approval and rejection
require a nonblank reason (≤2,000). The service rechecks active reviewer role,
locks the request and locality, forbids self-review, validates evidence/identity/
baseline and writes the terminal review and publication audit atomically.
Repeated/concurrent decisions conflict instead of publishing twice.

The dashboard displays typed proposed/current fields, source title/publisher/
year, claim-specific note and safe HTTP(S) source link. Legacy uncited requests
can be rejected without fabricating evidence; approval requires the existing
evidence control. Conflicted proposals can be rejected but cannot be approved.
Publication snapshots remain available in the existing authorized detail API.
Public APIs continue exposing approved data only.

## Data quality signals

`issue` accepts ALL (default), INCOMPLETE, MISSING_EVIDENCE,
UNVERIFIED_LOCATION or POSSIBLE_DUPLICATE. Quality rows contain
`{id,nameAr,governorate,historicalDistrict,incomplete,missingEvidence,unverifiedLocation,possibleDuplicate}`.

- Incomplete: missing English name, coordinate pair, location description, name
  origin, documented region, locality metadata/type, or an unknown historical
  status/type. Some fields can legitimately be unknown; flags are review prompts.
- Missing evidence: no village-source link or an unsourced name, landmark,
  agricultural item or facility. This detects relational citation gaps, not the
  factual quality of a citation or whether its remote URL is reachable.
- Unverified location: coordinates exist without a verified citation matching
  the exact stored coordinate pair. No guessed coordinates are supplied.
- Possible duplicates: equal normalized primary Arabic names in the same
  normalized governorate; historical district qualifies places without a
  governorate. Two places in different known regions stay distinct. Signals
  count affected locality rows, not pairs; they are not a fuzzy identity engine.

Quality endpoints only read data. They never merge, create review decisions,
delete, publish, reclassify or mark coordinates verified. Large datasets may
require measured query/index optimization; this milestone adds no speculative
indexes, automatic deduplication, bulk user changes or destructive cleanup.

## Verification

Run with Java 25 and the existing owned PostgreSQL runner:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
```

The runner validates the disposable server's process/data directory before
Flyway, ignores development `.env`, and stops only its own cluster. New API and
real competing-transaction tests cover authorization, CSRF, account/session
revocation, stale versions, independent review, filters, quality and audit.
The browser extension in `scripts/admin-browser-checks.mjs` exercises actual
forms, confirmations, evidence, publication, account status, audit, restricted
visibility and phone/tablet/desktop accessibility. See the final run report for
actual executed counts; installing pending V14 on a development database is a
separate explicit normal application-start action, never part of this test run.

Verified on 2026-11-06: Java 25 Maven `verify` passed **213 tests**, with **0
failures, 0 errors and 0 skipped**, including 13 new administration integration/
concurrency tests. The full browser suite passed **107 checks**, including seven
new dashboard checks and accessibility/layout audits at 390, 768 and 1440 px.
Existing public, authentication, contribution, sharing/import, schema and external
evidence tests also passed. The final local log is
`target/admin-final-verification.log` (ignored by Git); screenshots are under
`target/browser-results/design/admin-dashboard-*.png`. The owned cluster and
temporary application were stopped; no development database was used.
