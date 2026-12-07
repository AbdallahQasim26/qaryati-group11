package com.group11.qaryati;

import com.group11.qaryati.auth.*;
import com.group11.qaryati.review.EditRequestService;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class QaryatiApplicationTests {
    private static final String PASSWORD = "test-only-password-2026";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired SessionService sessions;
    @Autowired EditRequestService requests;
    @Autowired ApplicationContext context;
    @org.springframework.boot.test.web.server.LocalServerPort int serverPort;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        // Verify the actual server before Flyway or application beans can write anything.
        // A matching URL alone must never authorize tests against the developer's database.
        String expected = System.getenv("QARYATI_TEST_DATA_DIR");
        String runId = System.getenv("QARYATI_TEST_RUN_ID");
        if (expected == null || runId == null || !runId.matches("[a-f0-9]{32}")) {
            throw new IllegalStateException("Run integration tests with scripts/test-local.ps1");
        }
        var dataPath = java.nio.file.Path.of(expected).toRealPath();
        var target = java.nio.file.Path.of("target").toRealPath();
        if (!dataPath.startsWith(target) || !dataPath.getFileName().toString().equals("data")
                || !dataPath.getParent().getFileName().toString().equals("postgres-test-" + runId)
                || !java.nio.file.Files.readString(dataPath.getParent().resolve("test-run.id")).trim().equals(runId)) {
            throw new IllegalStateException("Integration test cluster identity is invalid");
        }
        try (var connection = java.sql.DriverManager.getConnection(System.getenv("QARYATI_TEST_DB_URL"), "qaryati_test", "");
             var statement = connection.createStatement();
             var result = statement.executeQuery("SHOW data_directory")) {
            if (!result.next() || !java.nio.file.Path.of(result.getString(1)).toRealPath().equals(dataPath)) {
                throw new IllegalStateException("Refusing integration tests against an unowned database");
            }
        }
        properties.add("spring.datasource.url", () -> System.getenv("QARYATI_TEST_DB_URL"));
        properties.add("spring.datasource.username", () -> "qaryati_test");
        properties.add("spring.datasource.password", () -> "");
        // Several independently configured test contexts share this owned cluster.
        // Bound each pool while leaving enough connections for two-reviewer races.
        properties.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
        properties.add("spring.datasource.hikari.minimum-idle", () -> "1");
        properties.add("app.bootstrap.enabled", () -> "false");
        properties.add("debug", () -> "false");
        properties.add("logging.level.root", () -> "WARN");
        properties.add("logging.level.org.springframework", () -> "WARN");
        properties.add("logging.level.org.hibernate", () -> "WARN");
    }

    @Test void conflictPhotosStayInTheArchiveAndTheNextEligibleCoverWins() throws Exception {
        long village = jdbc.queryForObject("INSERT INTO villages(name_ar) VALUES ('Archive fixture') RETURNING id", Long.class);
        long archiveOnly = jdbc.queryForObject("INSERT INTO villages(name_ar) VALUES ('Archive-only fixture') RETURNING id", Long.class);
        long source = jdbc.queryForObject("INSERT INTO sources(title,url) VALUES ('Archive fixture','https://example.invalid/archive') RETURNING id", Long.class);
        String conflict = "2aba2af20a0f5df41b937b155bd7e34c4fa95b4c163012f9ce53d52315e52610";
        String historical = "76536908b98da9b0d9e0465e663c3d244321beb2192164c6f5b9dd9b66ee6d1b";
        insertArchiveFixture(village, source, conflict, 0);
        insertArchiveFixture(village, source, historical, 1);
        insertArchiveFixture(archiveOnly, source, "9b9655c116af297b5e62c55d24a3183ee7987bb482e81a58f8ec9f13b99f6695", 0);

        mvc.perform(get("/api/v1/villages/{id}/photos", village)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].photoContext").value("CONFLICT_DOCUMENTATION"))
                .andExpect(jsonPath("$[0].coverEligible").value(false))
                .andExpect(jsonPath("$[1].photoContext").value("PRE_2023_GAZA"))
                .andExpect(jsonPath("$[1].takenWhen").value("2008-10-09"));
        mvc.perform(get("/api/v1/villages/{id}/photos", archiveOnly)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/v1/villages/photo-covers").param("ids", village + "," + archiveOnly))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].villageId").value(village))
                .andExpect(jsonPath("$[0].src").value("/images/localities/" + historical + ".jpg"));
    }

    private void insertArchiveFixture(long village, long source, String asset, int order) {
        jdbc.update("""
                INSERT INTO village_photos(village_id, source_id, asset_key, title, author, original_url,
                    license_url, license, alt_text, caption, taken_when, photo_kind, display_order, verified_on)
                VALUES (?, ?, ?, 'Fixture', 'Fixture', ?, 'https://creativecommons.org/licenses/by/4.0/',
                    'CC BY 4.0', 'Fixture', 'Fixture', '2008-10-09', 'DOCUMENTARY', ?, CURRENT_DATE)
                """, village, source, asset, "https://example.invalid/" + asset, order);
    }

    @Test void institutionalAerialLooksUpContextButDoesNotBecomeACover() throws Exception {
        long village = jdbc.queryForObject("INSERT INTO villages(name_ar) VALUES ('Aerial policy fixture') RETURNING id", Long.class);
        long source = jdbc.queryForObject("""
                INSERT INTO sources(title,url) VALUES ('Aerial fixture','https://www.awm.gov.au/collection/C976011') RETURNING id
                """, Long.class);
        insertArchiveFixture(village, source, "f".repeat(64), 0);
        mvc.perform(get("/api/v1/villages/{id}/photos", village)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].photoContext").value("HISTORICAL_AERIAL"))
                .andExpect(jsonPath("$[0].coverEligible").value(false));
        mvc.perform(get("/api/v1/villages/photo-covers").param("ids", Long.toString(village)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test void historicGazaViewsRemainInGalleryEvenWithoutAnEligibleCover() throws Exception {
        long village = jdbc.queryForObject("""
                INSERT INTO villages(name_ar,governorate) VALUES ('Gallery-only Gaza fixture','Gaza') RETURNING id
                """, Long.class);
        long east = jdbc.queryForObject("INSERT INTO sources(title,url) VALUES ('Fixture A09',?) RETURNING id",
                Long.class,"https://www.loc.gov/pictures/item/2019698250/");
        long west = jdbc.queryForObject("INSERT INTO sources(title,url) VALUES ('Fixture A10',?) RETURNING id",
                Long.class,"https://www.loc.gov/pictures/item/2019692864/");
        insertArchiveFixture(village,east,"9".repeat(64),0);
        insertArchiveFixture(village,west,"a".repeat(64),1);
        mvc.perform(get("/api/v1/villages/{id}/photos",village)).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].photoContext").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("HISTORICAL_DETAIL"))))
                .andExpect(jsonPath("$[*].coverEligible").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(false))))
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/villages/photo-covers").param("ids",Long.toString(village)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test void contextUsesOnlyCustomAuthenticationAndCurrentMigrations() {
        assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL", Integer.class)).isEqualTo(25);
    }

    @Test void fiveVillagesAndRelationalProfileRemainPublic() throws Exception {
        mvc.perform(get("/api/v1/villages")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(5));
        long sebastia = jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Sebastia'", Long.class);
        mvc.perform(get("/api/v1/villages/" + sebastia + "/profile")).andExpect(status().isOk())
                .andExpect(jsonPath("$.nameEn").value("Sebastia"))
                .andExpect(jsonPath("$.names.length()").value(2))
                .andExpect(jsonPath("$.population[0].referenceYear").value(2017))
                .andExpect(jsonPath("$.population[0].populationCount").value(3205))
                .andExpect(jsonPath("$.agriculture").isEmpty()).andExpect(jsonPath("$.facilities").isEmpty());
        mvc.perform(get("/api/v1/villages/" + sebastia + "/population/latest")).andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceYear").value(2017));
        long empty = jdbc.queryForObject("INSERT INTO villages(name_ar,governorate) VALUES ('Synthetic empty','Test') RETURNING id", Long.class);
        mvc.perform(get("/api/v1/villages/" + empty + "/population/latest")).andExpect(status().isNoContent());
    }

    @Test void missingLocalityPhotoGalleryReturnsNotFound() throws Exception {
        mvc.perform(get("/api/v1/villages/999999/photos"))
                .andExpect(status().isNotFound());
    }

    @Test void documentedRecordsAreAllCited() throws Exception {
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM village_population p JOIN sources s ON s.id = p.source_id
                WHERE s.url LIKE 'https://en.wikipedia.org/w/index.php?title=%&oldid=%' AND p.notes IS NOT NULL
                """, Integer.class)).isEqualTo(23);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_history_events h JOIN sources s ON s.id = h.source_id WHERE s.url LIKE '%wikipedia%'", Integer.class)).isEqualTo(13);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_landmarks WHERE source_id IS NULL", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_agriculture WHERE source_id IS NULL", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_sources", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_history_events WHERE event_year IS NULL", Integer.class)).isEqualTo(1);
    }

    @Test void arabicEnglishSearchGovernorateAndPaginationWork() throws Exception {
        mvc.perform(get("/api/v1/villages/search").param("name", "سبسطية"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/villages/search").param("name", "bAtTiR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages[0].nameEn").value("Battir"));
        mvc.perform(get("/api/v1/villages/search").param("governorate", "Nablus").param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.villages.length()").value(1));
    }

    @Test void populatedRelationalProfileIncludesSourcesAndOptionalSourceRelationships() throws Exception {
        long village = jdbc.queryForObject("INSERT INTO villages(name_ar,governorate) VALUES ('Synthetic profile','Test') RETURNING id", Long.class);
        long source = jdbc.queryForObject("INSERT INTO sources(title,url) VALUES ('Synthetic test source','https://example.invalid/source') RETURNING id", Long.class);
        jdbc.update("INSERT INTO village_population(village_id,population_count,reference_year,source_id) VALUES (?,123,2000,?)", village, source);
        jdbc.update("INSERT INTO village_history_events(village_id,title,source_id) VALUES (?,'Synthetic history fixture',?)", village, source);
        jdbc.update("INSERT INTO village_landmarks(village_id,name,category) VALUES (?,'Synthetic landmark','Test')", village);
        jdbc.update("INSERT INTO village_sources(village_id,source_id) VALUES (?,?)", village, source);
        jdbc.update("INSERT INTO village_agriculture(village_id,item_name,source_id) VALUES (?,'Synthetic agriculture',?)", village, source);
        jdbc.update("INSERT INTO village_facilities(village_id,facility_name,facility_type) VALUES (?,'Synthetic facility','Test')", village);
        mvc.perform(get("/api/v1/villages/" + village + "/profile")).andExpect(status().isOk())
                .andExpect(jsonPath("$.population[0].sourceTitle").value("Synthetic test source"))
                .andExpect(jsonPath("$.history[0].sourceTitle").value("Synthetic test source"))
                .andExpect(jsonPath("$.landmarks[0].name").value("Synthetic landmark"))
                .andExpect(jsonPath("$.sources[0].title").value("Synthetic test source"))
                .andExpect(jsonPath("$.agriculture[0].sourceTitle").value("Synthetic test source"))
                .andExpect(jsonPath("$.facilities[0].facilityName").value("Synthetic facility"));
    }

    @Test void invalidPaginationSortAndMissingResourcesReturnUsefulStatuses() throws Exception {
        mvc.perform(get("/api/v1/villages/search").param("size", "500")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/search").param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/search").param("sortBy", "passwordHash")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/999999/profile")).andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Village not found"))
                .andExpect(jsonPath("$.error").value("Village not found"));
        mvc.perform(get("/api/v1/villages/no-such-api-resource/unknown"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Resource Not Found"))
                .andExpect(jsonPath("$.detail").value("The requested resource was not found"))
                .andExpect(jsonPath("$.error").value("The requested resource was not found"));
        mvc.perform(get("/api/v1/villages/no-number")).andExpect(status().isBadRequest());
    }

    @Test void registrationHashesPasswordAndIgnoresInjectedRole() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(APPLICATION_JSON).content("""
                {"email":"New@Example.test","displayName":"New Visitor","password":"test-only-password-2026","role":"ADMIN"}
                """)).andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("VISITOR"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        var user = users.findByEmailIgnoreCase("new@example.test").orElseThrow();
        assertThat(user.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD, user.getPasswordHash())).isTrue();
        mvc.perform(post("/api/v1/auth/register").contentType(APPLICATION_JSON).content("""
                {"email":"NEW@example.test","displayName":"Duplicate","password":"test-only-password-2026"}
                """)).andExpect(status().isConflict());
    }

    @Test void registrationAndMalformedJsonAreValidated() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(APPLICATION_JSON)
                .content("{\"email\":\"invalid\",\"displayName\":\"\",\"password\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.error").exists());
        mvc.perform(post("/api/v1/auth/register").contentType(APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid request format or parameter"))
                .andExpect(jsonPath("$.message").value("Invalid request format or parameter"))
                .andExpect(jsonPath("$.error").value("Invalid request format or parameter"))
                .andExpect(jsonPath("$.time").exists())
                .andExpect(jsonPath("$.timestamp").exists());
        String longUtf8 = "ع".repeat(37);
        mvc.perform(post("/api/v1/auth/register").contentType(APPLICATION_JSON)
                .content("{\"email\":\"utf8@example.test\",\"displayName\":\"Test\",\"password\":\"" + longUtf8 + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test void loginLogoutExpiryAndTokenHashingWork() throws Exception {
        AppUser user = user("session", "VISITOR");
        String token = login(user);
        assertThat(token).hasSize(43);
        String hash = jdbc.queryForObject("SELECT token_hash FROM auth_sessions WHERE user_id=?", String.class, user.getId());
        assertThat(hash).hasSize(64).isNotEqualTo(token);
        mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("VISITOR"));
        mvc.perform(post("/api/v1/auth/logout").header("Authorization", bearer(token))).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(token))).andExpect(status().isUnauthorized());
        String expired = sessions.issue(user).accessToken();
        jdbc.update("UPDATE auth_sessions SET expires_at=CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE user_id=?", user.getId());
        mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(expired))).andExpect(status().isUnauthorized());
    }

    @Test void wrongAndUnknownLoginsHaveSameFailure() throws Exception {
        user("login", "VISITOR");
        for (String email : List.of("login@example.test", "absent@example.test")) {
            mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"incorrect-password\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.message").value("Invalid email or password"))
                    .andExpect(jsonPath("$.error").value("Invalid email or password"));
        }
    }

    @Test void logoutRevokesOnlyTheSuppliedSessionAndMalformedTokensFail() throws Exception {
        AppUser visitor = user("two-sessions", "VISITOR");
        String first = sessions.issue(visitor).accessToken();
        String second = sessions.issue(visitor).accessToken();
        assertThat(first).isNotEqualTo(second);
        mvc.perform(post("/api/v1/auth/logout").header("Authorization", bearer(first))).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(first))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(second))).andExpect(status().isOk());
        for (String invalid : List.of("short", "x".repeat(43), "x".repeat(500))) {
            mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(invalid))).andExpect(status().isUnauthorized());
        }
    }

    @Test void englishSortAndPaginationHaveStableExpectedContent() throws Exception {
        mvc.perform(get("/api/v1/villages/search").param("sortBy", "nameEn").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages[0].nameEn").value("Battir"))
                .andExpect(jsonPath("$.villages[1].nameEn").value("Beit Furik"));
        mvc.perform(get("/api/v1/villages/search").param("sortBy", "nameEn").param("size", "2").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages[0].nameEn").value("Burqin"))
                .andExpect(jsonPath("$.villages[1].nameEn").value("Deir Istiya"));
    }

    @Test void profileRevisionRejectsAnUpdateLoadedBeforeAnotherPublication() throws Exception {
        String token = sessions.issue(user("loaded-editor", "EDITOR")).accessToken();
        String profile = mvc.perform(get("/api/v1/villages/1/profile")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String revision = JsonPath.read(profile, "$.revision");
        jdbc.update("UPDATE villages SET location_description='Newer published fixture' WHERE id=1");
        String body = draft("UPDATE", 1L, "Old loaded fixture");
        body = body.substring(0, body.length() - 1) + ",\"baseHash\":\"" + revision + "\"}";
        mvc.perform(post("/api/v1/edit-requests").header("Authorization", bearer(token))
                .contentType(APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_requests WHERE editor_id=(SELECT id FROM app_users WHERE email='loaded-editor@example.test')", Integer.class)).isZero();
    }

    @Test void capturedVerifierAuthorityCannotBypassLaterRoleRevocation() throws Exception {
        String editor = sessions.issue(user("revoked-editor", "EDITOR")).accessToken();
        AppUser verifier = user("revoked-verifier", "VERIFIER");
        long id = submit(editor, "CREATE", null, "Revocation fixture");
        jdbc.update("UPDATE app_users SET role='VISITOR' WHERE id=?", verifier.getId());
        var stale = new ApiPrincipal(verifier.getId(), verifier.getEmail(), "VERIFIER");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(stale, null,
                List.of(new SimpleGrantedAuthority("ROLE_VERIFIER"))));
        try {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> requests.review(id, "APPROVED", "Test", stale))
                    .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,
                            ex -> assertThat(ex.getStatusCode().value()).isEqualTo(403));
        } finally { SecurityContextHolder.clearContext(); }
    }

    @Test void realHttpServerServesPublicPagesAndRejectsUnauthenticatedMutations() throws Exception {
        try (var client = java.net.http.HttpClient.newHttpClient()) {
            for (String path : List.of("/", "/review.html", "/village.html?id=1", "/js/review.js", "/css/site.css", "/api/v1/villages",
                    "/villages.html", "/about.html", "/images/battir-terraces.jpg", "/css/darb.css", "/js/basemap.js", "/compare.html", "/favorites.html", "/js/site.js", "/js/home.js", "/js/villages.js",
                    "/js/compare.js", "/js/favorites.js", "/js/village.js", "/api/v1/statistics/overview",
                    "/map.html", "/js/map.js", "/js/map-hidden-places.js", "/css/map.css", "/js/vendor/leaflet/leaflet.js", "/css/vendor/leaflet/leaflet.css",
                    "/js/vendor/maplibre/maplibre-gl.js", "/js/vendor/maplibre/leaflet-maplibre-gl.js",
                    "/js/vendor/maplibre/mapbox-gl-rtl-text.js", "/css/vendor/maplibre/maplibre-gl.css",
                    "/css/vendor/leaflet/images/marker-icon.png", "/api/v1/villages/map", "/api/v1/villages/1/nearby")) {
                var response = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + serverPort + path)).GET().build(), java.net.http.HttpResponse.BodyHandlers.discarding());
                assertThat(response.statusCode()).as(path).isEqualTo(200);
            }
            var response = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + serverPort + "/api/v1/edit-requests"))
                    .header("Content-Type", "application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString("{}"))
                    .build(), java.net.http.HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).isEqualTo(401);
        }
    }

    @Test void registeredVisitorCanContributeButCannotReviewOrManageRoles() throws Exception {
        mvc.perform(post("/api/v1/edit-requests").contentType(APPLICATION_JSON).content(draft("CREATE", null, "Test")))
                .andExpect(status().isUnauthorized());
        String token = sessions.issue(user("visitor", "VISITOR")).accessToken();
        mvc.perform(post("/api/v1/edit-requests").header("Authorization", bearer(token)).contentType(APPLICATION_JSON)
                .content(draft("CREATE", null, "Test"))).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/edit-requests/pending").header("Authorization", bearer(token))).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/admin/users/1/role").header("Authorization", bearer(token))
                .contentType(APPLICATION_JSON).content("{\"role\":\"ADMIN\"}")).andExpect(status().isForbidden());
    }

    @Test void proposalStaysUnpublishedUntilVerifierApprovesAndIsAudited() throws Exception {
        String editor = sessions.issue(user("editor", "EDITOR")).accessToken();
        String verifier = sessions.issue(user("verifier", "VERIFIER")).accessToken();
        long id = submit(editor, "CREATE", null, "قرية اختبار");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM villages", Integer.class)).isEqualTo(5);
        mvc.perform(get("/api/v1/edit-requests/" + id).header("Authorization", bearer(verifier)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.proposed.nameAr").value("قرية اختبار"));
        review(verifier, id, "APPROVED", "Checked");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM villages", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_reviews WHERE request_id=? AND reviewed_at IS NOT NULL AND reviewer_id IS NOT NULL", Integer.class, id)).isEqualTo(1);
        mvc.perform(get("/api/v1/edit-requests/mine").header("Authorization", bearer(editor)))
                .andExpect(jsonPath("$[0].status").value("APPROVED")).andExpect(jsonPath("$[0].reviewerName").exists());
        mvc.perform(post("/api/v1/edit-requests/" + id + "/review").header("Authorization", bearer(verifier))
                .contentType(APPLICATION_JSON).content("{\"decision\":\"APPROVED\"}")).andExpect(status().isConflict());
    }

    @Test void rejectionRequiresReasonAndNeverPublishes() throws Exception {
        String editor = sessions.issue(user("reject-editor", "EDITOR")).accessToken();
        String verifier = sessions.issue(user("reject-verifier", "VERIFIER")).accessToken();
        long id = submit(editor, "CREATE", null, "Rejected Test");
        mvc.perform(post("/api/v1/edit-requests/" + id + "/review").header("Authorization", bearer(verifier))
                .contentType(APPLICATION_JSON).content("{\"decision\":\"REJECTED\",\"comment\":\" \"}"))
                .andExpect(status().isBadRequest());
        review(verifier, id, "REJECTED", "Source missing");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM villages", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT status FROM edit_requests WHERE id=?", String.class, id)).isEqualTo("REJECTED");
    }

    @Test void selfReviewAndOtherEditorsDetailsAreForbidden() throws Exception {
        AppUser admin = user("self-admin", "ADMIN");
        String own = sessions.issue(admin).accessToken();
        String other = sessions.issue(user("other-editor", "EDITOR")).accessToken();
        long id = submit(own, "CREATE", null, "Own Test");
        mvc.perform(post("/api/v1/edit-requests/" + id + "/review").header("Authorization", bearer(own))
                .contentType(APPLICATION_JSON).content("{\"decision\":\"APPROVED\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/edit-requests/" + id).header("Authorization", bearer(other))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/edit-requests/999999").header("Authorization", bearer(own))).andExpect(status().isNotFound());
    }

    @Test void staleUpdateConflictsWithoutPartialPublicationOrReview() throws Exception {
        String editor = sessions.issue(user("stale-editor", "EDITOR")).accessToken();
        String verifier = sessions.issue(user("stale-verifier", "VERIFIER")).accessToken();
        long first = submit(editor, "UPDATE", 1L, "First Approved");
        long second = submit(editor, "UPDATE", 1L, "Stale Proposed");
        review(verifier, first, "APPROVED", "First");
        mvc.perform(get("/api/v1/edit-requests/" + second).header("Authorization", bearer(verifier)))
                .andExpect(jsonPath("$.conflict").value(true));
        mvc.perform(post("/api/v1/edit-requests/" + second + "/review").header("Authorization", bearer(verifier))
                .contentType(APPLICATION_JSON).content("{\"decision\":\"APPROVED\",\"comment\":\"Synthetic baseline assessment\"}")).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT name_ar FROM villages WHERE id=1", String.class)).isEqualTo("First Approved");
        assertThat(jdbc.queryForObject("SELECT status FROM edit_requests WHERE id=?", String.class, second)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_reviews WHERE request_id=?", Integer.class, second)).isZero();
    }

    @Test void adminRoleChangeIsAuditedAndRevokesSessions() throws Exception {
        AppUser admin = user("role-admin", "ADMIN");
        AppUser target = user("role-target", "VISITOR");
        String token = sessions.issue(admin).accessToken();
        String previousToken = sessions.issue(target).accessToken();
        mvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/role").header("Authorization", bearer(token))
                .contentType(APPLICATION_JSON).content("{\"role\":\"EDITOR\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("EDITOR"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id=? AND changed_by=?", Integer.class, target.getId(), admin.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id=? AND previous_role='VISITOR' AND new_role='EDITOR' AND changed_at IS NOT NULL", Integer.class, target.getId())).isEqualTo(1);
        mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(previousToken))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/users").header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].passwordHash").doesNotExist());
        mvc.perform(patch("/api/v1/admin/users/" + admin.getId() + "/role").header("Authorization", bearer(token))
                .contentType(APPLICATION_JSON).content("{\"role\":\"VISITOR\"}")).andExpect(status().isBadRequest());
    }

    @Test void invalidDraftTypeAndMissingVillageAreRejected() throws Exception {
        String editor = sessions.issue(user("invalid-editor", "EDITOR")).accessToken();
        for (String body : List.of(draft("DELETE", 1L, "Invalid"), draft("UPDATE", null, "Invalid"),
                draft("CREATE", 1L, "Invalid"), draft("CREATE", null, ""))) {
            mvc.perform(post("/api/v1/edit-requests").header("Authorization", bearer(editor))
                    .contentType(APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/v1/edit-requests").header("Authorization", bearer(editor)).contentType(APPLICATION_JSON)
                .content(draft("UPDATE", 999999L, "Missing"))).andExpect(status().isNotFound());
    }

    @Test void editorCannotReviewAndVerifierContributionStillNeedsAnotherReviewer() throws Exception {
        String editor = sessions.issue(user("matrix-editor", "EDITOR")).accessToken();
        String verifier = sessions.issue(user("matrix-verifier", "VERIFIER")).accessToken();
        String admin = sessions.issue(user("matrix-admin", "ADMIN")).accessToken();
        long id = submit(editor, "CREATE", null, "Admin Review Test");
        mvc.perform(post("/api/v1/edit-requests/" + id + "/review").header("Authorization", bearer(editor))
                .contentType(APPLICATION_JSON).content("{\"decision\":\"APPROVED\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/edit-requests").header("Authorization", bearer(verifier))
                .contentType(APPLICATION_JSON).content(draft("CREATE", null, "Verifier contribution"))).andExpect(status().isCreated());
        review(admin, id, "APPROVED", "Reviewed by admin");
    }

    @Test void bootstrapIsIdempotentAndNeverPromotesExistingVisitor() {
        var bootstrap = new AdminBootstrap(users, passwords, jdbc, "bootstrap@example.test", PASSWORD);
        bootstrap.run(null);
        var admin = users.findByEmailIgnoreCase("bootstrap@example.test").orElseThrow();
        assertThat(admin.getRole()).isEqualTo("ADMIN");
        String originalHash = admin.getPasswordHash();
        new AdminBootstrap(users, passwords, jdbc, "different@example.test", PASSWORD).run(null);
        bootstrap.run(null);
        assertThat(users.findByEmailIgnoreCase("different@example.test")).isEmpty();
        assertThat(users.findById(admin.getId()).orElseThrow().getPasswordHash()).isEqualTo(originalHash);
    }

    @Test void bootstrapLeavesExistingVisitorUnchanged() {
        AppUser visitor = user("bootstrap-visitor", "VISITOR");
        new AdminBootstrap(users, passwords, jdbc, visitor.getEmail(), PASSWORD).run(null);
        assertThat(users.findById(visitor.getId()).orElseThrow().getRole()).isEqualTo("VISITOR");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentApprovalsOfDifferentRequestsAllowOnlyOnePublication() throws Exception {
        AppUser editor = user("concurrent-editor", "EDITOR");
        AppUser verifier = user("concurrent-verifier", "VERIFIER");
        String token = sessions.issue(editor).accessToken();
        long village = jdbc.queryForObject("INSERT INTO villages(name_ar,governorate) VALUES ('Concurrency fixture','Test') RETURNING id", Long.class);
        long first = submit(token, "UPDATE", village, "Concurrent A");
        long second = submit(token, "UPDATE", village, "Concurrent B");
        var principal = new ApiPrincipal(verifier.getId(), verifier.getEmail(), "VERIFIER");
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> outcomes = List.of(pool.submit(() -> concurrentReview(first, principal, barrier)),
                    pool.submit(() -> concurrentReview(second, principal, barrier)));
            assertThat(List.of(outcomes.get(0).get(20, TimeUnit.SECONDS), outcomes.get(1).get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_reviews WHERE request_id IN (?,?)", Integer.class, first, second)).isEqualTo(1);
        // This test commits only to the disposable cluster. Other tests assert the original five seeds.
        jdbc.update("DELETE FROM edit_reviews WHERE request_id IN (?,?)", first, second);
        jdbc.update("DELETE FROM edit_requests WHERE id IN (?,?)", first, second);
        jdbc.update("DELETE FROM villages WHERE id=?", village);
        jdbc.update("DELETE FROM sources WHERE url='https://example.test/identity-fixture'");
    }

    private int concurrentReview(long id, ApiPrincipal principal, CyclicBarrier barrier) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_VERIFIER"))));
        try {
            barrier.await(10, TimeUnit.SECONDS);
            requests.review(id, "APPROVED", "Concurrency test", principal);
            return 200;
        } catch (org.springframework.web.server.ResponseStatusException ex) {
            return ex.getStatusCode().value();
        } finally { SecurityContextHolder.clearContext(); }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentReviewersCannotApplyTheSameRequestTwice() throws Exception {
        AppUser editor = user("same-request-editor", "EDITOR");
        AppUser firstReviewer = user("same-request-verifier-a", "VERIFIER");
        AppUser secondReviewer = user("same-request-verifier-b", "VERIFIER");
        long village = jdbc.queryForObject("INSERT INTO villages(name_ar,governorate) VALUES ('Same-request fixture','Test') RETURNING id", Long.class);
        long request = submit(sessions.issue(editor).accessToken(), "UPDATE", village, "Applied once fixture");
        var first = new ApiPrincipal(firstReviewer.getId(), firstReviewer.getEmail(), "VERIFIER");
        var second = new ApiPrincipal(secondReviewer.getId(), secondReviewer.getEmail(), "VERIFIER");
        var barrier = new CyclicBarrier(2);
        try {
            try (var pool = Executors.newFixedThreadPool(2)) {
                var a = pool.submit(() -> concurrentReview(request, first, barrier));
                var b = pool.submit(() -> concurrentReview(request, second, barrier));
                assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_reviews WHERE request_id=? AND reviewed_at IS NOT NULL", Integer.class, request)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT reviewer_id FROM edit_reviews WHERE request_id=?", Long.class, request))
                    .isIn(firstReviewer.getId(), secondReviewer.getId());
            assertThat(jdbc.queryForObject("SELECT name_ar FROM villages WHERE id=?", String.class, village)).isEqualTo("Applied once fixture");
        } finally {
            jdbc.update("DELETE FROM edit_reviews WHERE request_id=?", request);
            jdbc.update("DELETE FROM edit_requests WHERE id=?", request);
            jdbc.update("DELETE FROM villages WHERE id=?", village);
            jdbc.update("DELETE FROM sources WHERE url='https://example.test/identity-fixture'");
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void auditWriteFailureRollsBackPublishedVillageNamesAndRequestStatus() throws Exception {
        AppUser editor = user("rollback-editor", "EDITOR");
        AppUser verifier = user("rollback-verifier", "VERIFIER");
        long village = jdbc.queryForObject("INSERT INTO villages(name_ar,governorate) VALUES ('Before rollback fixture','Test') RETURNING id", Long.class);
        long request = submit(sessions.issue(editor).accessToken(), "UPDATE", village, "Must never publish fixture");
        // Deliberately inconsistent disposable fixture forces the final audit insert
        // to fail on its real unique constraint, after publication was attempted.
        jdbc.update("INSERT INTO edit_reviews(request_id,reviewer_id,decision) VALUES (?,?,'REJECTED')", request, verifier.getId());
        var principal = new ApiPrincipal(verifier.getId(), verifier.getEmail(), "VERIFIER");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_VERIFIER"))));
        try {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> requests.review(request, "APPROVED", "Fixture", principal))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT name_ar FROM villages WHERE id=?", String.class, village)).isEqualTo("Before rollback fixture");
            assertThat(jdbc.queryForObject("SELECT status FROM edit_requests WHERE id=?", String.class, request)).isEqualTo("PENDING");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM village_names WHERE village_id=?", Integer.class, village)).isZero();
            assertThat(jdbc.queryForObject("SELECT decision FROM edit_reviews WHERE request_id=?", String.class, request)).isEqualTo("REJECTED");
        } finally {
            SecurityContextHolder.clearContext();
            jdbc.update("DELETE FROM edit_reviews WHERE request_id=?", request);
            jdbc.update("DELETE FROM edit_requests WHERE id=?", request);
            jdbc.update("DELETE FROM villages WHERE id=?", village);
            jdbc.update("DELETE FROM sources WHERE url='https://example.test/identity-fixture'");
        }
    }

    @Test void currentProfileRevisionIsAcceptedAndInvalidRoleChangesDoNotRevokeSessions() throws Exception {
        AppUser admin = user("validation-admin", "ADMIN");
        AppUser editor = user("validation-editor", "EDITOR");
        String adminToken = sessions.issue(admin).accessToken();
        String editorToken = sessions.issue(editor).accessToken();
        String revision = jdbc.queryForObject("SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id=1", String.class);
        String body = draft("UPDATE", 1L, "Current revision fixture");
        body = body.substring(0, body.length()-1) + ",\"baseHash\":\"" + revision + "\"}";
        mvc.perform(post("/api/v1/edit-requests").header("Authorization", bearer(editorToken)).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        mvc.perform(patch("/api/v1/admin/users/" + editor.getId() + "/role").header("Authorization", bearer(adminToken))
                .contentType(APPLICATION_JSON).content("{\"role\":\"OWNER\"}")).andExpect(status().isBadRequest());
        mvc.perform(patch("/api/v1/admin/users/999999/role").header("Authorization", bearer(adminToken))
                .contentType(APPLICATION_JSON).content("{\"role\":\"EDITOR\"}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(editorToken))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id=?", Integer.class, editor.getId())).isZero();
    }

    private AppUser user(String name, String role) {
        return users.saveAndFlush(new AppUser(name + "@example.test", name, passwords.encode(PASSWORD), role));
    }

    private String login(AppUser user) throws Exception {
        var result = mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + user.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private static String bearer(String token) { return "Bearer " + token; }

    private static String draft(String type, Long id, String name) {
        return "{\"changeType\":\"" + type + "\",\"villageId\":" + id
                + ",\"draft\":{\"nameAr\":\"" + name + "\",\"governorate\":\"Nablus\"},"
                + "\"evidence\":{\"title\":\"Synthetic identity fixture\",\"url\":\"https://example.test/identity-fixture\",\"note\":\"Synthetic evidence for identity tests\"}}";
    }

    private long submit(String token, String type, Long villageId, String name) throws Exception {
        var response = mvc.perform(post("/api/v1/edit-requests").header("Authorization", bearer(token))
                .contentType(APPLICATION_JSON).content(draft(type, villageId, name)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(response, "$.id")).longValue();
    }

    private void review(String token, long id, String decision, String comment) throws Exception {
        mvc.perform(post("/api/v1/edit-requests/" + id + "/review").header("Authorization", bearer(token))
                .contentType(APPLICATION_JSON).content("{\"decision\":\"" + decision + "\",\"comment\":\"" + comment + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(decision));
    }
}
