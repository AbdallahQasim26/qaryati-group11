# Qaryati Community

The community uses existing locality IDs, session authentication and the official contribution workflow. V23 adds community data alongside the official catalog. It never enrolls users based on where they live. Profiles and recent community discussions have separate routes.

## Data and deletion

See the [database diagram](ERD.md) and [V23 migration](../src/main/resources/db/migration/V23__locality_community.sql). Membership is a unique user/locality relationship. Ambassador listings depend on that relationship. Posts and replies remain distinct from official facts. Owners may edit or hide their own posts and replies. Hiding a post also hides its discussion. Selecting one answer resolves a question. Editing or removing that answer reopens it. Community text, including source descriptions, is rendered as text. Existing licensed locality covers are displayed with credit and licence. Community photo posts may describe or cite an archival image. File uploads require a durable storage and content processing policy.

The migration leaves the V3 catalog import/export allowlist intact. It creates no fixtures. Reports reference the exact reported object. A moderation decision preserves the reason, actor and time. Inspection of a pending report creates a separate audit entry. Soft-deleted content and ended message history are retained. There is no automatic retention or purge schedule.

## Access and privacy

| Role or relationship | Actions |
| --- | --- |
| Any visitor | Browse localities, public discussions and volunteer listings |
| Signed-in active user | Manage private fields, join communities, report eligible content |
| Locality member | Create posts, reply and react |
| Post or reply author | Edit or hide own content and propose a sourced official contribution |
| Question author | Select another user's visible answer as helpful or reopen the question |
| Opted-in volunteer | Advertise expertise and available languages. May accept locality-specific contact requests when enabled |
| Requester and recipient | Read their own contact records |
| Conversation participant | Read message history and end the conversation. Send while consent and account status permit |
| Administrator | List report metadata and inspect the exact item of a pending report with an audit entry. No access to unrelated message history |
| Independent verifier or administrator | Review official contributions through the existing publication workflow |

Origin, residence, biography, interests, diaspora locality and notification settings are optional. Residence and origin are omitted from public queries except on opted-in ambassador listings with the corresponding share flag. The database stores location choices independently of membership. Public responses do not contain email or account primary keys. The opt-in directory uses a separate UUID for contact. Anyone can browse volunteered knowledge by locality. There is no resident directory.

## Contact and notifications

A contact request must name an available ambassador who accepts contact at the relevant locality. Both accounts must be active. The pending request expires after seven days. An expired request appears expired immediately and is finalized when a later request for the pair is attempted. Only the recipient can accept/decline and only the requester can cancel. Acceptance creates one conversation in the same transaction with its identity keyed to the request ID. Locking account rows in ascending ID order serializes concurrent consent and block changes. A partial unique index prevents duplicate pending requests for either direction. A decline introduces a seven-day cooldown. Contact requests are limited to five successful requests per account and hour.

Ending or blocking permanently closes the conversation. Turning off ambassador availability, contact consent or volunteering, or leaving the relevant locality also closes its inbound conversations and cancels pending requests. Participants retain read access to their own existing history. Blocking prevents future contact in both directions. Unblocking does not restore a closed conversation. Notifications are opt-in and contain event type and time without private excerpts, account identifiers or resource IDs. Disabling notifications clears the associated inbox. The UI supports manual refresh without continuous polling.

## Community to verified knowledge

An original author opens the existing contribution wizard with their locality selected. The community submission endpoint accepts the existing structured contribution and evidence payload. It rejects mismatched locality, non-author consent, missing evidence and repeat submissions for a still-pending or already-approved source. One transaction calls the original contribution service and stores the source relation by request ID and the public content UUID. This preserves independent review, anti-self-approval and official publication auditing. Private messages, contact requests and other people's content are not eligible in this version.

## Threat model and limits

Auth and same-origin cookie mutation checks use the existing bearer/cookie filter. Mutations additionally check active accounts under database locks. Owned queries include the authenticated account ID, while private reads first require participant scope. SQL uses bound values. User text cannot become markup or executable URLs, and control characters and lengths are validated. Profile settings use an explicit request record. Database rate windows per account and action coordinate across replicas. A separate existing-style per-IP HTTP bucket is instance-local. Duplicate reports and reactions converge at unique constraints. Public reads use bounded pages and explicit projections. Database indexes cover feeds, contact participants, unread rows and moderation. No uploads, permanent container paths, asynchronous workers, external notifications, brokers or new infrastructure are required.

Future work includes formal retention and deletion requirements, a shared edge rate limit for anonymous traffic if traffic volume warrants it, moderator review of coordinated abuse, and durable photo storage with metadata stripping, scanning and licence capture. Offset pagination and roster counts should be profiled again on a large catalog. Existing roles can deactivate accounts. No new suspension role or administrative conversation browser is introduced.

## Local verification

Use the existing local development guide and explicitly provision a development database before starting the application. Start it with the following command, then open http://localhost:8081/community.html.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/run-local.ps1 -DisableBootstrap
```

For tests, run the repository's owned PostgreSQL runner:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/test-local.ps1 -BrowserTests
```

This launches an isolated PostgreSQL cluster, applies all migrations, runs Maven verification and Playwright, and stops the cluster. Playwright checks use isolated users. The source fixtures are never loaded into production. See [OpenAPI JSON](deliverables/A_API_DOCUMENTATION/openapi.json) or [YAML](deliverables/A_API_DOCUMENTATION/openapi.yaml) for request bodies, endpoints, authentication and pagination. Import either into Apidog with base path /api/v1.

Local verification on 2026-12-03 passed 349 Java tests and 145 Playwright checks. Four focused Playwright checks also passed against the final packaged UI. A small, sequential loopback sample after loading the test catalog returned a 4.6 ms median and 8.0 ms p95 over 15 measured community directory requests. The full suite's application became ready in 13.95 seconds from process launch. These measurements characterize this workstation and disposable database. Container cold start and production capacity require separate verification.

## Production staging and migration

The current container and secure production profile can be reused on Vercel. Keep the existing profile name. Use the existing production startup configuration, bind to the platform port, and verify /healthz and same-origin cookies on the actual public HTTPS origin. The production profile validates migrations on startup. Plan an explicit migration window and test the reviewed JAR against an authorized Neon test branch with comparable schema and permissions before touching the real database.

Follow the [deployment guide](DEPLOYMENT_GUIDE.md) to build a JAR from the reviewed revision, back up to protected storage, set the credential-free TLS JDBC target, and initialize the existing operator command with the direct Neon endpoint. Run the following only against the separately authorized target after checking the backup. Expect V23 as the only pending migration on a current V22 database.

```powershell
& java @job diagnose $expectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Database diagnosis failed' }
& java @job inspect $expectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Database inspection failed' }
# Manually confirm identity, backup and V23 pending before continuing.
& java @job migrate $expectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Migration failed' }
& java @job inspect $expectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Database verification failed' }
Remove-Item Env:DB_URL,Env:DB_USER,Env:DB_PASSWORD
```

For an existing catalog, skip import and preview/apply. After the approved migration and manual Vercel release, verify public community discovery, cookie writes, one isolated account pair if authorized and health. Check Neon connection limits against replica count and the existing per-container pool size. Do not expose diagnostic credentials or community activity in public logs.

