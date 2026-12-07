# Deliverable A — OpenAPI and Apidog

Advanced Software Engineering · Group 11 · Qaryati

In Apidog, open **Settings → Import Data** and select either [OpenAPI YAML](openapi.yaml) or [OpenAPI JSON](openapi.json). Confirm the OpenAPI format and check the preview for 120 operations (117 application operations and three profile-specific health or information operations). Import one file per project to avoid duplicates. The default server is the public Render origin. Paths already include /api/v1 where applicable. Render exposes /healthz. The two /actuator routes describe other configured runtime profiles. For writes, select an isolated environment and set its server to the disposable application origin without /api/v1. [Apidog import steps](https://docs.apidog.com/en/manual-import-633884m0) · [API reference](../../API.md)

Use an isolated PostgreSQL instance for examples that write data. The automated demo creates a new loopback database and administrator, prints each method, path and status, then stops its own application and database.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -AcademicDemo
```

The demo runs the same HTTP workflow as the browser suite without Playwright. It uses a new visitor, a separately bootstrapped administrator and the seeded Battir identity. To execute the steps interactively in Apidog, use a separately provisioned disposable instance where you know the temporary administrator credentials.

## Authentication in Apidog

Keep `accessToken` in a private local environment value. Copy it from a successful login or set it in a post-response script with `pm.environment.set('accessToken', pm.response.json().accessToken)`. Use `Authorization: Bearer {{accessToken}}` on protected operations and clear the local value after the demonstration. Login issues a 256-bit opaque token and stores its SHA-256 digest. Registration returns a user record with role `VISITOR`. [Apidog script API](https://docs.apidog.com/en/postman-scripts-reference-593586m0)

For a browser-style session, retain the `qaryati_session` cookie set by login and clear the Authorization header. The cookie has `Path=/api`, `HttpOnly`, `SameSite=Strict` and `Secure` on HTTPS. On cookie-authenticated writes, include `X-Qaryati-Request: 1`. If sending `Origin`, use the exact origin, including scheme and effective port. A missing marker or mismatched origin returns `403`.

## Reproducible workflow

1. Call `GET /api/v1/villages/search?name=Battir&match=EXACT`. Save the matching `villages` item's `id` as `villageId`.
2. Register a unique fixture with `POST /api/v1/auth/register` using `email`, `displayName` and `password`. Expect `201`. Log in with `POST /api/v1/auth/login`. Expect `200`. Use the same browser-style cookie throughout the next submission.
3. Submit the JSON below with `POST /api/v1/edit-requests`. Replace the ID and give the synthetic name and URL a run-specific suffix. Without the marker expect `403`. With the marker expect `201` and `PENDING`. Save the returned proposal ID. `GET /api/v1/villages/{{villageId}}/names` still omits the new name.

```json
{
  "changeType": "ADD_FACT",
  "villageId": 1,
  "fact": {
    "category": "ALTERNATIVE_NAME",
    "name": "Synthetic spelling A1",
    "languageCode": "en",
    "nameKind": "ALTERNATIVE"
  },
  "evidence": {
    "title": "Synthetic demonstration fixture",
    "url": "https://example.test/academic/A1",
    "note": "Synthetic data confined to the disposable database."
  }
}
```

4. Send `POST /api/v1/edit-requests/{{proposalId}}/review` as the visitor with `{"decision":"APPROVED","comment":"Independent review fixture"}` and expect `403`. Use the separate admin's Bearer token to promote the contributor via `PATCH /api/v1/admin/users/{{memberId}}/role` with `{"role":"VERIFIER","reason":"Demonstrate independent review","expectedVersion":0}`. The old token now returns `401` from `GET /api/v1/auth/me`. Sign in as the promoted contributor and try to approve their own proposal. Expect `403` again, this time from the ownership check. As the separate admin, submit a blank comment and expect `400`, then submit the original review and expect `200`. Repeating the approved decision returns `409`.
5. Read `GET /api/v1/villages/{{villageId}}/names`, find the new name and note its returned `id` and source URL. Read `GET /api/v1/villages/{{villageId}}/facts/ALTERNATIVE_NAME/{{recordId}}` to see the published record and baseline.
6. Log out with `POST /api/v1/auth/logout` using the promoted contributor's Bearer token. Expect `204`. A subsequent `GET /api/v1/auth/me` with that token returns `401`.

## Related operations and errors

`CREATE` and `UPDATE` are locality identity proposals. `ADD_FACT` and `CORRECT_FACT` accept `POPULATION`, `HISTORY`, `LANDMARK`, `ALTERNATIVE_NAME`, `AGRICULTURE` and `FACILITY`. A correction uses the exact locality ID, the record ID and the `baseline` returned by its published fact endpoint as `baseHash`. Existing evidence uses `sourceId` and a claim-specific `note`. Inline evidence uses its own source fields and a note. Use either evidence shape per request.

`400` indicates invalid input, `401` missing or invalid authentication, `403` denied access or self-review, `404` a missing resource, and `409` a duplicate proposal, stale baseline or terminal review. Authentication can return `429` with `Retry-After`. External evidence requires a documented Wikidata identity for the locality and returns candidates for human review.
