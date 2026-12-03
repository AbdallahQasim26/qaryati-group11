# PostgreSQL entity relationship diagram

Reviewed on 2026-11-06 for Qais's backend milestone against PostgreSQL 18.6
with all fifteen migrations in an owned disposable cluster. Search changes add
no tables, columns, relationships, constraints or indexes. Catalog verification
still checks the complete diagram below, including every FK edge.
Name/alias matches select locality IDs; they create no relationship between
homonymous localities and impose no global name uniqueness.

Schema source: unchanged Flyway V1-V9 plus
[`V10__sourced_fact_contributions.sql`](../src/main/resources/db/migration/V10__sourced_fact_contributions.sql)
and [`V11__anchored_name_search_indexes.sql`](../src/main/resources/db/migration/V11__anchored_name_search_indexes.sql).
V12 changes search/filter functions and rebuilds those existing indexes; it adds
no table, column, relationship or new index. V13 adds local sharing identity/history
tables; V14 adds account activation/version fields, optional legacy role-change reasons,
and account-state audit history. V15 adds private local Admin credential-change
audit without storing password hashes or secrets. V16 adds source classification with its history, and conflict flags for human review. V17 adds admin activity time indexes. V18 adds typed agriculture and facility proposals. V19 adds pg_trgm GIN indexes for substring search. V20 extends locality_metadata, adds village_cultural_heritage, and adds region key indexes. V21 adds a constrained geographic region and extends the locality-type constraint. V22 adds reviewed photographs. V23 adds the community, moderation, and provenance tables. V24 extends profile privacy and appearance, links optional heritage localities, and records ambassador approval. V25 adds uploaded photo assets, independent photo submissions and audit history, legacy gallery settings and one optional cover per locality. The diagram represents V1 through V25.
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
    village_photos {
        bigint id PK
        bigint village_id FK
        bigint source_id FK
        varchar asset_key UK
        varchar title
        varchar author
        varchar original_url UK
        varchar license_url
        varchar license
        varchar alt_text
        varchar caption
        varchar taken_when
        varchar photo_kind
        int display_order
        date verified_on
    }
    locality_photo_assets {
        char asset_key PK
        bytea full_jpeg
        bytea thumbnail_jpeg
        integer byte_count
        timestamptz created_at
    }
    locality_photo_submissions {
        uuid id PK
        bigint village_id FK
        char asset_key FK
        bigint contributor_id FK
        bigint reviewer_id FK
        uuid supersedes FK
        bigint legacy_supersedes FK
        varchar status
        jsonb metadata
        boolean geographic_verified
        boolean cover_eligible
        integer display_order
        timestamptz created_at
        timestamptz reviewed_at
    }
    locality_photo_legacy_settings {
        bigint photo_id PK,FK
        boolean archived
        boolean cover_disabled
        integer display_order
    }
    locality_photo_covers {
        bigint village_id PK,FK
        uuid managed_id UK,FK
        bigint legacy_id UK,FK
    }
    locality_photo_history {
        bigint id PK
        uuid managed_id FK
        bigint legacy_id FK
        bigint actor_id FK
        varchar action
        varchar reason
        timestamptz occurred_at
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
        varchar geographic_region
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
    villages ||--o{ village_photos : ordered_photographs
    villages ||--o{ locality_photo_submissions : photo_proposals
    villages ||--o| locality_photo_covers : selected_photo
    app_users ||--o{ locality_photo_submissions : submits_photo
    app_users o|--o{ locality_photo_submissions : independently_reviews_photo
    app_users ||--o{ locality_photo_history : acts_on_photo
    locality_photo_assets ||--o{ locality_photo_submissions : stores_pixels
    locality_photo_submissions o|--o{ locality_photo_submissions : previous_version
    locality_photo_submissions o|--o| locality_photo_covers : managed_cover
    locality_photo_submissions o|--o{ locality_photo_history : managed_activity
    village_photos o|--o{ locality_photo_submissions : catalog_correction
    village_photos o|--o| locality_photo_covers : catalog_cover
    village_photos ||--o| locality_photo_legacy_settings : catalog_display
    village_photos o|--o{ locality_photo_history : catalog_activity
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
    sources ||--o{ village_photos : original_file_page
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
    community_profiles {
        bigint user_id PK
        uuid public_id
        bigint origin_id FK
        bigint residence_id FK
        varchar diaspora
        varchar bio
        varchar interests
        boolean show_origin
        boolean show_residence
        boolean volunteer
        boolean allow_contact
        boolean notifications
        varchar username
        varchar avatar
        varchar cover
        varchar preferred_language
        varchar website
        varchar roots_description
        boolean public_profile
        boolean public_membership
    }

    community_heritage_connections {
        bigint user_id PK,FK
        bigint village_id PK,FK
    }

    community_memberships {
        bigint village_id FK
        bigint user_id FK
        timestamptz joined_at
    }

    community_ambassadors {
        bigint village_id
        bigint user_id
        varchar expertise
        varchar languages
        varchar introduction
        boolean available
        bigint approved_by FK
        timestamptz approved_at
    }

    community_posts {
        uuid id PK
        bigint village_id FK
        bigint author_id FK
        varchar kind
        varchar category
        varchar title
        varchar body
        varchar source
        timestamptz created_at
        timestamptz updated_at
        boolean hidden
    }

    community_replies {
        uuid id PK
        uuid post_id FK
        bigint author_id FK
        varchar body
        timestamptz created_at
        timestamptz updated_at
        boolean helpful
        boolean hidden
    }

    community_post_reactions {
        uuid post_id FK
        bigint user_id FK
    }

    community_reply_reactions {
        uuid reply_id FK
        bigint user_id FK
    }

    community_blocks {
        bigint blocker_id FK
        bigint blocked_id FK
    }

    community_contacts {
        uuid id PK
        bigint requester_id FK
        bigint recipient_id FK
        bigint village_id FK
        varchar topic
        varchar introduction
        varchar status
        timestamptz created_at
        timestamptz decided_at
        timestamptz expires_at
    }

    community_conversations {
        uuid id PK
        timestamptz ended_at
    }

    community_messages {
        uuid id PK
        uuid conversation_id FK
        bigint sender_id FK
        varchar body
        timestamptz created_at
        timestamptz read_at
    }

    community_notifications {
        uuid id PK
        bigint user_id FK
        varchar kind
        timestamptz created_at
        timestamptz read_at
    }

    community_reports {
        uuid id PK
        bigint reporter_id FK
        varchar kind
        uuid target
        varchar reason
        varchar decision
        varchar decision_reason
        bigint moderator_id FK
        timestamptz created_at
        timestamptz decided_at
    }

    community_write_limits {
        bigint user_id FK
        varchar action
        timestamptz window_start
        integer attempts
    }

    community_report_access {
        bigint id PK
        uuid report_id FK
        bigint admin_id FK
        timestamptz accessed_at
    }

    community_documentation {
        bigint request_id PK
        varchar kind
        uuid target
    }

    app_users ||--o| community_profiles : "user_id"
    villages |o--o{ community_profiles : "origin_id"
    villages |o--o{ community_profiles : "residence_id"
    community_profiles ||--o{ community_heritage_connections : "user_id"
    villages ||--o{ community_heritage_connections : "village_id"
    villages ||--o{ community_memberships : "village_id"
    app_users ||--o{ community_memberships : "user_id"
    community_memberships ||--o{ community_ambassadors : "village_id,user_id"
    app_users |o--o{ community_ambassadors : "approved_by"
    villages ||--o{ community_posts : "village_id"
    app_users ||--o{ community_posts : "author_id"
    community_posts ||--o{ community_replies : "post_id"
    app_users ||--o{ community_replies : "author_id"
    community_posts ||--o{ community_post_reactions : "post_id"
    app_users ||--o{ community_post_reactions : "user_id"
    community_replies ||--o{ community_reply_reactions : "reply_id"
    app_users ||--o{ community_reply_reactions : "user_id"
    app_users ||--o{ community_blocks : "blocker_id"
    app_users ||--o{ community_blocks : "blocked_id"
    app_users ||--o{ community_contacts : "requester_id"
    app_users ||--o{ community_contacts : "recipient_id"
    villages ||--o{ community_contacts : "village_id"
    community_contacts ||--o| community_conversations : "id"
    community_conversations ||--o{ community_messages : "conversation_id"
    app_users ||--o{ community_messages : "sender_id"
    app_users ||--o{ community_notifications : "user_id"
    app_users ||--o{ community_reports : "reporter_id"
    app_users |o--o{ community_reports : "moderator_id"
    app_users ||--o{ community_write_limits : "user_id"
    community_reports ||--o{ community_report_access : "report_id"
    app_users ||--o{ community_report_access : "admin_id"
    edit_requests ||--o| community_documentation : "request_id"
```

## Keys, consistency and normalization

| Relation | Important constraints and meaning |
| --- | --- |
| `villages` | Identity PK is independent of names; no global name uniqueness. Arabic name required; English name and governorate nullable. Coordinates are nullable and range-checked. |
| `village_names` | Unique `(village_id, name, language_code, name_kind)`. CURRENT/FORMER/ALTERNATIVE/TRANSLITERATION; source nullable for existing legacy names. New alias proposals cannot publish CURRENT names. |
| `village_population` | Required nonnegative value, year 1800–2200 and source. Unique `(village_id, reference_year, source_id)` distinguishes source/year observations; observation type is CENSUS/ESTIMATE/PROJECTION/UNKNOWN. |
| `village_photos` | Required source and verification date. Unique content digest, original URL, and `(village_id, display_order)`. Gallery order breaks ties after cover policy and any manual selection. |
| `locality_photo_assets` | Content-addressed optimized pixels and separate size limits for the full image and thumbnail. |
| `locality_photo_submissions`, `locality_photo_history` | Immutable proposal metadata per revision, separate contributors and reviewers, localized attribution, incremental audit events and no public pending image. |
| `locality_photo_covers`, `locality_photo_legacy_settings` | One nullable manual choice per locality and reversible catalog display settings. Mutations lock the locality row. |
| `village_history_events` | Required locality, title and source; year/description nullable in the legacy schema. New proposal service/typed table impose stronger description requirements without rewriting old rows. |
| `village_landmarks`, `village_agriculture`, `village_facilities` | Typed descriptive fields and locality FKs; source nullable for legacy compatibility. New landmark contributions require evidence. No agriculture/facility contribution category is claimed. |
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

Published knowledge stays relational. Separate proposal tables avoid an arbitrary
fact JSON blob while preserving the existing identity-draft `proposed_data` API.
Publication JSON before/after snapshots and importer report JSON are audit records,
not query-time replacements for population/history/landmark/name relations.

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
name uniqueness. Leading-wildcard substring matches still need a scan. The duplicate key is a
service-computed exact proposal key, not proof that two natural-language claims
are semantically the same. FK columns do not automatically receive indexes in
PostgreSQL; indexes are selected for actual query/lock paths rather than claiming
every possible FK lookup is optimized.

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
