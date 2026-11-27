# Deliverable A — OpenAPI and Apidog

Advanced Software Engineering · Group 11 · Qaryati

In Apidog, open **Settings → Import Data** and select either [OpenAPI YAML](openapi.yaml) or [OpenAPI JSON](openapi.json). Confirm the OpenAPI format and check the preview for 45 operations. Import one file per project to avoid duplicates. Select a local environment and set its server to `http://localhost:8081/api/v1`, or use the disposable application's actual loopback port. [Apidog import steps](https://docs.apidog.com/en/manual-import-633884m0) · [API reference](../../API.md)

Use an isolated PostgreSQL instance for examples that write data. The automated demo creates a new loopback database and administrator, prints each method, path and status, then stops its own application and database.

<<<<<<< HEAD
This deliverable fulfills the mandatory requirement for **Deliverable A (API Documentation)** using **API-Dog** (or any OpenAPI 3.0 compliant tool, such as Swagger UI, Postman, or Insomnia). The entire Qaryati RESTful API surface, consisting of **48 implemented endpoints** across **8 functional domains**, has been formally specified with type-safe schemas, validation constraints, security definitions, and realistic Palestinian locality examples.
=======
```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -AcademicDemo
```
>>>>>>> refs/remotes/origin/main

The demo runs the same HTTP workflow as the browser suite without Playwright. It uses a new visitor, a separately bootstrapped administrator and the seeded Battir identity. To execute the steps interactively in Apidog, use a separately provisioned disposable instance where you know the temporary administrator credentials.

## Authentication in Apidog

Keep `accessToken` in a private local environment value. Copy it from a successful login or set it in a post-response script with `pm.environment.set('accessToken', pm.response.json().accessToken)`. Use `Authorization: Bearer {{accessToken}}` on protected operations and clear the local value after the demonstration. Login issues a 256-bit opaque token and stores its SHA-256 digest. Registration returns a user record with role `VISITOR`. [Apidog script API](https://docs.apidog.com/en/postman-scripts-reference-593586m0)

For a browser-style session, retain the `qaryati_session` cookie set by login and clear the Authorization header. The cookie has `Path=/api`, `HttpOnly`, `SameSite=Strict` and `Secure` on HTTPS. On cookie-authenticated writes, include `X-Qaryati-Request: 1`. If sending `Origin`, use the exact origin, including scheme and effective port. A missing marker or mismatched origin returns `403`.

## Reproducible workflow

1. Call `GET /villages/search?name=Battir&match=EXACT`. Save the matching `villages` item's `id` as `villageId`.
2. Register a unique fixture with `POST /auth/register` using `email`, `displayName` and `password`. Expect `201`. Log in with `POST /auth/login`. Expect `200`. Use the same browser-style cookie throughout the next submission.
3. Submit the JSON below with `POST /edit-requests`. Replace the ID and give the synthetic name and URL a run-specific suffix. Without the marker expect `403`. With the marker expect `201` and `PENDING`. Save the returned proposal ID. `GET /villages/{{villageId}}/names` still omits the new name.

<<<<<<< HEAD
### Step 2: Import the OpenAPI File
1. In the left navigation sidebar, navigate to **Settings** $\rightarrow$ **Data Management** $\rightarrow$ **Import Data**.
2. Select the **OpenAPI / Swagger** tab.
3. Choose **File Import** and click **Upload File**.
4. Browse to the project workspace and select either:
   - `docs/deliverables/A_API_DOCUMENTATION/openapi.yaml`, or
   - `docs/deliverables/A_API_DOCUMENTATION/openapi.json`.
5. Under **Advanced Settings**, ensure:
   - **Data Overwrite Strategy:** *Add or Overwrite existing endpoints*.
   - **Import Test Cases:** *Checked*.
   - **Group by Tags:** *Checked* (this organizes the collection into the 8 architectural groups).
6. Click **Confirm** to complete the import.

### Step 3: Verify Imported Tags & Endpoints
Once imported, you will see **48 endpoints** categorized under 8 functional tags:
- **Villages** (4 endpoints): Directory queries, search normalization, and candidate discovery.
- **Profiles** (11 endpoints): Detailed profiles, names, population, history, landmarks, agriculture, facilities, cultural heritage, sources, and facts.
- **Map** (2 endpoints): Spatial bounding queries and great-circle radius proximity.
- **Authentication** (5 endpoints): Registration, BCrypt login, session validation, and logout.
- **Administration** (7 endpoints): System overview, user governance, roles, data quality, and audit trail.
- **Contributions** (6 endpoints): Proposal submission, baseline locking, review, and Wikidata evidence.
- **Quality** (12 endpoints): Conflict detection engine, source classification, and version history.
- **Statistics** (1 endpoint): Platform-wide demographics and repeatable-read analytics.

---

## 3. Environment Variables Configuration

In API-Dog, configure the project environment to test against local or remote servers:

1. Click the **Environment** dropdown at the top right (default: *No Environment*) and select **Manage Environments**.
2. Create an environment named **Local Development**:
   - **Base URL:** `http://localhost:8081/api/v1`
3. Add the following environment variables:

| Variable Name | Initial Value | Scope | Description |
| :--- | :--- | :--- | :--- |
| `baseUrl` | `http://localhost:8081/api/v1` | Environment | Application API root path. |
| `accessToken` | *(auto-set by Login script)* | Project | Active opaque 256-bit Bearer token. |
| `csrfHeader` | `1` | Project | Required for cookie mutations (`X-Qaryati-Request`). |
| `villageId` | `42` | Test | Sample village ID (*Ein Karem* / عين كارم). |
| `adminEmail` | `admin@qaryati.local` | Test | Seeded platform administrator account. |
| `adminPassword` | `Admin123456!` | Test | Default seeded local admin credentials. |

---

## 4. Authentication & Automated Session Scripting

The platform supports two secure authentication modes:
1. **Bearer Token Authentication:** Header `Authorization: Bearer <accessToken>` (opaque 43 character URL-safe token stored hashed with SHA-256 in `auth_sessions`).
2. **HttpOnly Cookie Authentication:** `qaryati_session` cookie + header `X-Qaryati-Request: 1` on POST/PUT/PATCH/DELETE mutations (`POST /auth/login` with `X-Qaryati-Request: 1` redacts `accessToken` to `null` for browser flows).

### Automated Login Post-Processor Script in API-Dog

To automatically extract the Bearer token and populate the `accessToken` environment variable upon login (do not send `X-Qaryati-Request` in API clients that read `accessToken`):

1. In API-Dog, click on **Authentication** $\rightarrow$ `POST /auth/login`.
2. Go to the **Post-Processor** (or **Tests**) tab.
3. Add a **Custom Script**:

```javascript
// Post-Processor Script for POST /auth/login
pm.test("Status code is 200 OK", function () {
    pm.response.to.have.status(200);
});

var response = pm.response.json();
if (response.accessToken) {
    // Save bearer token to environment
    pm.environment.set("accessToken", response.accessToken);
    console.log("Captured Bearer Access Token: " + response.accessToken.substring(0, 15) + "...");
}

if (response.user) {
    pm.environment.set("currentUserId", response.user.id);
    pm.environment.set("currentUserRole", response.user.role);
    console.log("Logged in as: " + response.user.displayName + " (" + response.user.role + ")");
=======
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
>>>>>>> refs/remotes/origin/main
}
```

4. Send `POST /edit-requests/{{proposalId}}/review` as the visitor with `{"decision":"APPROVED","comment":"Independent review fixture"}` and expect `403`. Use the separate admin's Bearer token to promote the contributor via `PATCH /admin/users/{{memberId}}/role` with `{"role":"VERIFIER","reason":"Demonstrate independent review","expectedVersion":0}`. The old token now returns `401` from `GET /auth/me`. Sign in as the promoted contributor and try to approve their own proposal. Expect `403` again, this time from the ownership check. As the separate admin, submit a blank comment and expect `400`, then submit the original review and expect `200`. Repeating the approved decision returns `409`.
5. Read `GET /villages/{{villageId}}/names`, find the new name and note its returned `id` and source URL. Read `GET /villages/{{villageId}}/facts/ALTERNATIVE_NAME/{{recordId}}` to see the published record and baseline.
6. Log out with `POST /auth/logout` using the promoted contributor's Bearer token. Expect `204`. A subsequent `GET /auth/me` with that token returns `401`.

## Related operations and errors

`CREATE` and `UPDATE` are locality identity proposals. `ADD_FACT` and `CORRECT_FACT` accept `POPULATION`, `HISTORY`, `LANDMARK`, `ALTERNATIVE_NAME`, `AGRICULTURE` and `FACILITY`. A correction uses the exact locality ID, the record ID and the `baseline` returned by its published fact endpoint as `baseHash`. Existing evidence uses `sourceId` and a claim-specific `note`. Inline evidence uses its own source fields and a note. Use either evidence shape per request.

<<<<<<< HEAD
---

## 5. End-to-End Test Scenarios & Workflow Verification

API-Dog allows running pre-built automated test suites. The following 7 scenarios demonstrate complete system capabilities:

```mermaid
flowchart TD
    A["Scenario 1: Public Discovery\n(Search, Profile, Map, Nearby)"] --> B["Scenario 2: Auth Lifecycle\n(Register, Login, Session)"]
    B --> C["Scenario 3: Contributor Draft\n(ADD_FACT, baseHash Precondition)"]
    C --> D["Scenario 4: Verifier Moderation\n(Independent Review, Publish)"]
    D --> E["Scenario 5: Conflict Detection\n(Scan Engine, Flag Discrepancies)"]
    E --> F["Scenario 6: External Evidence\n(Resilient Wikidata Decorator)"]
    F --> G["Scenario 7: Governance & Audit\n(Role Change, Revocation, Logs)"]
```

### Scenario 1: Public Directory Discovery & Search Normalization
*No authentication required.*
1. **Directory Search:** `GET /villages/search?name=عين&localityType=VILLAGE&historicalStatus=DEPOPULATED`
   - *Expectation:* Returns 200 with matching Palestinian villages (e.g. *Ein Karem*, *Ein al-Mansi*), properly ignoring Arabic diacritics and handling Hamza normalization.
2. **Complete Profile Inspection:** `GET /villages/42/profile`
   - *Expectation:* Returns 200 with canonical Arabic/English names, coordinates, population array, history timeline, landmarks, facilities, agriculture, and revision snapshot hash.
3. **Map Bounded Spatial Query:** `GET /villages/map?governorate=القدس&limit=500`
   - *Expectation:* Returns 200 with located markers and complete unlocated locality counts.
4. **Haversine Proximity Calculation:** `GET /villages/42/nearby?radiusKm=15`
   - *Expectation:* Returns 200 with geographically neighboring villages (e.g., *Lifta*, *Deir Yassin*, *al-Qastal*) sorted by distance ascending.

### Scenario 2: User Registration & Session Lifecycle
1. **Register New Visitor:** `POST /auth/register`
   - Body: `{"email": "visitor@example.com", "displayName": "Basel Al-Araj", "password": "Palestine2026Secure!"}`
   - *Expectation:* Returns 201 Created with role `VISITOR`.
2. **Authenticate Session:** `POST /auth/login`
   - Body: `{"email": "visitor@example.com", "password": "Palestine2026Secure!"}`
   - *Expectation:* Returns 200 OK with `accessToken`, `user` DTO, and sets HttpOnly `qaryati_session` cookie.
3. **Verify Active Session:** `GET /auth/me`
   - Header: `Authorization: Bearer {{accessToken}}`
   - *Expectation:* Returns 200 OK confirming user identity and authorization role.
4. **Session Probing Endpoint:** `GET /auth/session`
   - *Expectation:* Returns 200 OK with `{ "authenticated": true, "user": { ... } }`.
5. **Session Revocation:** `POST /auth/logout`
   - *Expectation:* Returns 204 No Content, invalidating database session and clearing cookie.

### Scenario 3: Fact Submission with Optimistic Baseline Locking
*Requires Authenticated User (Role: VISITOR, EDITOR, VERIFIER, ADMIN).*
1. **Fetch Published Fact Baseline:** `GET /villages/42/facts/POPULATION/25`
   - *Expectation:* Returns 200 with current fact and baseline hash `a3f5b7c891e44f801659972345bcdef0`.
2. **Submit Correction Proposal:** `POST /edit-requests`
   - Body:
     ```json
     {
       "changeType": "CORRECT_FACT",
       "villageId": 42,
       "targetRecordId": 25,
       "baseHash": "a3f5b7c891e44f801659972345bcdef0",
       "fact": {
         "category": "POPULATION",
         "populationCount": 3180,
         "referenceYear": 1945,
         "observationType": "CENSUS",
         "notes": "Verified from 1945 Village Statistics survey."
       },
       "evidence": {
         "sourceId": 3,
         "title": "Village Statistics of 1945",
         "note": "Page 269 confirms 1945 mandate figures."
       }
     }
     ```
   - *Expectation:* Returns 201 Created with proposal ID and status `PENDING`.
3. **Simulate Concurrent Update Conflict:** Repeat submission with stale `baseHash`.
   - *Expectation:* Returns 409 Conflict preventing lost updates.

### Scenario 4: Verifier Moderation & Independent Review
*Requires Role: VERIFIER or ADMIN.*
1. **Inspect Pending Queue:** `GET /edit-requests/pending`
   - *Expectation:* Returns 200 with list of proposals awaiting review.
2. **Retrieve Request Diff:** `GET /edit-requests/{id}`
   - *Expectation:* Returns 200 with proposed values, baseline differences, and automated conflict indicators.
3. **Review & Approve Proposal:** `POST /edit-requests/{id}/review`
   - Body:
     ```json
     {
       "decision": "APPROVED",
       "comment": "Verified against British Mandate official census tables."
     }
     ```
   - *Expectation:* Returns 200 OK. Atomically publishes the fact, updates locality revision hash, records version history, and rejects self-review attempts with 403 Forbidden.

### Scenario 5: External Evidence Retrieval via Resilient Decorator
*Requires Authenticated User.*
1. **Query Wikidata Candidate Evidence:** `GET /edit-requests/evidence/wikidata/42`
   - *Under the hood:* Requests external data through the **Decorator chain** (`Caching -> Throttling -> HttpClient`).
   - *Expectation:* Returns 200 OK with candidate Arabic/English names, revision number, and formatted suggested citation.
   - *Subsequent Request:* Cache hit returns in `<5ms` without making external network calls or acquiring throttle permits.

### Scenario 6: Automated Data Quality & Conflict Detection
*Requires Role: VERIFIER or ADMIN.*
1. **Trigger Conflict Scan:** `POST /quality/conflicts/scan`
   - *Expectation:* Scans relational tables for discrepancies (e.g., conflicting population records for the same year) and returns 200 with summary: `{ "detected": X, "newFlags": Y, "openFlags": Z }`.
2. **Review Open Conflicts:** `GET /quality/conflicts?status=OPEN`
   - *Expectation:* Returns 200 with list of conflicting record IDs and discrepancy details.
3. **Resolve Conflict Flag:** `POST /quality/conflicts/{id}/review`
   - Body: `{"decision": "CORRECTION_REQUESTED", "note": "Requires archival cross-check."}`
   - *Expectation:* Returns 200 with updated conflict status.

### Scenario 7: Administrative Governance & Audit Logs
*Requires Role: ADMIN.*
1. **Query Platform Users:** `GET /admin/users?role=EDITOR&active=true`
   - *Expectation:* Returns 200 with paged list of active editors.
2. **Change User Role with Concurrency Check:** `PATCH /admin/users/101/role`
   - Body: `{"role": "VERIFIER", "reason": "Promoted for verified contributions", "expectedVersion": 1}`
   - *Expectation:* Returns 200 with updated user DTO; terminates target user sessions immediately.
3. **Inspect Unified Audit Trail:** `GET /admin/audit?sort=-occurredAt`
   - *Expectation:* Returns 200 with comprehensive chronological audit trail (ROLE_CHANGED, ACCOUNT_CHANGED, APPROVED, etc.).

---

## 6. HTTP Status Code Conventions

The Qaryati platform adheres strictly to standard HTTP status codes:

| Code | Meaning | Usage in Qaryati API |
| :--- | :--- | :--- |
| **200 OK** | Request succeeded | Standard successful GET, PATCH, and PUT responses. |
| **201 Created** | Resource created | Successful registration (`/auth/register`) or proposal submission (`/edit-requests`). |
| **204 No Content** | Succeeded without body | Successful logout (`/auth/logout`) or absent optional data (`/population/latest`). |
| **400 Bad Request** | Malformed input | Failed schema validation or bad enum parameter. |
| **401 Unauthorized** | Unauthenticated | Missing or expired Bearer token / session cookie. |
| **403 Forbidden** | Insufficient role | Accessing Admin/Verifier routes without required privileges, or attempting self-review. |
| **404 Not Found** | Resource absent | Locality, user, or fact does not exist in the database. |
| **409 Conflict** | State collision | Stale baseline hash (`baseHash`), duplicate email, or optimistic lock failure. |
| **429 Too Many Requests** | Quota exceeded | Tiered per-IP rate limit exceeded (`Retry-After` header returned). |
| **502 Bad Gateway** | Upstream failure | External Wikidata API unreachable or returned malformed response. |
| **503 Unavailable** | Throttled upstream | External port concurrency throttle limit reached (`Semaphore(4)`). |

---

## 7. Submission Checklist & Deliverable Verification

- [x] OpenAPI 3.0.3 specification produced in ordered YAML ([`openapi.yaml`](openapi.yaml))
- [x] OpenAPI 3.0.3 specification produced in formatted JSON ([`openapi.json`](openapi.json))
- [x] All 48 REST endpoints across 8 functional modules documented
- [x] Security schemes defined for opaque Bearer tokens (`bearerAuth`) and HttpOnly Cookie (`cookieAuth`)
- [x] Full request and response DTO schemas with validation rules and realistic Palestinian data
- [x] API-Dog import and environment configuration guide included ([`apidog-import-guide.md`](apidog-import-guide.md))
- [x] Automated pre/post-request scripts provided for token extraction and session management
- [x] 7 end-to-end integration workflows documented for instructor review and evaluation
=======
`400` indicates invalid input, `401` missing or invalid authentication, `403` denied access or self-review, `404` a missing resource, and `409` a duplicate proposal, stale baseline or terminal review. Authentication can return `429` with `Retry-After`. External evidence requires a documented Wikidata identity for the locality and returns candidates for human review.
>>>>>>> refs/remotes/origin/main
