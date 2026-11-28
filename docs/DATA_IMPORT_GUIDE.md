# Offline locality import

Requirements: Java 25 LTS, Maven wrapper dependencies, local PostgreSQL, and a local `.env` containing DB_URL, DB_USER, DB_PASSWORD. Values are parsed as data and never echoed. The CLI refuses non-loopback URLs, embedded credentials, URL parameters, and cloud targets (including Neon). No passwords or database dumps belong in Git.

## Review first

From the repository root in PowerShell:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1
Get-Content -LiteralPath .\target\locality-import-preview.json -Encoding UTF8
```

This is read-only, including on a V8 development database. It does not run Flyway, bootstrap accounts or create import audit rows. `schemaReady: false` on V8 is expected. The report shows the exact file SHA-256, existing IDs, every planned field/fact/reference addition, skips, validation failures and manual-review issues. Nonzero validation/review counts cause a nonzero CLI exit.

The script compiles with the `locality-tools` Maven profile into ignored `target/locality-build/`, keeping CLI verification separate from IDE-produced classes. The repository's Java target is 25; `.vscode` is untouched.

## Geographic research and independent review

Run discovery with Python 3.12 or later. It needs no PostgreSQL connection, credentials, browser session, or third-party Python packages.

```powershell
python .\scripts\stage-locality-coverage.py --batch-size 150 --historical-details 12
python .\scripts\test_stage_locality_coverage.py
```

The tool keeps provider snapshots and pending candidates under `target/coverage-research/`. PCBS inventory pages and the pinned Palestine Open Maps index feed the candidates. Wikipedia category listings and the Wikidata snapshot are supporting discovery evidence. `--baseline` accepts another reviewed version 1 locality batch. Name overlap and external IDs flag candidates for reconciliation. A missing match does not establish identity against the live catalog.

Check any prospective new identity against `/api/v1/villages/identity-candidates?name=...` in Arabic, English, and documented aliases. Compare administrative and historical context, independent citations, and coordinates when available. Use the existing correction wizard for any matched locality. Always preserve the approved record on disagreements.

For an unmatched Gaza candidate, the optional draft command writes a local CREATE payload for the existing contribution workflow. Replace the placeholders with a candidate ID and your own evidence note. Review the payload before submitting through the authenticated contribution workflow. The contributor and the verifier must be different people.

```powershell
python .\scripts\stage-locality-coverage.py --draft 'PCBS:<eight-digit LOCCODE>' --evidence-note '<independent evidence and what it supports>'
```

Keep raw provider snapshots out of Git. The review files contain selected structured Wikidata facts under CC0, citations, and editorial decisions. PCBS, UNRWA, CBS and historical references retain their original terms. Geographic declarations and the `CAMP` type require V21.

## Current review batches

The [review folder](../data/localities/review-2026-11-28/) contains two V1 candidate files, the Lifta correction, individual Gaza proposal payloads, and separate evidence and unresolved-identity files. Generate fresh research locally with the following commands. Changes in upstream revisions require fresh review. The checked-in files pin the revisions consulted at preparation time.

```powershell
python .\scripts\stage-locality-coverage.py --batch-size 150 --historical-details 12
python .\scripts\prepare-coverage-review.py --refresh-evidence
python .\scripts\test_stage_locality_coverage.py
```

Preview each candidate file with the read-only import mode. The mode accepts missing verification dates and explicitly unverified map points for structural review. Normal apply refuses those rows even with a matching checksum.

```powershell
$review = 'data/localities/review-2026-11-28'
foreach ($name in @('gaza-candidates','palestine-1948-candidates','lifta-correction')) {
    .\scripts\import-localities.ps1 -CandidatePreview -File "$review/$name.json" -Report "target/$name-preview.json"
}
```

The Lifta correction expects the existing starter identity `Q2599091`. If the local catalog lacks that identity, apply the independently reviewed starter separately before considering the correction. For every candidate, compare aliases and exact provider IDs against the destination catalog, read the supporting sources and decide which fields to accept, correct or hold. Document the decision and reviewer in the team review. Omit any withheld coordinate pair from the approved copy.

For an identity-only Gaza contribution, submit one payload from `gaza-contribution-drafts.json` through the normal authenticated `POST /api/v1/edit-requests` or enter the same evidence in the contribution wizard. A separate authorized reviewer decides each request. That API does not carry external IDs or explicit 1948 geographic-region metadata. Use the independently reviewed V1 release path to carry those fields, and reconcile any published identity before attempting a second path. For V1, the curator creates a separate file containing only reviewed rows, fills the real verification date after approval, and sets `coordinates.verified` to true only for an independently verified pair. The checked-in research files remain untouched.

## Apply only after reviewing the file, sources and preview

Use the checksum printed in the reviewed report; the concrete release command is recorded in DATA_IMPORT_REPORT.md. Example workflow with the exact reviewed value loaded from that report:

```powershell
$reviewed = Get-Content -LiteralPath .\target\locality-import-preview.json -Raw -Encoding UTF8 | ConvertFrom-Json
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -Apply -Migrate -ApproveSha256 $reviewed.datasetSha256 -Report target/locality-import-applied.json
```

`-Migrate` is explicit authorization for V9 schema installation; it is never allowed on a dry-run. Only V9 may be pending, and Flyway targets 9. It preserves V1–V8 checksums. Schema migration is a separate Flyway transaction; if the subsequent data transaction fails, V9 can remain installed while locality changes roll back. Omit `-Migrate` if V9 is already installed.

`-Apply` always previews again, then replans inside a serializable transaction under an advisory lock and table locks. Any invalid or ambiguous row blocks the entire batch. Database exceptions roll back every locality/fact/source addition in that apply. Ordinary application startup does not execute this tool. Back up the local database using the user's normal backup practice before an approved apply; the tool does not alter roles, reset passwords, recreate databases, or contact a cloud database.

For a reviewed geographic batch, use the same file in both calls on the chosen local database after its normal Flyway upgrade through V21. The first call is read-only. The second is an explicit operator action after independent review of the preview and sources.

```powershell
$batch = 'data/localities/starter-2026-11-02.json'
$report = 'target/locality-import-preview.json'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -File $batch -Report $report
$preview = Get-Content -LiteralPath $report -Raw -Encoding UTF8 | ConvertFrom-Json
# Run the next command only after independently reviewing this exact file and report.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -File $batch -Apply -ApproveSha256 $preview.datasetSha256 -Report target/locality-import-applied.json
```

For a newly approved batch, point `$batch` at that file instead of the starter. Obtain explicit approval before running the development-database apply. The checklist and checksum protect against applying a different file after review.

## Share an approved catalog with the team

Export uses V3 and preserves explicit geographic-region declarations, portable identities, source references, historical status and location verification flags. The importer still accepts V2. A V2 record without a region field preserves any newer explicit region on the receiving side. Team members need V21 for region metadata and V22 for snapshots containing approved photographs.

```powershell
git pull --ff-only
.\scripts\share-data.ps1 -Action Export -File data/shared/public.json
.\scripts\share-data.ps1 -Action Validate -File data/shared/public.json
```

Share only the reviewed public snapshot through the team's normal GitHub review flow. Each teammate can preview and apply the reviewed snapshot after fetching it.

```powershell
git pull --ff-only
$snapshot = 'data/shared/public.json'
$report = 'target/shared-geographic-preview.json'
.\scripts\share-data.ps1 -Action Import -File $snapshot -Report $report
$preview = Get-Content -LiteralPath $report -Raw -Encoding UTF8 | ConvertFrom-Json
# Run after reviewing the preview and authorizing the local write.
.\scripts\share-data.ps1 -Action Import -File $snapshot -Apply -ApproveSha256 $preview.datasetSha256
```

After either offline importer commits, running application instances poll the existing import audit tables every two seconds by default and refresh their bounded public caches. The interval is configurable with `qaryati.cache.import-refresh-millis`. In-process publication retains its existing after-commit eviction.

## Initial locality release

The [initial review package](../data/localities/initial-seed-2026-11-28.review.json) uses the V1 schema. Its preview is read-only, including on the current V20 development database. The selected points are part of the approval scope. If any point is withheld, remove it in a new reviewed package, repeat the preview, and request approval for its new SHA-256.

`locationDescription` is optional and limited to 1,000 characters. The importer stores it for a newly inserted identity and retains any description already present on a matched identity.

```powershell
$review = 'data/localities/initial-seed-2026-11-28.review.json'
Get-FileHash -Algorithm SHA256 $review
.\scripts\import-localities.ps1 -CandidatePreview -File $review -Report target/initial-seed-review.json
```

After a separate authorized reviewer approves the exact package and included fields, generate the release with the actual decision date. Use the literal checksum recorded in review. Run schema upgrades through the existing application workflow with bootstrap disabled and a verified local backup before applying. The old `-Migrate` import flag only covers V9.

```powershell
$approval = '6e92d8a9d40cdb454059d67c593545d4a9bb06d492d5c0538738d30c271c81a3'
$approvedOn = Read-Host 'Actual approval date (yyyy-MM-dd)'
$release = 'data/localities/initial-seed-approved.json'
python .\scripts\prepare-initial-locality-seed.py release --review $review --approved-review-sha256 $approval --approved-on $approvedOn --output $release
$report = 'target/initial-seed-apply-preview.json'
.\scripts\import-localities.ps1 -File $release -Report $report
$validated = Get-Content -LiteralPath $report -Raw -Encoding UTF8 | ConvertFrom-Json
.\scripts\import-localities.ps1 -File $release -Apply -ApproveSha256 $validated.datasetSha256
```

Share the approved V1 release with the team after review. Use the V3 export/import workflow above for a snapshot of the published catalog. Test browser copies under `target/browser-results` are disposable fixtures.

### Current approved V3 snapshot for the team

Abdallah Qasim approved the [initial V1 release](../data/localities/initial-seed-approved.json) and the [major-city and Haris supplement](../data/localities/major-cities-haris-approved.json) on 2026-11-28. The [current V3 public snapshot](../data/shared/public.json) contains 156 localities, 150 sourced points, 269 population observations, 106 facility records and 103 approved photo records. Use the matching repository revision with the photo assets and take a private backup of the target local database. Run the app once through V22 with the bootstrap disabled to apply the normal Flyway migrations on your own local database before importing. Close or stop your own old app first if it is still on port 8081.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -DisableBootstrap
```

In a separate PowerShell window in the repository after receiving the reviewed files:

```powershell
$snapshot = 'data/shared/public.json'
$expected = '85ff54b3c372a37f9326ecee0d153d38609b67bbaa5d4dfcf40032511e76cc3f'
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $snapshot).Hash.ToLowerInvariant() -cne $expected) {
    throw 'Unexpected V3 snapshot'
}
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\share-data.ps1 -Action Validate -File $snapshot -Report target/team-seed-validation.json
if ($LASTEXITCODE -ne 0) { throw 'V3 validation failed' }
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\share-data.ps1 -Action Import -File $snapshot -Report target/team-seed-preview.json
if ($LASTEXITCODE -ne 0) { throw 'Inspect the preview for conflicts before applying' }
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\share-data.ps1 -Action Import -File $snapshot -Apply -ApproveSha256 $expected -Report target/team-seed-applied.json
```

The identical workflow applies to Abdullah, Ayham, Qais, and Ali. The import keeps recipient-local numeric IDs and stops on divergent data. Team members must resolve a conflict before apply. The automated work neither commits the files nor transfers them to GitHub.

If the local database has the old 38-row starter and its V3 preview reports baseline differences, preview and apply the initial V1 below and then the [approved major-city and Haris V1 supplement](#approved-major-city-and-haris-supplement). This prepares the published classification, coordinates and provenance before adopting V3 identities. Resolve unrelated local variations separately. Repeat the V3 preview after the V1 files succeed and apply V3 when the preview is clean.

```powershell
$approved = 'data/localities/initial-seed-approved.json'
$approvedSha = '5d5467f2d486319914ea0092d1385041c5f050d6d0996b0af1198cd6042b5c72'
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $approved).Hash.ToLowerInvariant() -cne $approvedSha) {
    throw 'Unexpected approved V1 release'
}
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -File $approved -Report target/team-approved-v1-preview.json
if ($LASTEXITCODE -ne 0) { throw 'Inspect V1 conflicts before applying' }
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -File $approved -Apply -ApproveSha256 $approvedSha -Report target/team-approved-v1-applied.json
```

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
## Approved major-city and Haris supplement

To preview and apply the approved V1 supplement on a current local V21 database, verify the checksum before running either command. Use the same local backup and dry-run procedure described above. Do not use the review-only JSON as the release file.

```powershell
$release = 'data/localities/major-cities-haris-approved.json'
$releaseSha = '13615edab4f411ef50f0ff63ba288c6eaa829bf6d89e62e9aef79465bbcc6780'
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $release).Hash.ToLowerInvariant() -cne $releaseSha) {
    throw 'Unexpected Haris and major-city V1 release'
}
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -File $release -Report target/team-major-cities-preview.json
if ($LASTEXITCODE -ne 0) { throw 'Inspect V1 conflicts before applying' }
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -File $release -Apply -ApproveSha256 $releaseSha -Report target/team-major-cities-applied.json
```

## Resuming profile enrichment

1. Create a read-only inventory with `node scripts/audit-locality-profiles.mjs target/profile-completeness.json --photos` against the running local app. Omit `--photos` for the legacy V21 API. The report distinguishes stored observations from photo URLs that returned real JPEG bytes.
2. Run `python scripts/discover-locality-enrichment.py target/profile-completeness.json target/profile-evidence-checkpoint.json`. Resume with the same checkpoint. A curator can pass --selected-files with a JSON mapping of locality IDs to exact Commons file names to check additional candidates. It contains candidate file links and provider evidence, so keep it outside the public snapshot. Inspect the locality scope, license, attribution, source dates and file contents before curating any match.
3. Stage selected V1 batches using `prepare-census-enrichment.py`, `prepare-historical-enrichment.py`, or `prepare-photo-enrichment.py`. Their `--help` lists the inputs. For PCBS, export PDF Table 29 pages 116–130 as individual layout-preserving UTF-8 text files named `enrichment-census-<page>.txt`; the assembler checks column sums, code uniqueness, matched governorate and original locality scope. For alternate spellings, `--selected-codes` accepts a candidate Wikidata-to-PCBS code mapping and still enforces locality scope and conflict checks. Curated photo rows use `localId[@order]|Commons filename|year or ISO date|kind|Arabic caption`.
4. Preview the candidate as shown below. Obtain explicit independent approval for the exact review SHA-256 and date, then generate the approved V1 file through `prepare-initial-locality-seed.py release`. Preview, rehearse on an isolated PostgreSQL database, and verify backup and local target before applying a release.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -CandidatePreview -File data/localities/profile-census-2026-11-28.review.json -Report target/profile-review.json
```

For the infrastructure pipeline, download the 16 English PCBS 2015 infrastructure tables, named `LOC E1A 2015.htm` through `LOC E16A 2015.htm`, into a private working folder as `pcbs-2015-01.html` through `pcbs-2015-16.html`. Pass the folder, locality registry and exact sources to `prepare-pcbs-infrastructure.py`. It checks the original column order, joins by governorate and locality code, and dates all observations to the 2015 survey. Do not conflate the old and new Askar camps or substitute a wider Jerusalem geography.

The public V3 workflow validates and transfers approved metadata and photo references. Install the same repository revision including `src/main/resources/static/images/localities/` to deliver matching bytes. Use V22 for photo snapshots. Git stores only approved 960- and 330-pixel derivatives from the attributed Commons files, plus other previously approved assets. Verify the digest of each full display asset before publication. Discovery files and held images stay in `target/`.
