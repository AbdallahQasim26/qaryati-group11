# API reference

All paths below start with `/api/v1`. JSON request/response bodies use English identifiers. Send authenticated requests with `Authorization: Bearer <accessToken>`. Never put tokens in URLs. Public GETs do not require authentication.

| Method and path | Access | Behavior |
| --- | --- | --- |
| GET `/villages` | Public | Existing compatibility list |
| GET `/villages/search?name=&governorate=&page=0&size=6&sortBy=nameAr` | Public | Arabic/English substring search, exact case-insensitive governorate, page size 1–50 |
| GET `/villages/{id}` | Public | Basic village DTO; missing village 404 |
| GET `/villages/{id}/profile` | Public | Base fields, names, population, history, landmarks, sources, agriculture, facilities and a `revision` snapshot identifier |
| GET `/villages/{id}/names`, `/population`, `/history`, `/landmarks`, `/sources` | Public | Existing section DTO lists |
| GET `/villages/{id}/population/latest` | Public | Latest population; 204 if absent, 404 for missing village |
| POST `/auth/register` | Public | `{email, displayName, password}` → 201 VISITOR user DTO; duplicate email 409 |
| POST `/auth/login` | Public | `{email, password}` → `{tokenType, accessToken, expiresAt, user}` |
| GET `/auth/me` | Authenticated | Current user DTO, never a password hash |
| POST `/auth/logout` | Authenticated | Revoke current token → 204 |
| POST `/edit-requests` | EDITOR, ADMIN | Draft → 201 `{id,status:"PENDING"}` |
| GET `/edit-requests/mine?page=0&size=50` | Authenticated | Own request summaries, reviewer and decision; size 1–100 |
| GET `/edit-requests/pending?page=0&size=50` | VERIFIER, ADMIN | Pending request summaries; size 1–100 |
| GET `/edit-requests/{id}` | Owner, VERIFIER, ADMIN | `{request, proposed, current, conflict}`; other users 403 |
| POST `/edit-requests/{id}/review` | VERIFIER, ADMIN | `{decision:"APPROVED" or "REJECTED",comment}` → final summary |
| GET `/admin/users?page=0&size=20` | ADMIN | Stable page DTO (`content`, `number`, `size`, `totalElements`, `totalPages`, `first`, `last`); size 1–100 |
| PATCH `/admin/users/{id}/role` | ADMIN | `{role:"VISITOR" or "EDITOR" or "VERIFIER" or "ADMIN"}`; audit and revoke target sessions |

Search `sortBy` accepts `id`, `nameAr`, `nameEn`, `governorate`; ordering is ascending with an ID tie-breaker. Page indexes start at zero. The compatibility `/villages` route returns all records; prefer `/search` for larger datasets.

Proposal format (synthetic example, no historical claims):

```json
{
  "changeType": "UPDATE",
  "villageId": 1,
  "draft": {
    "nameAr": "اسم اختباري",
    "nameEn": null,
    "governorate": "Nablus",
    "latitude": null,
    "longitude": null,
    "locationDescription": null,
    "nameOrigin": null
  }
}
```

UPDATE is a **complete replacement of base fields**, so first fetch the profile and retain unchanged values. CREATE requires `villageId:null`; UPDATE requires a positive existing ID. Name/governorate are required. Coordinates must be within geographic bounds. Long descriptions are capped at 10,000 characters. Related records are preserved. DELETE is unsupported.

For UPDATE, also send the profile's `revision` as optional top-level `baseHash` (32 lowercase hexadecimal characters). If the published record changed after it was loaded, submission returns **409** without creating a request. The browser always sends it. Older clients omitting this additive field retain the existing snapshot-at-submission behavior, including conflict checks at approval. CREATE must not send `baseHash`. The revision is a change detector, not a security credential.

Review details return both complete proposed and current base fields. For CREATE, current is null until publication. `conflict:true` indicates a pending UPDATE is stale; approval will fail. Reviewers cannot review their own requests. Rejection comments must be nonblank and at most 2,000 characters. Repeated or conflicting approvals return 409 and leave the pending request and published data consistent. The entire publication/review is transactional.

Typical errors: 400 invalid body/parameters; 401 missing/expired/revoked token or invalid login; 403 wrong role/self-review/another editor's proposal; 404 missing resource; 409 duplicate email/already reviewed/stale publication. Controller error bodies contain `time`, `status`, `message`; security-filter errors contain `error`. No SQL details or credentials are intentionally returned.
