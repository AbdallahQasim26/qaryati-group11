# Qaryati — Palestinian Villages Knowledge Platform

Group 11, Section 11. An Arabic-first, RTL knowledge platform for browsing Palestinian villages and reviewing proposed changes before publication. Missing historical information stays empty; the application does not generate facts or citations.

## Stack and structure

Java 21, Spring Boot **4.1.1** (the actual Maven parent), Maven Wrapper 3.10.0, PostgreSQL 18, Spring Data JPA/Hibernate, Flyway, Spring Security and plain HTML/CSS/JavaScript. No new runtime dependency is required by the improvements.

| Path | Responsibility |
| --- | --- |
| `src/main/java/com/group11/qaryati/auth` | Registration, BCrypt, hashed bearer sessions, bootstrap, role administration |
| `.../review` | Proposal DTOs, authorization, transactional publication and audit |
| `.../village` and `.../village/details` | Village listing/search and relational profile DTOs |
| `.../source` and `.../common` | Source entities and consistent API errors |
| `src/main/resources/db/migration` | Append-only versioned SQL migrations |
| `src/main/resources/static` | Arabic homepage, village profile and account/review UI |
| `src/test/java` | Unit and isolated PostgreSQL integration tests |
| `scripts` | Guarded local startup and disposable PostgreSQL test runner |

## Local setup and VS Code

1. Install JDK 21, PostgreSQL 18 (including its command-line tools), and VS Code's Java Extension Pack. The Maven Wrapper downloads Maven; a separate Maven installation is unnecessary.
2. In pgAdmin 4, create **qaryati_test_db** on your **local** PostgreSQL server if it does not exist. Give your local application user access to that database. Keep existing databases and tables.
3. Copy `.env.example` to `.env` only if `.env` does not already exist. Enter your local connection values privately. `.env` and `.env.*` are ignored; `.env.example` contains placeholders and is tracked. Never paste secrets into issues, screenshots or documentation.
4. Open this workspace in VS Code. Select **Run Qaryati** in Run and Debug and press F5. The existing local `.vscode/launch.json` launches `com.group11.qaryati.QaryatiApplication`, reads `${workspaceFolder}/.env`, and supplies `--server.port=8081`. It is currently untracked; review it before deciding to share it with the team.
5. Alternatively, run the guarded local launcher from the project root:

   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1
   ```

   It accepts only loopback PostgreSQL connections to `qaryati_test_db` and does not display environment values. `-DisableBootstrap` skips initial account creation. The execution-policy setting applies only to that child PowerShell process. Maven by itself does **not** load `.env`; use VS Code or the launcher.
6. Open `http://localhost:8081/`, `/village.html?id=1`, and `/review.html`. Village IDs are database identifiers; follow a card's **الملف الكامل** link for the correct profile.

Configuration: `DB_URL`, `DB_USER`, `DB_PASSWORD`; optional `APP_BOOTSTRAP_ADMIN_EMAIL` and `APP_BOOTSTRAP_ADMIN_PASSWORD`. The default port is 8081; `SERVER_PORT` can override it outside the fixed local launcher.

If the port is occupied, inspect it first:

```powershell
Get-NetTCPConnection -LocalPort 8081 -State Listen | Select-Object LocalPort,OwningProcess
Get-Process -Id <PID> | Select-Object Id,ProcessName,Path
```

Stop a known old Qaryati instance through its VS Code debug stop button or terminal Ctrl+C. Do not kill unknown Java processes or print their full command lines, which could contain private configuration.

## Accounts and review rules

| Role | Permissions |
| --- | --- |
| VISITOR | Public browsing, registration/login, account details and own request history |
| EDITOR | Submit CREATE/UPDATE village proposals and inspect their own requests |
| VERIFIER | Read pending proposals, inspect current/proposed fields, approve or reject others' requests |
| ADMIN | Review others' proposals, submit proposals, list users and change roles |

Public registration always creates VISITOR accounts and ignores any submitted role. Passwords require at least 12 characters and at most 72 UTF-8 bytes (BCrypt's limit). Login returns a random 256-bit bearer token valid for 12 hours. Only its SHA-256 hash is stored. The UI retains the token only in memory; refresh requires login. Logout revokes it. Roles are read from the database on every authenticated request; actual role changes also revoke the affected user's sessions. Token and password DTOs redact their string representations. Use HTTPS before any nonlocal deployment.

Bootstrap creates an ADMIN only when both bootstrap variables are configured, **no ADMIN already exists**, and that email is unregistered. It never changes an existing account, password, or administrator. It is serialized with role administration. Remove the optional bootstrap variables after initial setup. An existing VISITOR email will not be promoted by bootstrap; use a current ADMIN or an unregistered bootstrap email when there is no administrator.

An EDITOR submits a complete village draft → **PENDING** → a different VERIFIER/ADMIN compares it with published data → **APPROVED** or **REJECTED**. A rejection requires a reason. Approval locks both the request and target village, checks the published snapshot, then publishes the village, synchronizes names, and records reviewer/time/comment in one transaction. Repeated decisions and stale updates return **409**; self-review returns **403**. Rejected or pending drafts never become public. Arabic name changes preserve the prior name in the existing former-names table. Review UI loads an existing village's full base fields and `revision` before editing, including coordinates, and submits that revision as `baseHash` to reject drafts loaded before another publication. Write services recheck and lock the actor's current role for the transaction.

Current proposals cover village base fields (names, governorate, coordinates, location and name origin). The relational profile displays names, population, history, landmarks, agriculture, facilities and sources already in the database. Dedicated proposal types for those related records and DELETE remain future work; unsupported operations are rejected.

## Flyway and team integration

Flyway validates/applies migrations at startup. Hibernate uses `ddl-auto=none`; it does not recreate your schema. **Never edit the applied V1–V6 migrations**, drop schemas, truncate data, or run Flyway clean. V6 adds a role-change audit table and indexes without changing existing records. Back up the local database before applying future migrations. Teammates should agree on the next migration version (currently V7) before adding another migration.

Existing listing/search/profile routes are retained. Profile and request-item responses have additive fields. New request detail and admin listing routes are described in [docs/API.md](docs/API.md). Review history and pending lists now accept bounded pagination; clients should iterate `page`/`size` instead of assuming unlimited lists. Role changes force a new login. Error bodies use `time`, `status`, `message`; security-filter failures use `error`.

Before working, run `git status` and check the branch. Coordinate existing uncommitted files with their authors, create your own feature branch when appropriate, review diffs and tests, and submit a pull request. Do not commit `.env`, `target/`, credentials or local database files. Do not rewrite teammates' migrations or discard their changes to resolve a conflict. No Git commit, push, merge, reset or branch switch is performed by the scripts.

## Build and tests

```powershell
.\mvnw.cmd -DskipTests compile
.\mvnw.cmd test
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
.\mvnw.cmd -DskipTests package
```

`mvnw.cmd test` runs five database-independent unit tests; the 28 integration tests intentionally require the isolated runner. This command alone is **not release verification**. Do not manually point `QARYATI_TEST_DB_URL` at your normal database. The runner initializes a **fresh local PostgreSQL 18 cluster** under ignored `target/postgres-test-<random>/`, bound to loopback on a temporary port, with its own `qaryati_test_db`. It verifies the server PID and `SHOW data_directory`; the Java test initializer independently checks the path and run marker before Flyway or application beans can write. The runner provides all three identity variables (`QARYATI_TEST_DB_URL`, `QARYATI_TEST_DATA_DIR`, `QARYATI_TEST_RUN_ID`), runs **Maven verify**, builds the JAR and rejects any skipped, missing or failed test reports. It never reads `.env` or connects to Neon. Local trust authentication is confined to this disposable loopback cluster. Cleanup runs in `finally`, restores environment settings and retains diagnostics. Override `-PostgresBin` if needed. Concurrent/rollback fixtures commit only inside this disposable database. **Never run Maven clean while the runner is active**, because its database resides under `target/`.

Optional headless browser release checks (Node.js and installed Microsoft Edge required):

```powershell
npm.cmd install --prefix target/browser-qa --no-save --no-package-lock playwright@1.64.1
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
```

This launches the packaged application on a temporary loopback HTTP port against the same disposable database, with a randomly generated test-only bootstrap password kept in memory. It uses a fresh headless browser profile and does not interact with your browser or port-8081 application. Fourteen browser checks cover bilingual search, filters/sort, pagination, profile/empty/missing states, hostile text/URL rendering, registration/login, role administration, editor proposals, verifier/admin publication, rejection reasons, prefill, role revocation, offline logout and mobile overflow. No driver is added to runtime dependencies or committed. Screenshots and logs are in ignored `target/browser-results/`; running `clean` removes them and the optional driver, so reinstall the driver afterward.

Tests exercise public villages, bilingual search, filtering/pagination, profile responses, input validation, password hashing, registration role injection, login/logout/expiration, role boundaries, proposal publication/rejection, self-review, concurrent/stale decisions, real audit-failure rollback, role revocation during a request, admin audit/session revocation, real HTTP startup and idempotent bootstrap. Reports are in `target/surefire-reports/`. The initial implementation history is in [docs/IMPLEMENTATION_REPORT.md](docs/IMPLEMENTATION_REPORT.md); current release verification is in [docs/PRE_PUSH_AUDIT.md](docs/PRE_PUSH_AUDIT.md).
