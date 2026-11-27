# PostgreSQL entity relationship diagram

The diagram covers the 33 application tables produced by Flyway V1–V19 on
disposable PostgreSQL. V19 adds GIN indexes without changing the diagram's tables
or foreign keys. Normalized names find candidate IDs while homonymous localities
retain independent identities.

Schema source: unchanged Flyway V1-V9 plus
[`V10__sourced_fact_contributions.sql`](../src/main/resources/db/migration/V10__sourced_fact_contributions.sql)
and [`V11__anchored_name_search_indexes.sql`](../src/main/resources/db/migration/V11__anchored_name_search_indexes.sql).
V12 changes search/filter functions and rebuilds those existing indexes; it adds
no table, column, relationship or new index. V13 adds local sharing identity/history
tables; V14 adds account activation/version fields, optional legacy role-change reasons,
and account-state audit history. V15 adds private local Admin credential-change
<<<<<<< HEAD
audit without storing password hashes or secrets. V16 adds source classification with its history, and conflict flags for human review. V17 adds admin activity time indexes. V18 adds typed agriculture and facility proposals. V19 adds pg_trgm GIN indexes for substring search. V20 extends locality_metadata, adds village_cultural_heritage, and adds region key indexes. The 34-table diagram below represents V1 through V20.
=======
audit without storing password hashes or secrets. V16 adds source classification with its history, and conflict flags for human review. V17 adds admin activity time indexes. V18 adds typed agriculture and facility proposals. V19 indexes normalized substring search with `pg_trgm`.
>>>>>>> refs/remotes/origin/main
This is the application schema produced in the disposable test database, not a
claim that migrations were applied to the developer database. The diagram lists
all application tables and every column; Flyway's bookkeeping table and V8
transaction-local seed tables are excluded. `SchemaContractTests` compares this
inventory with PostgreSQL catalog metadata after real Flyway migrations.

`PK` and `FK` mark primary/foreign-key participation. `UK` marks a single-column
unique constraint; composite uniqueness is listed explicitly below. An optional
relationship on the source/target side means its FK can be null. No relationship
is inferred merely from a similarly named column.

```mermaid
erDiagram
    admin_credential_changes {
        bigint id PK
        bigint user_id FK
        varchar previous_email
        varchar new_email
        bigint previous_version
        bigint new_version
        timestamptz changed_at
    }
    shared_data_keys {
        text entity_type PK
        text local_key PK
        uuid share_id UK
        text_array known_hashes
        boolean deleted
    }
    shared_data_runs {
        bigint id PK
        text direction
        char dataset_sha256
        timestamptz recorded_at
        jsonb report
    }
    villages {
        bigint id PK
        varchar name_ar "required; not unique"
        varchar name_en "nullable; not unique"
        varchar governorate "nullable; current governorate"
        numeric latitude
        numeric longitude
        text location_description
        text name_origin
    }
    sources {
        bigint id PK
        varchar title
        varchar publisher
        text url UK
        integer published_year
    }
    village_names {
        bigint id PK
        bigint village_id FK
        varchar name
        varchar language_code
        varchar name_kind
        bigint source_id FK
    }
    village_population {
        bigint id PK
        bigint village_id FK
        bigint population_count
        integer reference_year
        bigint source_id FK
        text notes
        varchar observation_type
    }
    village_history_events {
        bigint id PK
        bigint village_id FK
        integer event_year
        varchar title
        text description
        bigint source_id FK
    }
    village_landmarks {
        bigint id PK
        bigint village_id FK
        varchar name
        varchar category
        text description
        bigint source_id FK
    }
    village_sources {
        bigint id PK
        bigint village_id FK
        bigint source_id FK
        text reference_note
    }
    village_agriculture {
        bigint id PK
        bigint village_id FK
        varchar item_name
        text description
        bigint source_id FK
    }
    village_facilities {
        bigint id PK
        bigint village_id FK
        varchar facility_name
        varchar facility_type
        text description
        bigint source_id FK
    }
    app_users {
        bigint id PK
        varchar email UK
        varchar display_name
        varchar password_hash
        varchar role
        timestamptz created_at
        boolean active
        bigint admin_version
    }
    edit_requests {
        bigint id PK
        bigint village_id FK
        bigint editor_id FK
        varchar change_type
        jsonb proposed_data
        varchar status
        timestamptz created_at
        varchar base_hash
        varchar category
        bigint evidence_source_id FK
        text evidence_note
        char submission_key
    }
    edit_reviews {
        bigint id PK
        bigint request_id FK,UK
        bigint reviewer_id FK
        varchar decision
        text comment
        timestamptz reviewed_at
    }
    auth_sessions {
        varchar token_hash PK
        bigint user_id FK
        timestamptz created_at
        timestamptz expires_at
    }
    user_role_changes {
        bigint id PK
        bigint user_id FK
        bigint changed_by FK
        varchar previous_role
        varchar new_role
        timestamptz changed_at
        varchar reason
    }
    user_account_changes {
        bigint id PK
        bigint user_id FK
        bigint changed_by FK
        boolean previous_active
        boolean new_active
        varchar reason
        timestamptz changed_at
    }
    village_location_sources {
        bigint village_id PK,FK
        numeric latitude
        numeric longitude
        bigint source_id FK
        date retrieved_on
        text verification_note
        boolean verified
        varchar location_kind
    }
    source_metadata {
        bigint source_id PK,FK
        date retrieved_on
        varchar license
    }
    locality_metadata {
        bigint village_id PK,FK
        varchar locality_type
        varchar historical_status
        varchar historical_district "nullable; separate from governorate"
        date verified_on
        bigint identity_source_id FK
        bigint classification_source_id FK
        text historical_overview
        varchar municipal_affiliation
        varchar sub_district
        varchar topography
        integer elevation_meters
        numeric land_area_dunums
    }
    village_cultural_heritage {
        bigint id PK
        bigint village_id FK
        varchar heritage_type
        varchar name
        text description
        bigint source_id FK
        timestamptz created_at
    }
    locality_external_ids {
        bigint village_id FK
        varchar provider PK
        varchar external_id PK
        bigint source_id FK
    }
    locality_import_runs {
        bigint id PK
        char dataset_sha256
        timestamptz applied_at
        jsonb report
    }
    edit_population_proposals {
        bigint request_id PK,FK
        bigint target_id FK
        bigint population_count
        integer reference_year
        varchar observation_type
        text notes
    }
    edit_history_proposals {
        bigint request_id PK,FK
        bigint target_id FK
        integer event_year
        varchar title
        text description
    }
    edit_landmark_proposals {
        bigint request_id PK,FK
        bigint target_id FK
        varchar name
        varchar category
        text description
    }
    edit_name_proposals {
        bigint request_id PK,FK
        bigint target_id FK
        varchar name
        varchar language_code
        varchar name_kind
    }
    edit_agriculture_proposals {
        bigint request_id PK,FK
        bigint target_id FK
        varchar item_name
        text description
    }
    edit_facility_proposals {
        bigint request_id PK,FK
        bigint target_id FK
        varchar facility_name
        varchar facility_type
        text description
    }
    contribution_publications {
        bigint request_id PK,FK
        bigint village_id FK
        varchar category
        bigint record_id
        bigint source_id FK
        jsonb before_data
        jsonb after_data
        timestamptz published_at
    }
    source_classifications {
        bigint source_id PK,FK
        varchar source_type
        varchar provenance_level
        varchar note
        bigint classified_by FK
        timestamptz classified_at
        bigint version
    }
    source_classification_changes {
        bigint id PK
        bigint source_id FK
        bigint changed_by FK
        varchar previous_type
        varchar previous_level
        varchar new_type
        varchar new_level
        varchar reason
        timestamptz changed_at
    }
    fact_conflict_flags {
        bigint id PK
        bigint village_id FK
        varchar category
        varchar conflict_type
        bigint_array record_ids
        jsonb details
        char fingerprint
        varchar status
        timestamptz detected_at
        timestamptz last_detected_at
        bigint reviewed_by FK
        timestamptz reviewed_at
        varchar review_note
        bigint linked_request_id FK
        timestamptz obsolete_at
    }

    villages ||--o{ village_names : names
    villages ||--o{ village_population : observations
    villages ||--o{ village_history_events : events
    villages ||--o{ village_landmarks : landmarks
    villages ||--o{ village_sources : source_links
    villages ||--o{ village_agriculture : agriculture
    villages ||--o{ village_facilities : facilities
    villages ||--o| village_location_sources : coordinate_citation
    villages ||--o| locality_metadata : classification
    villages ||--o{ locality_external_ids : identifiers
    villages |o--o{ edit_requests : optional_target
    villages ||--o{ contribution_publications : published_changes
    sources |o--o{ village_names : optional_citation
    sources ||--o{ village_population : citation
    sources ||--o{ village_history_events : citation
    sources |o--o{ village_landmarks : optional_legacy_citation
    sources ||--o{ village_sources : source_links
    sources |o--o{ village_agriculture : optional_legacy_citation
    sources |o--o{ village_facilities : optional_legacy_citation
    sources ||--o{ village_location_sources : coordinate_evidence
    sources ||--o| source_metadata : retrieval_license
    sources ||--o{ locality_metadata : identity_source
    sources |o--o{ locality_metadata : optional_classification_source
    sources ||--o{ locality_external_ids : identifier_evidence
    sources |o--o{ edit_requests : evidence
    sources ||--o{ contribution_publications : approved_evidence
    app_users ||--o{ auth_sessions : sessions
    app_users ||--o{ edit_requests : contributes
    app_users ||--o{ edit_reviews : reviews
    app_users ||--o{ user_role_changes : target_user
    app_users ||--o{ user_role_changes : administrator
    app_users ||--o{ user_account_changes : account_target
    app_users ||--o{ user_account_changes : administrator
    app_users ||--o{ admin_credential_changes : local_credential_maintenance
    edit_requests ||--o| edit_reviews : terminal_decision
    edit_requests ||--o| edit_population_proposals : typed_population
    edit_requests ||--o| edit_history_proposals : typed_history
    edit_requests ||--o| edit_landmark_proposals : typed_landmark
    edit_requests ||--o| edit_name_proposals : typed_alias
    edit_requests ||--o| edit_agriculture_proposals : typed_agriculture
    edit_requests ||--o| edit_facility_proposals : typed_facility
    edit_requests ||--o| contribution_publications : publication
    village_population |o--o{ edit_population_proposals : optional_correction_target
    village_history_events |o--o{ edit_history_proposals : optional_correction_target
    village_landmarks |o--o{ edit_landmark_proposals : optional_correction_target
    village_names |o--o{ edit_name_proposals : optional_correction_target
    village_agriculture |o--o{ edit_agriculture_proposals : optional_correction_target
    village_facilities |o--o{ edit_facility_proposals : optional_correction_target
    sources ||--o| source_classifications : reviewer_classification
    app_users ||--o{ source_classifications : classifier
    sources ||--o{ source_classification_changes : classification_history
    app_users ||--o{ source_classification_changes : classifier
    villages ||--o{ fact_conflict_flags : review_flags
    app_users |o--o{ fact_conflict_flags : optional_reviewer
    edit_requests |o--o{ fact_conflict_flags : optional_correction_request
    villages ||--o{ village_cultural_heritage : cultural_heritage
    sources |o--o{ village_cultural_heritage : optional_citation
```

## Keys, consistency and normalization

| Relation | Important constraints and meaning |
| --- | --- |
| `villages` | Identity PK is independent of names; no global name uniqueness. Arabic name required; English name and governorate nullable. Coordinates are nullable and range-checked. |
| `village_names` | Unique `(village_id, name, language_code, name_kind)`. CURRENT/FORMER/ALTERNATIVE/TRANSLITERATION; source nullable for existing legacy names. New alias proposals cannot publish CURRENT names. |
| `village_population` | Required nonnegative value, year 1800–2200 and source. Unique `(village_id, reference_year, source_id)` distinguishes source/year observations; observation type is CENSUS/ESTIMATE/PROJECTION/UNKNOWN. |
| `village_history_events` | Required locality, title and source; year/description nullable in the legacy schema. New proposal service/typed table impose stronger description requirements without rewriting old rows. |
| `village_landmarks`, `village_agriculture`, `village_facilities` | Typed descriptive fields and locality FKs. The source is nullable on legacy rows. New landmark, agriculture and facility proposals require evidence. |
| `sources`, `village_sources` | A source URL is unique when nonnull. A source may support many localities and facts; locality/source association is unique `(village_id, source_id)`. This explicit join table is the many-to-many relationship. |
| `locality_metadata` | Optional one-to-one row; required identity source and verification date, optional classification source/type/district, checked historical-status enum. A historical district is not a governorate alias. |
| `locality_external_ids` | Composite PK `(provider, external_id)`; unique `(village_id, provider)`. Required source. Providers are PCBS/WIKIDATA/OSM_NODE/OSM_WAY/OSM_RELATION/PALQUEST. |
| `village_location_sources` | One citation per locality with its own required coordinate pair/source/date. Read API only associates citation when its coordinates equal current published coordinates. `verified` and `location_kind` describe the citation. |
| `edit_requests` | Required editor, checked category/type/status; optional target for new identities. Fact category requires target/evidence/claim note and ADD_FACT/CORRECT_FACT. `base_hash` detects stale identity/fact corrections. |
| Typed proposal tables | `request_id` is both PK and request FK, so at most one row per request per typed table. Optional `target_id` FK identifies a published correction target. Service enforces exactly one matching category, locality ownership and operation/target compatibility. |
| `edit_reviews` | Unique request FK means at most one terminal decision per request. Required reviewer/decision/time; rejection reason and no-self-review are service rules. |
| `contribution_publications` | Request PK/FK means at most one publication per request. Required locality/category/record/source/after snapshot/time; before snapshot null for addition. `record_id` is qualified by category and **is not a polymorphic foreign key**. The transactional publication service creates the valid pointer. |
| `app_users`, `auth_sessions` | Unique email; checked role; only hashed session credentials stored. Sessions require user and expiry; deletion of a user cascades sessions. Role administration records administrator, old/new roles and time. |
| `source_classifications`, `source_classification_changes` | V16. One reviewer classification per source (type and PRIMARY/SECONDARY/TERTIARY provenance) with an optimistic `version`; every decision, including the first, is kept with its reason. Separate from `sources`, so its shared-data row shape is unchanged. |
| `fact_conflict_flags` | V16. A detected disagreement between two or more published records (`record_ids`, category-qualified, not FKs). Partial unique index on `fingerprint` for OPEN/DISMISSED/CORRECTION_REQUESTED keeps one live flag per exact disagreement. Checks tie reviewer, time and note to human decisions and `obsolete_at` to OBSOLETE. A flag never changes a fact. |
| `locality_import_runs` | Successful explicit offline apply audit contains exact checksum/time/report. Repeated reviewed applies can add another run; dataset checksum is intentionally not unique. |

Published knowledge stays relational. Each fact has columns for its own values and
foreign keys to the locality and source. The source metadata is stored once, so a
title or citation update does not require updating every observation. The sourced
population key includes observation year and source to retain conflicting accounts.
Separate proposal tables store typed facts. Identity proposals use `proposed_data`
for the draft. JSON snapshots preserve publication history and import outcomes.

Many locality-owned read records cascade on locality deletion as established by
V3/V7/V9. Requests/publications reference localities without delete cascade, so a
locality with review history cannot be casually deleted. There is no delete or
merge HTTP endpoint. Proposal/publication rows cascade on request deletion at the
schema level; the application exposes no request-delete operation. Audit is
application-retained, not protected against privileged direct SQL deletion.

## Relevant indexes

The schema has locality-side indexes for names, population/year, events, landmarks,
source links, agriculture/facilities and external IDs; metadata type/status and
historical district; sessions by user/expiry; request editor/ID and status/time;
role changes by user/time; and coordinate pairs. V9's normalized identity indexes
use `qaryati_normalize` and serve importer identity lookup. Search uses the
different `qaryati_search_normalize` function; those functions are not
interchangeable indexes. See [search design](SEARCH_DESIGN.md) and actual
[performance plans](PERFORMANCE.md) for search-index effectiveness.

V10 adds a unique partial `(editor_id, submission_key)` index for nonnull keys on
PENDING requests, a pending-ID index for review pages, indexes on typed correction
targets and `(village_id, request_id)` publication history. V11 adds nonunique
`qaryati_search_normalize` expression indexes with `text_pattern_ops` on canonical
Arabic/English names and aliases, supporting exact/prefix lookup without asserting
name uniqueness. V19 supplies GIN indexes for eligible substring searches. The planner
can still choose a scan for short or common terms, broad filters, and sorted counts. The duplicate key is a
service-computed exact proposal key, not proof that two natural-language claims
are semantically the same. FK columns do not automatically receive indexes in
PostgreSQL; indexes are selected for actual query/lock paths rather than claiming
every possible FK lookup is optimized.

## Transactions and locking

| Operation | Isolation and concurrency boundary |
| --- | --- |
| Submit and decide | A transaction takes the current actor lock. Approval locks the request row, then the affected locality and relevant evidence. New identity creation uses a transaction-scoped advisory lock keyed by the canonical draft because no locality row exists yet. |
| Competing approvals | The second reviewer of a request sees a terminal state after the first commits. A different request targeting the same published version must compare its baseline after locking the target. A stale comparison returns `409`. The decision, fact, evidence association and publication snapshot commit together. |
| Profiles, public statistics and administrative aggregates | Read-only `REPEATABLE READ` transactions keep the separate SQL queries on one snapshot. |
| Bulk import and shared data | `SERIALIZABLE` transactions plus a shared advisory lock coordinate explicit offline imports. An invalid or ambiguous batch does not apply partial records. |
| Role and account changes | An advisory lock coordinates last-admin protection with bootstrap. Row locks and version checks prevent conflicting assignments. The audit record and session revocation commit with the change. |

[Contribution service](../src/main/java/com/group11/qaryati/review/EditRequestService.java) · [Verification policy](VERIFICATION_POLICY.md) · [Administrative safety](ADMINISTRATION.md)

## Reproducing schema verification

Run the repository's isolated runner; never point these tests at `.env`:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
```

`SchemaContractTests` reads this Mermaid inventory, queries
`information_schema.columns` and `pg_constraint`, and asserts exact application
table/column inventory plus critical PK/unique/FK guarantees. It shares the runner's
server/data-directory ownership checks. The current five schema tests cover exact
catalog inventory and constraints plus upgrades from V9 and V11. This includes
upgrading a fresh V9 fixture to V12 while retaining existing locality IDs, pending
proposal JSON/state and its village baseline hash. V11→V12 additionally preserves
stored rows while rebuilding Unicode search keys, verified using a forced index
lookup. No migration is applied to the developer database by this workflow.
To independently inspect an already owned
disposable connection, use read-only catalog queries:

```sql
SELECT table_name, ordinal_position, column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
ORDER BY table_name, ordinal_position;

SELECT t.relname AS table_name, c.contype,
       pg_get_constraintdef(c.oid) AS definition
FROM pg_constraint c
JOIN pg_class t ON t.oid = c.conrelid
JOIN pg_namespace n ON n.oid = t.relnamespace
WHERE n.nspname = 'public' AND t.relname <> 'flyway_schema_history'
ORDER BY t.relname, c.contype, c.conname;

SELECT tablename, indexname, indexdef
FROM pg_indexes
WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
ORDER BY tablename, indexname;
```
