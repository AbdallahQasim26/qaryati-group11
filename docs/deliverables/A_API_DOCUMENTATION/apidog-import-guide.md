# Deliverable A: API Documentation & API-Dog Import Guide

**Course:** Advanced Software Engineering (Fall 2026)  
**Instructor:** Dr. Amjad AbuHassan  
**Group:** Group 11 — Palestinian Villages Knowledge Platform (*Qaryati*)  
**Authors:** Group 11 Development Team  
**Specification Standards:** OpenAPI 3.0.3 (YAML & JSON)  
**Deliverable Path:** `docs/deliverables/A_API_DOCUMENTATION/`

---

## 1. Overview & Specification Files

This deliverable fulfills the mandatory requirement for **Deliverable A (API Documentation)** using **API-Dog** (or any OpenAPI 3.0 compliant tool, such as Swagger UI, Postman, or Insomnia). The entire Qaryati RESTful API surface, consisting of **48 implemented endpoints** across **8 functional domains**, has been formally specified with type-safe schemas, validation constraints, security definitions, and realistic Palestinian locality examples.

### Deliverable Artifacts

| File | Format | Description |
| :--- | :--- | :--- |
| [`openapi.yaml`](openapi.yaml) | OpenAPI 3.0.3 (YAML) | Primary specification formatted in human-readable, ordered YAML. |
| [`openapi.json`](openapi.json) | OpenAPI 3.0.3 (JSON) | Machine-readable JSON specification for direct automated imports and CI/CD pipelines. |
| [`apidog-import-guide.md`](apidog-import-guide.md) | Markdown | Step-by-step import guide, environment configurations, and end-to-end testing scenarios. |

---

## 2. API-Dog Import Instructions (Step-by-Step)

Follow these simple steps to import the complete Qaryati API collection into **API-Dog**:

### Step 1: Open API-Dog
1. Launch the **API-Dog** desktop application or log into the web client at [https://apidog.com](https://apidog.com).
2. Create a new project named: `Qaryati - Palestinian Villages Knowledge Platform`.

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
}
```

### Collection Pre-request Authorization Script

To automatically inject the captured Bearer token into all protected endpoints:

1. Click on the root **Collection** or individual folder settings in API-Dog.
2. Under the **Auth** tab, choose **Inherit Auth from Parent** or select **Bearer Token** with value `{{accessToken}}`.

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
