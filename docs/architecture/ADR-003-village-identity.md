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

Limitation: the existing public CREATE draft requires a governorate and does not
carry historical classification/district fields. New historical identities with
only a documented district cannot yet use that route. This decision preserves
existing historical identities and does not claim that creation case is complete;
extending the identity-proposal DTO/verification policy is remaining work.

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
