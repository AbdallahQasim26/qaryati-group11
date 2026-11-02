# Offline locality import

Requirements: Java 21, Maven wrapper dependencies, local PostgreSQL, and a local `.env` containing DB_URL, DB_USER, DB_PASSWORD. Values are parsed as data and never echoed. The CLI refuses non-loopback URLs, embedded credentials, URL parameters, and cloud targets (including Neon). No passwords or database dumps belong in Git.

## Review first

From the repository root in PowerShell:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1
Get-Content -LiteralPath .\target\locality-import-preview.json -Encoding UTF8
```

This is read-only, including on a V8 development database. It does not run Flyway, bootstrap accounts or create import audit rows. `schemaReady: false` on V8 is expected. The report shows the exact file SHA-256, existing IDs, every planned field/fact/reference addition, skips, validation failures and manual-review issues. Nonzero validation/review counts cause a nonzero CLI exit.

The script compiles with the `locality-tools` Maven profile into ignored `target/locality-build/`, keeping CLI verification separate from IDE-produced classes. The repository's Java target remains 21; `.vscode` is untouched.

## Apply only after reviewing the file, sources and preview

Use the checksum printed in the reviewed report; the concrete release command is recorded in DATA_IMPORT_REPORT.md. Example workflow with the exact reviewed value loaded from that report:

```powershell
$reviewed = Get-Content -LiteralPath .\target\locality-import-preview.json -Raw -Encoding UTF8 | ConvertFrom-Json
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -Apply -Migrate -ApproveSha256 $reviewed.datasetSha256 -Report target/locality-import-applied.json
```

`-Migrate` is explicit authorization for V9 schema installation; it is never allowed on a dry-run. Only V9 may be pending, and Flyway targets 9. It preserves V1–V8 checksums. Schema migration is a separate Flyway transaction; if the subsequent data transaction fails, V9 can remain installed while locality changes roll back. Omit `-Migrate` if V9 is already installed.

`-Apply` always previews again, then replans inside a serializable transaction under an advisory lock and table locks. Any invalid or ambiguous row blocks the entire batch. Database exceptions roll back every locality/fact/source addition in that apply. Ordinary application startup does not execute this tool. Back up the local database using the user's normal backup practice before an approved apply; the tool does not alter roles, reset passwords, recreate databases, or contact a cloud database.

## Matching and idempotency

1. Validate versioned JSON, keys, lengths, Unicode Arabic name, dates, external ID syntax, source URLs/references, classifications, paired coordinate ranges/precision and population year/method.
2. Reject repeated external IDs/providers, repeated keys and normalized same-region input identities. Different regions can legitimately share names.
3. Match credible external IDs; contradictory IDs or external ID/name/region disagreement require review.
4. Otherwise query indexed canonical/alternate normalized names for candidates. Auto-match only one candidate agreeing on both Arabic and English identity within the same sourced region. A single matching name/region is REVIEW. Historical matching requires the historical district and never guesses a modern governorate.
5. Preview missing metadata, IDs, aliases, coordinates, observations, events and references. Retain all published canonical/user content. Population identity uses locality/year/source and an explicit observation type; differing values for the same locality/year across sources are also held for manual scope review instead of silently preferring the newest inserted row.
6. Apply append-only additions and record the exact checksum/report. Applying the same file again produces SKIP for all 38 release records. Multiple observations from different sources remain distinct and are not added together as a population total.

Spelling normalization is a candidate aid, not fuzzy identity proof. Transliteration differences are resolved with sourced aliases and stable IDs. The tool does not automatically equate similar names or a shared historical/current entity.

## Input format

Only UTF-8 JSON version 1 is currently supported; CSV is not accepted or inferred. See `ImportDataset.java` and the release JSON for the complete nested contract. Top-level keys are `schemaVersion`, `title`, `sources`, `localities`. Every fact refers to an existing source key. Every locality needs an Arabic name, stable external ID, identity source and verification date. Unknown types are null; historical status must be explicit, including UNKNOWN. Optional aliases, population and history are arrays; absent facts stay absent.

Coordinates require a source, a verified flag, a CURRENT/HISTORICAL kind, both values and at most six decimal places. Source checks must already have been done by the curator. Population requires a nonnegative count, reference year and CENSUS/ESTIMATE/PROJECTION; the tool does not infer an observation year from a retrieval date. No Wikipedia article body is automatically scraped or translated.

Files are limited to 25 MB by the CLI and 10,000 localities per batch. Unknown fields are rejected by the JSON mapper. Use smaller reviewed batches for substantial updates. HTTP URLs are metadata only; the importer never dereferences them.

## Disposable verification

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
```

The runner creates a fresh loopback PostgreSQL cluster under ignored target/, verifies its process and `data_directory`, migrates it, executes all Java tests, and optionally runs browser/security/RTL/accessibility checks. Java integration fixtures roll back. Browser checks first verify the original five records, then exercise the real CLI preview/apply/repeat against that owned disposable cluster and verify the imported localities. It stops only its owned cluster and preserves ignored diagnostic files.

Optional Playwright and axe-core dependencies belong under `target/browser-qa/`, not the production dependency tree. Set `QARYATI_BROWSER_CHANNEL=chrome` for Chrome; the default is `msedge`. Reports and screenshots are in `target/browser-results/`; Surefire XML is in `target/locality-build/surefire-reports/`.

## Manual review / corrections

See `data/localities/manual-review.json` and `docs/V8_DATA_AUDIT.md`. REVIEW means no automatic merge or overwrite. Resolve a disputed identity/source outside the importer, prepare a new curated file, rerun preview, and approve that new checksum. The importer deliberately refuses replacing an existing classification or conflicting observation; use a separately reviewed correction migration/process rather than weakening those checks.
