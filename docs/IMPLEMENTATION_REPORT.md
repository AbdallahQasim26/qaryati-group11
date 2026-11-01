# Qaryati implementation and verification report

Date: 2026-11-01. Workspace: `qaryati-group11`. Branch: `relational-village-data`.

This records the **initial implementation handoff**, including its test counts, browser limitation and Git/port state at that time. For the subsequent fixes, completed browser verification and current staged-versus-working-tree readiness, see [PRE_PUSH_AUDIT.md](PRE_PUSH_AUDIT.md).

## A. Initial problems found

- The working tree was already dirty. `.gitignore` and `pom.xml` were modified; authentication, review, relational profile packages, V3–V5 and `review.html` already existed as untracked work. Those contributions were inspected and retained. This report distinguishes new work from those pre-existing files.
- Port 8081 was free at inspection. No unrelated process was stopped. `application.properties` defaulted to 8080, while the existing, correct VS Code launch configuration supplied 8081.
- The custom bearer security chain disabled basic/form login, but Spring Boot could still create an unused default in-memory user and print a generated password. This was redundant authentication configuration; the custom endpoints already had role checks.
- Review locked a request but did not lock its village before checking the snapshot. Two different requests could both pass their checks and overwrite each other's publication.
- Reviewers received only request summaries, without an endpoint/UI to compare every proposed field with current published data. Editor history existed in the backend but had no UI. Rejection reasons were optional.
- Role changes had no audit table, user discovery UI or explicit session revocation. Bootstrap could create another initial administrator under a different configured email even when an ADMIN already existed.
- BCrypt's 72-byte UTF-8 limit was only checked as a character limit; multibyte passwords could fail inside the encoder. Record string representations included password/token fields, which can be exposed by debug logging.
- The profile API existed, but `village.html` did not. Coordinates, location/name-origin text, agriculture and facilities were absent from the composite profile DTO. Source loading could cause additional queries per record.
- The original test only loaded the application context and required an externally configured database. There were no workflow, authorization or conflict tests. The README contained only the project name.

## B. Actual changes implemented

1. Default port 8081, shared existing VS Code launch configuration, guarded local launcher, placeholder `.env.example` and improved ignore rules.
2. Explicit exclusion of Boot's unused generated-user configuration, a bearer filter that runs only in the security chain, backend role boundaries, and consistent controlled error responses.
3. UTF-8-aware password validation, DTO log redaction, registration fixed to VISITOR, safe/idempotent bootstrap when no ADMIN exists, and backend-tested login/logout/expiry with hashed session tokens.
4. Transactional role administration with actor/old/new role/timestamp audit, bounded user listing and revocation of the target user's sessions after an actual role change. An administrator cannot remove their own ADMIN role.
5. Complete base-village CREATE/UPDATE proposal workflow: pending submission, owner/reviewer detail access, comparison DTO, rejection reason, reviewer identity/timestamp/comment, repeated-decision prevention, self-review prohibition and transactional publication.
6. Village row locking before snapshot comparison prevents competing requests from overwriting newer published data. A stale proposal remains PENDING without a partial review/publication and returns 409. JSON SQL parameters have explicit types, including nullable fields.
7. Additive relational profile fields and source fetch graphs. Existing list/search/section routes retained; paginated search has a stable ID tie-breaker.
8. Arabic RTL profile page and role-aware account/review UI, proposal comparisons, editor history, admin user discovery, bounded pagination, accessible labels, loading/empty/error states and safe text rendering. Existing homepage quick details remain; full-profile navigation was added. Search cancels obsolete requests.
9. Database-independent tests plus a disposable local PostgreSQL runner and comprehensive API/developer documentation. No runtime dependency was added; the existing Maven changes were retained.

## C. Modified and created files

Paths below are relative to the workspace. Existing untracked code is still untracked in Git; its inclusion here does not imply this task originally created it.

| Files | Change made by this task |
| --- | --- |
| `.gitignore` | Preserve secret/build exclusions; share only `.vscode/launch.json`; allow placeholder `.env.example`; ignore logs |
| `.env.example` **new** | Local placeholders, no copied secrets |
| `.vscode/launch.json` **existing, unchanged content** | Existing correct Java main class, 8081 argument and `.env` loading are now shareable |
| `README.md` | Setup, architecture, roles, workflow, migrations, tests, safe team integration |
| `docs/API.md` **new** | Routes, permissions, DTOs, validation, pagination and errors |
| `docs/IMPLEMENTATION_REPORT.md` **new** | This report and manual verification steps |
| `scripts/run-local.ps1` **new** | Parse local configuration privately, enforce local DB target, check port, launch application |
| `scripts/test-local.ps1` **new** | Create/stop isolated loopback PostgreSQL cluster under `target/`, run tests without `.env` |
| `src/main/java/com/group11/qaryati/QaryatiApplication.java` | Exclude unused default-user auto-configuration |
| `src/main/java/com/group11/qaryati/auth/SecurityConfig.java` | Single filter registration, explicit API access rules, disable unused framework logout |
| `src/main/java/com/group11/qaryati/auth/AuthController.java` | UTF-8 validation and immediate registration persistence/error handling |
| `src/main/java/com/group11/qaryati/auth/AuthDtos.java` | Validation bounds, redacted credential/token strings, stable user-page DTO |
| `src/main/java/com/group11/qaryati/auth/PasswordPolicy.java` **new** | Shared BCrypt byte-limit policy |
| `src/main/java/com/group11/qaryati/auth/AppUserRepository.java` | Existing-admin lookup |
| `src/main/java/com/group11/qaryati/auth/AdminBootstrap.java` | Serialize bootstrap, preserve existing admins/accounts and allow disabling bootstrap |
| `src/main/java/com/group11/qaryati/auth/AdminController.java` | Delegate to service; add paginated user listing |
| `src/main/java/com/group11/qaryati/auth/AdminService.java` **new** | Transactional authorized role changes, audit and session revocation |
| `src/main/java/com/group11/qaryati/common/ApiErrorHandler.java` | Controlled malformed-body/parameter and access-denied errors |
| `src/main/java/com/group11/qaryati/review/EditDtos.java` | Draft limits, detail/comparison DTO, reviewer identity |
| `src/main/java/com/group11/qaryati/review/EditRequestController.java` | Detail route and bounded list parameters |
| `src/main/java/com/group11/qaryati/review/EditRequestService.java` | Service authorization, snapshot details, rejection reason, typed JSON parameters, village locking |
| `src/main/java/com/group11/qaryati/village/Village.java` | Read accessors for existing base fields |
| `src/main/java/com/group11/qaryati/village/VillageService.java` | Stable paginated sort |
| `src/main/java/com/group11/qaryati/village/details/VillageProfileResponse.java` | Add base fields, agriculture and facility DTOs |
| `src/main/java/com/group11/qaryati/village/details/VillageProfileService.java` | Populate existing related tables and new profile fields |
| `src/main/java/com/group11/qaryati/village/details/HistoryEventRepository.java` | Fetch source with related records |
| `src/main/java/com/group11/qaryati/village/details/LandmarkRepository.java` | Fetch optional source with landmarks |
| `src/main/java/com/group11/qaryati/village/details/PopulationRecordRepository.java` | Fetch source with population lists |
| `src/main/java/com/group11/qaryati/village/details/VillageReferenceRepository.java` | Fetch source with village references |
| `src/main/resources/application.properties` | Port, private error settings and suppression of sensitive binding/request debug logs |
| `src/main/resources/db/migration/V6__review_and_role_audit.sql` **new** | Role audit table and supporting indexes |
| `src/main/resources/static/index.html` | Account navigation, full-profile links, search cancellation and loading controls |
| `src/main/resources/static/review.html` | Extend existing account/proposal/review/admin markup and load external script |
| `src/main/resources/static/village.html` **new** | Arabic relational profile page |
| `src/main/resources/static/css/site.css` **new** | Shared responsive/RTL/accessibility styles |
| `src/main/resources/static/js/review.js` **new** | Extend previous inline behavior with history, comparisons, user listing, prefill and pagination |
| `src/main/resources/static/js/village.js` **new** | Safe profile rendering and HTTP(S)-only citation links |
| `src/test/java/com/group11/qaryati/QaryatiApplicationTests.java` | 20 real PostgreSQL integration tests with isolated configuration |
| `src/test/java/com/group11/qaryati/auth/AuthSafetyTests.java` **new** | 3 tests for redaction and password policy |
| `src/test/java/com/group11/qaryati/village/VillageServiceTests.java` **new** | 2 database-independent validation/missing-resource tests |

The original `pom.xml` modifications, session service, bearer filter implementation, remaining entities/controllers, and V1–V5 SQL contents were preserved. Existing authentication/review architecture was extended rather than replaced with another schema or token system.

## D. Database changes

New migration **V6__review_and_role_audit.sql** creates `user_role_changes` with user/actor foreign keys, old/new role checks and timestamp; adds indexes for role history, editor request history, agriculture and facilities. It does not delete or rewrite existing records.

V1–V5 were not edited. All six migrations applied successfully on fresh disposable PostgreSQL 18 databases. On the actual local `qaryati_test_db`, startup validated six migration files and applied the pending V6. The existing five villages remained present. No cloud/Neon or production database was used. No schema/table drop or truncation was executed. Development database writes from the smoke run were limited to Flyway's V6 migration/history; bootstrap was disabled and no test users/proposals were added there.

## E. Tests and build results

| Command/check | Final result |
| --- | --- |
| `.\mvnw.cmd -q -DskipTests compile` | PASS |
| `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1` | PASS: **25 tests, 0 failures, 0 errors, 0 skipped**; 20 integration + 5 unit tests |
| `.\mvnw.cmd test` without isolated DB variable | PASS: 5 unit tests pass; 20 integration tests deliberately skipped |
| `.\mvnw.cmd -q -DskipTests package` | PASS: executable `target/qaryati-0.0.1-SNAPSHOT.jar` |
| `node --check` for both external JS files and extracted homepage inline JS | PASS |
| `git diff --check` | PASS |
| Guarded local startup on 8081 with bootstrap disabled | PASS; no generated-security-password warning |
| HTTP GET `/`, `/review.html`, `/village.html?id=1`, JS and CSS | All 200 |
| Local village list/profile | Five villages; first profile loads with two names; no population fabricated |
| Local English search, governorate/page filter and sorting routes | 200; result content also covered by isolated integration assertions |
| Missing profile | 404 |
| Unauthenticated `/auth/me`, pending reviews and admin users | All 401 |

The first integration run had three failures: an incorrect assumed seed ID in a test, and two error-body assertions revealing that the newly enabled problem-details option took precedence over the project's error format. The test now finds the seed by name, and the conflicting option was removed. Later runs passed. The Windows test harness initially encountered execution-policy and background-process wait issues; the documented process-scoped invocation and corrected child-process handling resolved them.

The final isolated results are retained in ignored `target/integration-reports/` and `target/integration-run.log`; the standalone unit run is in `target/unit-run.log` and current `target/surefire-reports/`. Initial test-cluster attempts left ignored diagnostic files, but their processes are not running. Successful runs stop their test servers automatically.

Nonfatal tooling warnings included repository metadata 401 responses from optional Flyway repository endpoints and Mockito's Java-agent warning. They did not prevent compilation, tests or packaging. No dependency/version change was made to suppress them.

## F. Security improvements

- Existing BCrypt hashes and 256-bit random bearer sessions were retained and tested; database sessions store SHA-256 token hashes, not raw tokens. Expired/revoked sessions receive 401.
- Public registration cannot choose a privileged role. Role checks operate in the security chain, controller methods and write services.
- ADMIN role administration is transactional and audited; affected sessions are revoked. Authorization is rechecked after acquiring the administration lock.
- Reviewers cannot approve their own proposals, editors cannot review, verifiers cannot submit, visitors cannot mutate published data, and other editors cannot inspect private proposals.
- Publication and review audit succeed or roll back together. Concurrent/stale and repeated decisions cannot partially publish.
- Bootstrap does not replace/promote existing accounts or overwrite passwords, and it stops when an administrator already exists.
- Passwords/tokens are redacted from DTO string representations; sensitive SQL bind/request debug logging is suppressed. Raw `.env` contents were not displayed, copied into docs, committed, or modified. `.env` remains Git-ignored.
- Frontend values use DOM text APIs, and citation links are restricted to HTTP(S). UI permissions complement backend enforcement.
- The unused generated Spring user was removed without enabling public access to protected APIs. CSRF remains disabled specifically for header-only bearer authentication; the application does not use authentication cookies.

## G. Remaining problems and verification limits

1. **Visual browser/mobile/console verification remains manual.** Browser access was unavailable, and the Windows UI helper stopped because it could not verify the browser URL. No UI bypass was attempted. HTTP delivery, JS syntax and backend behavior were verified; this is not a claim that the browser console or every responsive layout was inspected.
2. Proposals currently cover base village CREATE/UPDATE fields. Dedicated population/history/landmark/agriculture/facility/source proposal types and DELETE are not implemented. Existing related records are readable and preserved.
3. `/villages` remains an unbounded compatibility list; new clients should use the bounded `/villages/search` endpoint. Pending/history lists return bounded arrays with page/size, so clients must page through them.
4. The frontend intentionally keeps login tokens only in memory. A page refresh requires login; roles changed by an administrator require a new login. There is no persistent login/refresh-token feature.
5. No OpenAPI dependency was added. `docs/API.md` supplies the API reference without adding compatibility risk or runtime dependencies.

## H. Exact manual testing steps

### VS Code and local startup

1. Open the existing workspace. Run `git status --short` and confirm branch `relational-village-data`; review the pre-existing and new work before committing anything.
2. Keep your existing `.env`. Check its local settings privately. Do not display it in shared terminals/screenshots. Ensure PostgreSQL 18 is running and the local `qaryati_test_db` exists in pgAdmin.
3. Port 8081 was left free after stopping only this task's smoke instance. In Run and Debug, select **Run Qaryati**, then F5. Alternatively use the documented `scripts/run-local.ps1` invocation. If you see a conflict, use the README's PID inspection commands and stop only a known old project instance.
4. Expect Flyway to validate V1–V6, the app to start on 8081, and no generated-password warning.

### Public browser checks

1. Open `http://localhost:8081/`. Confirm five cards, RTL layout and links to account/contributions.
2. Search `سبسطية`, then `Battir`; confirm the matching village. Clear search, filter **نابلس** and confirm two results. Change Arabic/English/governorate sorting.
3. To exercise a second page with the five existing villages, open `/api/v1/villages/search?size=2&page=1&sortBy=nameEn`; the UI currently uses six cards per page, so five seeds correctly fit on one page.
4. Follow **الملف الكامل**. Verify available names/sections and clear empty states for absent facts. Check `/village.html?id=999999` and `/village.html?id=invalid` for useful messages.
5. At desktop and approximately 375 px mobile width, inspect forms/cards/tables and keyboard focus. Open browser developer tools and confirm there are no JavaScript errors. This visual/console step is explicitly unverified by automation.

### Role and approval workflow

Use separate browser tabs for accounts: each tab holds only its own in-memory token. Use synthetic local test proposals, never invent factual production content.

1. In `/review.html`, register separate test accounts. Log in as a VISITOR; confirm account information and public actions, with editor/admin/reviewer sections unavailable.
2. Log in with your privately configured existing ADMIN. If no ADMIN exists, configure an unregistered bootstrap email and a valid private password in `.env`, start once, then remove the optional bootstrap settings. Bootstrap never promotes an already registered VISITOR.
3. In the ADMIN user list, identify the test account IDs. Assign EDITOR to one and VERIFIER to another. Have them log in again. Do not edit `app_users.role` manually for normal workflow testing; role changes should have an audit row.
4. As EDITOR, choose **تعديل قرية**, enter an existing village ID, and click **تحميل بيانات القرية**. Check coordinates and unchanged fields are preserved. Make a clearly labeled local test change and submit. Confirm it appears as **قيد المراجعة** in **طلباتي** and the public profile remains unchanged.
5. As VERIFIER, open pending requests, then **عرض التفاصيل والمقارنة**. Inspect all fields, submit a review note, and approve. Confirm the public profile changes, the editor sees **مقبول**, and reviewer name/time/comment appear.
6. Submit another test proposal. Attempt rejection without a reason; the UI/backend should reject it. Add a reason and reject; confirm the public village remains unchanged and history shows **مرفوض** with the reason.
7. Submit two UPDATE proposals for the same village before reviewing either. Approve one. Inspect the other: it should show a conflict; approval is disallowed/returns 409. Reject it with a reason and resubmit a current draft if appropriate.
8. Submit a proposal as ADMIN and verify that account cannot review its own proposal. A different VERIFIER/ADMIN must review it. Check ordinary EDITOR and VISITOR accounts cannot use review/admin actions.
9. Change a test user's role through ADMIN and verify their old token no longer works. Logout should also revoke a session. Refreshing a page intentionally clears the in-memory login.
10. For repeatable nonpersistent workflow verification, prefer the isolated test script. It covers concurrent review as well as all of the role boundaries without altering development data.

### pgAdmin 4 read-only inspection

Connect only to your local server and `qaryati_test_db`, then use Query Tool:

```sql
SELECT version, description, success
FROM flyway_schema_history ORDER BY installed_rank;

SELECT count(*) AS villages FROM villages;

SELECT id, village_id, editor_id, change_type, status, created_at
FROM edit_requests ORDER BY id DESC;

SELECT request_id, reviewer_id, decision, comment, reviewed_at
FROM edit_reviews ORDER BY reviewed_at DESC;

SELECT user_id, changed_by, previous_role, new_role, changed_at
FROM user_role_changes ORDER BY changed_at DESC;
```

Expect V1–V6 successful and the five original villages unless you intentionally approved new ones during manual testing. Do not query/export password hashes or token hashes for screenshots. No DROP, TRUNCATE or schema reset is needed.

### Automated verification

```powershell
.\mvnw.cmd -DskipTests compile
.\mvnw.cmd test
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
.\mvnw.cmd -DskipTests package
git diff --check
git status --short
```

## I. Git status and handoff

No commit, push, merge, rebase, reset or branch switch was performed. Branch remains `relational-village-data`. `.env` is ignored and untracked. No teammates' migration was rewritten. The task's local smoke server was stopped and port 8081 is free.

Tracked modifications at handoff: `.gitignore`, `README.md`, **pre-existing** `pom.xml` changes, `QaryatiApplication.java`, `village/Village.java`, `village/VillageService.java`, `application.properties`, `static/index.html`, and `QaryatiApplicationTests.java`.

Untracked paths include both initial contributions and this task's additions: `.env.example`, `.vscode/launch.json`, `docs/`, `scripts/`, `auth/`, `common/`, `review/`, `source/`, `village/details/`, migrations V3–V6, `static/review.html`, `static/village.html`, `static/css/`, `static/js/`, and the new `auth/` and `village/` test classes. Run `git status --short --untracked-files=all` for the exact current list before staging. Files under ignored `target/` are test/build artifacts, not project changes to commit.
