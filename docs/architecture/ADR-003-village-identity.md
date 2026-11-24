# ADR-003: Locality IDs define identity; names support discovery

Status: Accepted. Date: 2026-11-04.

## Context

Palestinian localities can share names, change names, have Arabic/English
transliterations and belong to historical districts that are not present-day
governorates. V9 already introduced `locality_metadata`, sourced aliases and
external identifiers. Replacing the `villages` table or making a normalized name
globally unique would break stable references and misidentify homonyms.

## Decision

Keep `villages.id` as the stable internal identity, independent of canonical or
alternative names. Existing-locality contributions require the exact ID; no
search result or ambiguous name is automatically selected. Creating a locality
identity is a distinct reviewed CREATE; adding an alias is an ALTERNATIVE_NAME
fact; changing canonical fields is a reviewed UPDATE; adding/correcting a fact
uses its typed category and, for corrections, exact published-record ID plus a
saved baseline. Approval never rewrites the locality primary key.

Preserve V9 locality types, historical status and historical district separately
from governorate. Existing documented historical records may retain null
governorate under the established policy. Do not invent modern administrative
assignments, coordinates or identifiers to fill missing fields.

### Historical and Depopulated Localities Workflow Extension (AliFoq)

The previous limitation requiring modern governorates for all CREATE proposals has been resolved:
- The CREATE proposal workflow now fully accommodates historical, depopulated, and destroyed localities without enforcing an artificial modern Palestinian Authority governorate.
- Contributors can propose a new locality by specifying `historicalDistrict` (e.g. Mandate/Ottoman district), `historicalStatus` (`HISTORICAL`, `DEPOPULATED`, or `DESTROYED`), and optional `localityType` (`VILLAGE`, `HAMLET`, `TOWN`, etc.) while leaving `governorate` null.
- Proposal submission validates that a missing governorate is strictly permitted only when accompanied by a valid historical district and historical status.
- Upon verifier review and approval, the transaction atomically creates the `villages` record with `governorate = NULL`, links the cited source to `village_sources`, and populates `locality_metadata` (`village_id`, `locality_type`, `historical_status`, `historical_district`, `verified_on = CURRENT_DATE`, `identity_source_id`).
- The newly created historical locality is immediately indexable and discoverable via `/api/v1/villages/search?historicalDistrict=...` and map visualizers.

Names have locality-scoped uniqueness. `locality_external_ids` uses primary key
`(provider, external_id)` and unique `(village_id, provider)` so a provider identity
cannot silently identify two localities. Search normalization is a retrieval
convenience, not an identity uniqueness constraint. Alias publication does not
replace a canonical name.

The existing offline importer retains its stronger explicit matching/checksum
review contract. Candidate names/regions may be reported for review; ambiguous
or conflicting external identity matches block apply. This milestone does not
import more localities or expose the importer as a public mutation API.

## Consequences

Homonyms remain separate records. Clients must retain/select IDs and distinguish
results by available administrative/historical information. False duplicates
cannot be eliminated merely by string normalization; resolving a real duplicate
requires a separately designed explicit merge operation, which is not implemented
here. Renaming preserves ID references and review history. See
[locality model](../LOCALITY_DATA_MODEL.md), [schema](../ERD.md) and
[search contract](../SEARCH_DESIGN.md).
