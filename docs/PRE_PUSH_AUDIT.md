# Pre-push audit and release verification

Date: 2026-11-01. Branch: `relational-village-data`. This supersedes the verification/Git status in the initial implementation report.

## Release decision

**Tested working tree: ready for team code review. Current staged snapshot: READY TO PUSH — NO.**

The code passes all 33 Java tests with no skips and all 14 browser checks. However, the 55 files staged before this audit were deliberately left byte-for-byte unchanged in the index. The fixes below are unstaged, and the new browser script and this report are untracked. Committing only the current index would omit verified repairs, including the broken admin role selector fix. Review and stage those repairs manually before committing/pushing. No commit, push, merge, reset, rebase, branch switch or staging action was performed.

## 1. Problems found and repaired

| Finding | Repair and evidence |
| --- | --- |
| The runner trusted a matching URL and a responding port; it did not prove database ownership or reject skipped suites | Validate executable paths, pg_ctl exit/timeout, owned PostgreSQL PID/command, server data directory, run marker and fresh Surefire reports. Java independently checks the actual data directory before Flyway initializes. Full runner rejects missing/skipped/failed tests. |
| A full UPDATE loaded before another publication could be submitted with a newly captured server snapshot and overwrite fields the editor had never seen | Add profile `revision` and optional submission `baseHash`; the browser sends it. Submission locks/checks the current village and returns 409 without creating a request if stale. Regression failed before the repair and passes afterward. |
| A verifier's authority captured before role revocation could still authorize a write after the role changed | Submission/review services recheck the database role with a share lock held through the transaction. Regression with captured stale authority failed before the fix and now receives 403. |
| Arabic translation of role options changed their effective submitted values because the HTML options had no explicit value attributes | Preserve `VISITOR`, `EDITOR`, `VERIFIER`, `ADMIN` as explicit option values. Real browser tests detected the broken selector, then verified successful role changes through the UI after repair. |
| A network failure during logout left the local login and draft in place; drafts also survived session reset | Clear local session, privileged sections and draft fields even if remote logout fails, with an accurate Arabic message. Ignore responses belonging to an older session. Browser checks cover offline logout and revocation/draft clearing. |
| Unknown-email login returned before the BCrypt check | Perform the BCrypt comparison against a random dummy hash for unknown accounts. It is not a hardcoded administrator/account or a stored credential. |
| Core race/rollback and actual browser interactions lacked direct coverage | Add same-request concurrent reviewers, real audit-write failure/rollback, stale-load and current-revision tests, precise role audit assertions, malformed/multiple-session checks, sorting content and real HTTP checks. Add isolated headless Edge coverage. |

No existing test was disabled or weakened. The original 25 tests were retained; eight additional Java tests bring the total to 33.

## 2. Modified and created files

Paths are relative to the repository. These are the audit's changes on top of the existing staged contributions.

| File | Reason |
| --- | --- |
| `scripts/test-local.ps1` | Ownership checks, environment isolation/restoration, startup/error cleanup, mandatory zero-skip report validation, Maven verify/package, optional browser phase |
| `scripts/browser-smoke.mjs` **new** | Fresh-profile headless browser checks against a packaged application and disposable database only |
| `src/main/java/com/group11/qaryati/auth/AuthController.java` | BCrypt check for unknown accounts |
| `src/main/java/com/group11/qaryati/review/EditDtos.java` | Optional validated client snapshot field |
| `src/main/java/com/group11/qaryati/review/EditRequestService.java` | Current-role locks, atomic submission snapshot/existence check and stale-loaded-draft rejection |
| `src/main/java/com/group11/qaryati/village/details/VillageProfileResponse.java` | Additive revision field |
| `src/main/java/com/group11/qaryati/village/details/VillageProfileService.java` | Consistent read snapshot and revision |
| `src/main/resources/static/js/review.js` | Send revision, clear sessions/drafts reliably and guard responses from old sessions |
| `src/main/resources/static/review.html` | Stable role option values while retaining Arabic labels |
| `src/test/java/com/group11/qaryati/QaryatiApplicationTests.java` | Database identity guard, real HTTP server, expanded security/transaction/concurrency coverage and log-safe failure output |
| `README.md` | Accurate full verification/browser commands, identity guard, applied migration policy and local launch-file status |
| `docs/API.md` | Additive `revision`/`baseHash` contract and 409 behavior |
| `docs/IMPLEMENTATION_REPORT.md` | Mark the previous report as historical and link to this audit |
| `docs/PRE_PUSH_AUDIT.md` **new** | This release audit and manual handoff |

V1–V6 migration contents, `.env`, the Git index and the branch were checked against their captured starting state and are unchanged. `pom.xml` was not altered by this audit. `.vscode/launch.json` remains untracked and unchanged. A separate untracked `Qaryati  - 2026 Fall.pdf` appeared during the audit and was left untouched/unadded.

## 3. Actual commands and final test results

| Command/check | Passed | Failed | Errors | Skipped | Result |
| --- | ---: | ---: | ---: | ---: | --- |
| `.\mvnw.cmd clean test` | 5 | 0 | 0 | 28 | BUILD SUCCESS; clean compile and unit tests only, deliberately insufficient for release |
| `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests` — Maven verify phase | **33** | **0** | **0** | **0** | **BUILD SUCCESS**, executable JAR built |
| Same command — headless browser phase | **14 checks** | **0** | — | **0** | **BROWSER VERIFIED** |
| JS syntax and staged/unstaged whitespace checks | Pass | — | — | — | No syntax/whitespace errors |

The Java suite consists of **28 PostgreSQL integration tests and 5 unit tests**. The browser checks are separate from the JUnit count and are not presented as additional JUnit tests.

An initial verified baseline executed all original 25 tests without skips. The new stale-authority/stale-load regressions then produced one failure and one error before repair; subsequent suites passed. Browser verification initially found a Windows module-path error in the new harness and then the real role-option bug. Both were repaired; the final complete run passed. These failed intermediate runs were not ignored or counted as successful verification.

Final artifacts are under ignored `target/`: `surefire-reports/`, `release-verification.log`, `qaryati-0.0.1-SNAPSHOT.jar`, and `browser-results/` (application log and inspected mobile screenshots). The optional driver is pinned to Playwright 1.64.1 under `target/browser-qa`; it adds no runtime/project dependency. The driver uses the [documented Microsoft Edge channel launch API](https://playwright.dev/docs/api/class-browsertype#browser-type-launch-option-channel) with a new temporary profile.

## 4. Disposable database and process verification

- All tests used a new cluster at `target/postgres-test-<run-id>/data`, a dynamically allocated loopback port and a new `qaryati_test_db`. No `.env` values are used by this runner.
- The process PID, command line and `SHOW data_directory` must match the generated cluster before `createdb` or Maven runs. Java checks the same identity and the run marker before Spring/Flyway can mutate anything.
- Inherited libpq settings are cleared for test commands and restored afterward. Command-line hosts, ports, users and maintenance database are explicit. Interactive password prompts are disabled.
- Flyway **V1 through V6** ran successfully from scratch. The tests verify all six successful history entries and exercise the real tables, unique constraints, relational sources, sessions, role audits and review writes. No V7 was necessary, and no applied migration was edited.
- The browser phase starts the real packaged application on another temporary loopback HTTP port with explicit disposable datasource settings and a generated, test-only bootstrap password. It never uses the developer's users or village records.
- Positive cleanup: successful runs stop their PostgreSQL cluster. Failure cleanup was also verified using an ignored derived runner that intentionally throws instead of invoking Maven: it exited nonzero and stopped its newly created cluster.
- Startup collision was tested with an ignored derived runner targeting the already occupied HTTP port 8081. pg_ctl startup failed; the guard rejected it before database creation/connection commands. The original port owner was preserved.
- Port 8081 belonged to the pre-existing Qaryati Java process **27836** and was not stopped. The audit never connected to the developer's PostgreSQL database or Neon. Only the audit's own headless browser/application/test PostgreSQL processes were closed.

Never run `mvnw clean` while the isolated runner is active: the cluster is inside `target/`. Clean builds here ran between completed/stopped isolated runs.

## 5. Security review

Verified registration always returns VISITOR even with injected role JSON; BCrypt stores a hash, not the submitted password. Responses omit password/hash fields. Valid/invalid login, token shape/hash storage, expiry, revocation, independent sessions and logout are tested. Password and token DTO string representations remain redacted. No default `UserDetailsService` is created; no generated-security-password warning was observed in the packaged test application.

Anonymous protected requests receive 401; authenticated wrong-role users receive 403. EDITOR cannot review, VERIFIER cannot submit, VISITOR cannot mutate, and only ADMIN manages roles. Role changes record user/actor/old role/new role/timestamp and revoke affected sessions. Invalid role/user operations do not revoke an unrelated valid session. Bootstrap idempotence and existing-account preservation remain covered; the browser application also bootstraps and logs into a real synthetic admin.

Review tests verify PENDING/nonpublication, approval, rejection/reason, ownership, self-review prohibition, repeated decisions, same-request concurrency and different-request conflicts. A forced unique-constraint failure at the final audit write proves that published fields, synchronized names and request status roll back together. Role authorization stays valid through the transaction via database locking.

Staged and working source scans found no private-key/token/credential-URL markers or copies of local password/secret values. Findings were reported only as file/line metadata, without printing secret values. `.env` is ignored and untracked; build outputs, browser driver and diagnostic files are not tracked. This is a focused repository check, not a guarantee about all possible credentials or unrelated Git history.

## 6. Frontend and API verification

Actual headless browser interactions passed for:

1. Five seeded villages, Arabic/English search, governorate filter, English sort and profile navigation.
2. RTL layout, mobile profile rendering, missing-data states and no horizontal overflow.
3. Literal rendering of hostile HTML text and rejection of JavaScript citation links (an explicitly synthetic browser response for this rendering test only).
4. Invalid/missing profile messages.
5. Registration, login and VISITOR-only interface.
6. ADMIN user listing/role changes and distinct EDITOR/VERIFIER interfaces.
7. EDITOR submission, unpublished pending data, VERIFIER approval and editor history.
8. Required rejection reason and unchanged published record count.
9. ADMIN approval and actual first/second-page homepage navigation after seven synthetic test villages exist.
10. UPDATE prefill with preserved coordinates/revision.
11. Role revocation invalidating the old session and clearing drafts.
12. Offline logout clearing local authentication and privileged sections.
13. Arabic invalid-login feedback.
14. No unexpected page-runtime, console or resource errors; mobile admin view has no horizontal overflow.

Expected 401/404 responses and the deliberately aborted offline request are classified as negative test cases, not hidden unexpected failures. The screenshots `profile-mobile.png` and `review-mobile.png` were also visually inspected. Browser fixtures are synthetic and confined to the disposable cluster. Relational populated/optional source responses are verified separately through real PostgreSQL integration tests.

The real HTTP test also verifies public pages/assets/API delivery and unauthorized mutation against a live random-port servlet server, rather than relying exclusively on MockMvc.

## 7. Remaining limits

- The current index still omits these fixes. This is the immediate pre-push blocker and requires the user's manual review/staging, which this task explicitly prohibited automating.
- The running port-8081 development instance predates the repairs; restart it through its owning VS Code/terminal when convenient. Do not kill an unknown process.
- Browser verification used installed Microsoft Edge at desktop and 375 px width. Other browsers, physical devices, exhaustive accessibility and load testing are not claimed.
- The intentionally optional related-record proposal types and DELETE remain outside the implemented base-village CREATE/UPDATE workflow. No claim is made that those operations exist.
- Plain `mvnw test` still skips integration tests when the safe disposable identity is unavailable. Use the documented runner for release verification; it cannot report success with skips.

No unresolved automated failure or known critical authorization/publication defect remains in the tested working tree. This does not imply production deployment or an exhaustive security certification.

## 8. Exact manual handoff

1. In VS Code Source Control, inspect **Changes** as well as the existing **Staged Changes**. Review the 14 paths in section 2, including the new browser script/report. Stage only the reviewed repairs manually; do not discard or reset the original staged work.
2. Decide whether to share `.vscode/launch.json` and whether the separately supplied PDF belongs in Git. Neither was staged automatically. Keep `.env`, `target/` and the optional driver excluded.
3. After staging, run:

   ```powershell
   git diff --cached --check
   git diff --cached --stat
   git ls-files -- .env
   git status --short
   ```

   The `.env` command must print nothing. Check that the staged diff contains the role option values, revision checks, current-role locks and hardened runner, not only the original staged versions.
4. If any code changes after this report, rerun:

   ```powershell
   npm.cmd install --prefix target/browser-qa --no-save --no-package-lock playwright@1.64.1
   powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
   ```

   Expect **33 Java tests, 0 failures/errors/skips**, followed by **14 browser checks passed**. Do not point its identity variables at the normal development database.
5. Stop/restart your existing Qaryati instance using its own VS Code stop/F5 or terminal Ctrl+C/launcher. Check the local Arabic UI with your own accounts privately. No schema update is needed beyond already applied V6.
6. Once the reviewed staged snapshot contains the verified repairs and the team review is complete, make the Git commit and push yourself. This audit performed neither action.
