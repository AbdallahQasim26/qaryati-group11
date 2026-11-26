# Deliverable A — OpenAPI and Apidog

Advanced Software Engineering · Group 11 · Qaryati

Import either [OpenAPI YAML](openapi.yaml) or [OpenAPI JSON](openapi.json) into a local Apidog project. The specification lists 45 public and protected operations. Select the local environment and set `baseUrl` to `http://localhost:8081/api/v1`, or use the disposable application's actual loopback port. [API reference](../../API.md)

Use a clean, isolated PostgreSQL instance for examples that write data. The browser test runner owns its loopback database and creates its own administrator with a random password for that run.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
```

The test named `academic API contract from registration to independent publication` executes the workflow below over HTTP, including the negative cases. It uses a new visitor, a separately bootstrapped administrator and the seeded Battir identity. The Apidog GUI import is a separate manual step.

## Authentication in Apidog

Keep `accessToken` in a local private environment variable. Copy it from a successful login or assign `pm.response.json().accessToken` to that variable in a post-response script. Avoid printing it or exporting an environment that contains it. Use `Authorization: Bearer {{accessToken}}` on protected operations. Login issues a 256-bit opaque token and stores its SHA-256 digest. Registration returns a user record with role `VISITOR`.

For a browser-style session, retain the `qaryati_session` cookie set by login and clear the Authorization header. The cookie has `Path=/api`, `HttpOnly`, `SameSite=Strict` and `Secure` on HTTPS. On cookie-authenticated writes, include `X-Qaryati-Request: 1`. If sending `Origin`, use the exact origin, including scheme and effective port. A missing marker or mismatched origin returns `403`.

## Reproducible workflow

1. Call `GET /villages/search?name=Battir&match=EXACT`. Save the matching `villages` item's `id` as `villageId`.
2. Register a unique fixture with `POST /auth/register` using `email`, `displayName` and `password`. Expect `201`. Log in with `POST /auth/login`. Expect `200`. Use the same browser-style cookie throughout the next submission.
3. Submit the JSON below with `POST /edit-requests`. Replace the ID and give the synthetic name and URL a run-specific suffix. Without the marker expect `403`. With the marker expect `201` and `PENDING`. Save the returned proposal ID. `GET /villages/{{villageId}}/names` still omits the new name.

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

4. Send `POST /edit-requests/{{proposalId}}/review` as the visitor with `{"decision":"APPROVED","comment":"Independent review fixture"}` and expect `403`. Log in as a separate test `ADMIN` or `VERIFIER` and repeat with that user's Bearer token. Expect `200`.
5. Read `GET /villages/{{villageId}}/names`, find the new name and note its returned `id` and source URL. Read `GET /villages/{{villageId}}/facts/ALTERNATIVE_NAME/{{recordId}}` to see the published record and baseline.
6. Log out with `POST /auth/logout` using the visitor's Bearer token. Expect `204`; a subsequent `GET /auth/me` with that token returns `401`.

## Related operations and errors

`CREATE` and `UPDATE` are locality identity proposals. `ADD_FACT` and `CORRECT_FACT` accept `POPULATION`, `HISTORY`, `LANDMARK`, `ALTERNATIVE_NAME`, `AGRICULTURE` and `FACILITY`. A correction uses the exact locality ID, the record ID and the `baseline` returned by its published fact endpoint as `baseHash`. Existing evidence uses `sourceId` and a claim-specific `note`. Inline evidence uses its own source fields and a note. Use either evidence shape per request.

`400` indicates invalid input, `401` missing or invalid authentication, `403` denied access or self-review, `404` a missing resource, and `409` a duplicate proposal, stale baseline or terminal review. Authentication can return `429` with `Retry-After`. External evidence requires a documented Wikidata identity for the locality and returns candidates for human review.
