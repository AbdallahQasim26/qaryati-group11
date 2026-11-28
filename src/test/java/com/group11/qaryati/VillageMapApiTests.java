package com.group11.qaryati;

import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.SessionService;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.contains;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Coordinates named "Synthetic" are isolated, rolled-back fixtures in the empty Gulf of Guinea
 * (around 1N 3E), far from any real record. They are not facts about any place.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class VillageMapApiTests {
    private static final String MAP = "/api/v1/villages/map";
    private static final String SYNTHETIC_GOVERNORATE = "Synthetic Governorate";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        // The same disposable-cluster identity checks must pass before anything can write.
        QaryatiApplicationTests.database(properties);
    }

    private long village(String name, Double latitude, Double longitude) {
        return jdbc.queryForObject("""
                INSERT INTO villages(name_ar, name_en, governorate, latitude, longitude)
                VALUES (?, ?, ?, CAST(? AS NUMERIC), CAST(? AS NUMERIC)) RETURNING id
                """, Long.class, name, name, SYNTHETIC_GOVERNORATE, latitude, longitude);
    }

    private long verifiedVillage(String name, double latitude, double longitude) {
        long id = village(name, latitude, longitude);
        jdbc.update("""
                INSERT INTO village_location_sources
                    (village_id, latitude, longitude, source_id, retrieved_on, verified)
                VALUES (?, ?, ?, (SELECT min(id) FROM sources), CURRENT_DATE, TRUE)
                """, id, latitude, longitude);
        return id;
    }

    private static String nearby(long id) { return "/api/v1/villages/" + id + "/nearby"; }

    @Test void geographicRegionCombinesWithClassificationAndKeepsUnknownsOut() throws Exception {
        long gaza = village("Synthetic geographic camp", 1.0, 3.0);
        long historical = village("Synthetic geographic historical", null, null);
        village("Synthetic geographic unknown", null, null);
        jdbc.update("UPDATE villages SET governorate='Deir al-Balah' WHERE id=?", gaza);
        jdbc.update("UPDATE villages SET governorate=NULL WHERE id=?", historical);
        jdbc.update("""
                INSERT INTO locality_metadata(village_id,locality_type,historical_status,geographic_region,
                                              historical_district, verified_on, identity_source_id)
                SELECT f.*, CURRENT_DATE, (SELECT min(id) FROM sources)
                FROM (VALUES (?, 'CAMP', 'CURRENT', NULL, NULL),
                             (?, 'VILLAGE', 'DEPOPULATED', 'PALESTINE_1948', 'Acre')) f
                """, gaza, historical);

        mvc.perform(get(MAP).param("geographicRegion", "GAZA_STRIP").param("localityType", "CAMP")
                        .param("name", "geographic camp"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.villages[0].id").value(gaza))
                .andExpect(jsonPath("$.villages[0].geographicRegion").value("GAZA_STRIP"))
                .andExpect(jsonPath("$.villages[0].verifiedOn").exists());
        mvc.perform(get("/api/v1/villages/search").param("geographicRegion", "PALESTINE_1948")
                        .param("historicalDistrict", "Acre").param("name", "Synthetic geographic"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.villages[0].id").value(historical))
                .andExpect(jsonPath("$.villages[0].geographicRegion").value("PALESTINE_1948"))
                .andExpect(jsonPath("$.villages[0].verifiedOn").exists());
        mvc.perform(get("/api/v1/villages/coverage").param("geographicRegion", "GAZA_STRIP"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.located").value(1))
                .andExpect(jsonPath("$.governorates[0]").value("Deir al-Balah"));
        mvc.perform(get(MAP).param("geographicRegion", "UNKNOWN")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/search").param("geographicRegion", "UNKNOWN")).andExpect(status().isBadRequest());
    }

    @Test void migrationLocatesAllFiveSeedVillagesFromCitedOpenStreetMapNodes() throws Exception {
        mvc.perform(get(MAP)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.locatedCount").value(5))
                .andExpect(jsonPath("$.villages.length()").value(5))
                .andExpect(jsonPath("$.villages[?(@.nameEn=='Battir')].latitude").value(31.725431))
                .andExpect(jsonPath("$.villages[?(@.nameEn=='Battir')].longitude").value(35.135404))
                .andExpect(jsonPath("$.villages[?(@.nameEn=='Battir')].locationSource.url")
                        .value("https://www.openstreetmap.org/node/431635457"));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM villages v JOIN village_location_sources l ON l.village_id = v.id
                  AND l.latitude = v.latitude AND l.longitude = v.longitude
                JOIN sources s ON s.id = l.source_id
                WHERE s.publisher = 'OpenStreetMap contributors' AND s.url LIKE 'https://www.openstreetmap.org/node/%'
                  AND l.retrieved_on IS NOT NULL AND l.verification_note LIKE '%Wikidata Q%'
                """, Integer.class)).isEqualTo(5);
    }

    /** Runs the real V1-V6 then V7 upgrade in its own schema of the disposable cluster. */
    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void upgradingAnExistingDatabaseKeepsManualDataAndOnlyStalesProposalsOnChangedVillages() {
        String schema = "upgrade_fixture";
        try {
            upgradeTo(schema, "6");
            jdbc.update("UPDATE upgrade_fixture.villages SET latitude=1, longitude=3 WHERE name_en='Battir'");
            jdbc.update("UPDATE upgrade_fixture.villages SET latitude=1 WHERE name_en='Beit Furik'");
            jdbc.update("UPDATE upgrade_fixture.villages SET name_ar='Synthetic renamed' WHERE name_en='Burqin'");
            long unrelated = jdbc.queryForObject("INSERT INTO upgrade_fixture.villages(name_ar,governorate) VALUES ('Synthetic unrelated','Test') RETURNING id", Long.class);
            long editor = jdbc.queryForObject("INSERT INTO upgrade_fixture.app_users(email,display_name,password_hash,role) VALUES ('upgrade@example.test','Upgrade','not-a-real-hash','EDITOR') RETURNING id", Long.class);
            long onLocatedVillage = pendingUpdate("Sebastia", editor);
            long onManualVillage = pendingUpdate("Battir", editor);

            upgradeTo(schema, "7");

            assertThat(jdbc.queryForObject("SELECT latitude FROM upgrade_fixture.villages WHERE name_en='Sebastia'", java.math.BigDecimal.class)).isEqualByComparingTo("32.275813");
            assertThat(jdbc.queryForObject("SELECT latitude FROM upgrade_fixture.villages WHERE name_en='Battir'", java.math.BigDecimal.class)).isEqualByComparingTo("1");
            assertThat(jdbc.queryForObject("SELECT longitude FROM upgrade_fixture.villages WHERE name_en='Beit Furik'", java.math.BigDecimal.class)).isNull();
            assertThat(jdbc.queryForObject("SELECT latitude FROM upgrade_fixture.villages WHERE name_en='Burqin'", java.math.BigDecimal.class)).isNull();
            assertThat(jdbc.queryForObject("SELECT latitude FROM upgrade_fixture.villages WHERE id=?", java.math.BigDecimal.class, unrelated)).isNull();
            assertThat(jdbc.queryForList("""
                    SELECT v.name_en FROM upgrade_fixture.village_location_sources l
                    JOIN upgrade_fixture.villages v ON v.id = l.village_id ORDER BY v.name_en
                    """, String.class)).containsExactly("Deir Istiya", "Sebastia");
            // A proposal drafted before the location existed must not erase it when approved.
            assertThat(isStale(onLocatedVillage)).isTrue();
            assertThat(isStale(onManualVillage)).isFalse();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM upgrade_fixture.edit_requests WHERE status='PENDING'", Integer.class)).isEqualTo(2);
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS upgrade_fixture CASCADE");
        }
    }

    /** Runs the real V7 to V8 upgrade in its own schema of the disposable cluster. */
    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void documentedRecordsKeepPendingProposalsValidAndSkipChangedVillages() {
        String schema = "upgrade_fixture";
        try {
            upgradeTo(schema, "7");
            jdbc.update("UPDATE upgrade_fixture.villages SET name_ar='Synthetic renamed' WHERE name_en='Burqin'");
            long editor = jdbc.queryForObject("INSERT INTO upgrade_fixture.app_users(email,display_name,password_hash,role) VALUES ('upgrade@example.test','Upgrade','not-a-real-hash','EDITOR') RETURNING id", Long.class);
            long pending = pendingUpdate("Battir", editor);

            upgradeTo(schema, "8");

            assertThat(isStale(pending)).isFalse();
            assertThat(jdbc.queryForList("""
                    SELECT DISTINCT v.name_en FROM upgrade_fixture.village_population p
                    JOIN upgrade_fixture.villages v ON v.id = p.village_id ORDER BY v.name_en
                    """, String.class)).containsExactly("Battir", "Beit Furik", "Deir Istiya", "Sebastia");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM upgrade_fixture.sources WHERE title LIKE '%Burqin%'", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM upgrade_fixture.village_sources", Integer.class)).isEqualTo(4);
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS upgrade_fixture CASCADE");
        }
    }

    private void upgradeTo(String schema, String version) {
        org.flywaydb.core.Flyway.configure().dataSource(jdbc.getDataSource()).schemas(schema)
                .locations("classpath:db/migration").target(version).load().migrate();
    }

    private long pendingUpdate(String villageName, long editor) {
        return jdbc.queryForObject("""
                INSERT INTO upgrade_fixture.edit_requests(village_id, editor_id, change_type, base_hash, proposed_data)
                SELECT v.id, ?, 'UPDATE', md5(to_jsonb(v)::text), '{}'::jsonb
                FROM upgrade_fixture.villages v WHERE v.name_en = ? RETURNING id
                """, Long.class, editor, villageName);
    }

    private boolean isStale(long request) {
        return jdbc.queryForObject("""
                SELECT r.base_hash IS DISTINCT FROM md5(to_jsonb(v)::text)
                FROM upgrade_fixture.edit_requests r JOIN upgrade_fixture.villages v ON v.id = r.village_id WHERE r.id = ?
                """, Boolean.class, request);
    }

    @Test void mapDtoExposesOnlyTheLightweightPublicFields() throws Exception {
        long id = jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Battir'", Long.class);
        jdbc.update("UPDATE villages SET location_description='Synthetic internal text', name_origin='Synthetic origin' WHERE id=?", id);
        String body = mvc.perform(get(MAP).param("name", "Battir")).andExpect(status().isOk())
                .andExpect(jsonPath("$.villages[0].profileUrl").value("/village.html?id=" + id))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> village = JsonPath.read(body, "$.villages[0]");
        assertThat(village).containsOnlyKeys("id", "nameAr", "nameEn", "governorate", "locationAvailable",
                "latitude", "longitude", "profileUrl", "locationSource", "localityType", "historicalStatus",
                "historicalDistrict", "geographicRegion", "verifiedOn");
        assertThat(body).doesNotContain("Synthetic internal text", "Synthetic origin");
    }

    @Test void villagesWithoutCoordinatesRemainListedWithoutInventedValues() throws Exception {
        long missing = village("Synthetic missing", null, null);
        mvc.perform(get(MAP).param("governorate", SYNTHETIC_GOVERNORATE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.locatedCount").value(0))
                .andExpect(jsonPath("$.villages[0].id").value(missing))
                .andExpect(jsonPath("$.villages[0].locationAvailable").value(false))
                .andExpect(jsonPath("$.villages[0].latitude").isEmpty())
                .andExpect(jsonPath("$.villages[0].longitude").isEmpty())
                .andExpect(jsonPath("$.villages[0].locationSource").isEmpty());
    }

    @Test void halfACoordinateIsNotALocationAnywhere() throws Exception {
        long onlyLatitude = village("Synthetic only latitude", 1.0, null);
        long onlyLongitude = village("Synthetic only longitude", null, 3.0);
        long complete = verifiedVillage("Synthetic complete", 1.0, 3.0);
        mvc.perform(get(MAP).param("governorate", SYNTHETIC_GOVERNORATE))
                .andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.locatedCount").value(1))
                .andExpect(jsonPath("$.villages[?(@.id==" + onlyLatitude + ")].latitude").value(org.hamcrest.Matchers.contains((Object) null)));
        mvc.perform(get(nearby(onlyLongitude))).andExpect(status().isOk())
                .andExpect(jsonPath("$.locationAvailable").value(false)).andExpect(jsonPath("$.villages").isEmpty());
        mvc.perform(get(nearby(complete)).param("radiusKm", "1")).andExpect(jsonPath("$.villages").isEmpty());
    }

    @Test void searchMatchesArabicAndEnglishAndSpellingVariantsOfArabic() throws Exception {
        mvc.perform(get(MAP).param("name", "سبسطية")).andExpect(jsonPath("$.villages[0].nameEn").value("Sebastia")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(MAP).param("name", "bAtTiR")).andExpect(jsonPath("$.villages[0].nameEn").value("Battir")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(MAP).param("name", "  furik ")).andExpect(jsonPath("$.villages[0].nameEn").value("Beit Furik"));
        mvc.perform(get(MAP).param("name", "دير إستيا")).andExpect(jsonPath("$.villages[0].nameEn").value("Deir Istiya"));
        mvc.perform(get(MAP).param("name", "سبسطيه")).andExpect(jsonPath("$.villages[0].nameEn").value("Sebastia"));
    }

    @Test void searchTreatsWildcardsAndNullBytesAsPlainText() throws Exception {
        for (String text : List.of("%", "_", "\\", "' OR 1=1 --")) {
            mvc.perform(get(MAP).param("name", text)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        }
        mvc.perform(get(MAP).param("name", "Bat\u0000tir")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
    }

    @Test void governorateFilterIsCaseInsensitiveAndCombinesWithSearch() throws Exception {
        mvc.perform(get(MAP).param("governorate", "nablus")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
        mvc.perform(get(MAP).param("governorate", "Nablus").param("name", "Battir"))
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(MAP).param("governorate", "Nablus").param("name", "Furik"))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test void emptyResultsAreSuccessfulAndKeepEveryGovernorateOption() throws Exception {
        mvc.perform(get(MAP).param("name", "no-such-village-fixture")).andExpect(status().isOk())
                .andExpect(jsonPath("$.villages").isEmpty()).andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.locatedCount").value(0))
                .andExpect(jsonPath("$.governorates", contains("Bethlehem", "Jenin", "Nablus", "Salfit")));
    }

    @Test void databaseRejectsLatitudeOutOfRange() {
        assertThatThrownBy(() -> village("Synthetic invalid latitude", 90.5, 3.0))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void databaseRejectsLongitudeOutOfRange() {
        assertThatThrownBy(() -> village("Synthetic invalid longitude", 1.0, -180.5))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void provenanceTableRejectsCoordinatesOutOfRange() {
        long id = village("Synthetic provenance", 1.0, 3.0);
        long source = jdbc.queryForObject("INSERT INTO sources(title,url) VALUES ('Synthetic source','https://example.invalid/range') RETURNING id", Long.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO village_location_sources(village_id,latitude,longitude,source_id,retrieved_on) VALUES (?,91,3,?,CURRENT_DATE)", id, source))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void editProposalsWithInvalidCoordinatesAreRejected() throws Exception {
        AppUser editor = users.saveAndFlush(new AppUser("map-editor@example.test", "Map Editor", "not-a-real-hash", "EDITOR"));
        String token = sessions.issue(editor).accessToken();
        for (String coordinates : List.of("\"latitude\":91,\"longitude\":3", "\"latitude\":1,\"longitude\":181")) {
            mvc.perform(post("/api/v1/edit-requests").header("Authorization", "Bearer " + token).contentType(APPLICATION_JSON)
                    .content("{\"changeType\":\"CREATE\",\"villageId\":null,\"draft\":{\"nameAr\":\"Synthetic\",\"governorate\":\"Test\"," + coordinates + "}}"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test void nearbyExcludesOriginSortsByDistanceAndAppliesRadius() throws Exception {
        long origin = verifiedVillage("Synthetic origin", 1.0, 3.0);
        long far = verifiedVillage("Synthetic far", 1.3, 3.0);       // about 33.36 km
        long closest = verifiedVillage("Synthetic closest", 1.1, 3.0); // about 11.12 km
        long middle = verifiedVillage("Synthetic middle", 1.2, 3.0);   // about 22.24 km
        long beyond = verifiedVillage("Synthetic beyond", 2.0, 3.0);   // about 111.19 km
        long unverified = verifiedVillage("Synthetic unverified", 1.05, 3.0);
        jdbc.update("UPDATE village_location_sources SET verified=FALSE WHERE village_id=?", unverified);
        village("Synthetic missing", null, null);
        mvc.perform(get(nearby(origin)).param("radiusKm", "40")).andExpect(status().isOk())
                .andExpect(jsonPath("$.origin.id").value(origin))
                .andExpect(jsonPath("$.radiusKm").value(40.0))
                .andExpect(jsonPath("$.locationAvailable").value(true))
                .andExpect(jsonPath("$.villages[*].id", contains((int) closest, (int) middle, (int) far)))
                .andExpect(jsonPath("$.villages[0].distanceKm", closeTo(11.12, 0.01)))
                .andExpect(jsonPath("$.villages[1].distanceKm", closeTo(22.24, 0.01)))
                .andExpect(jsonPath("$.villages[2].distanceKm", closeTo(33.36, 0.01)))
                .andExpect(jsonPath("$.villages[0].profileUrl").value("/village.html?id=" + closest));
        mvc.perform(get(nearby(origin)).param("radiusKm", "200"))
                .andExpect(jsonPath("$.villages[3].id").value(beyond)).andExpect(jsonPath("$.villages.length()").value(4));
    }

    @Test void nearbyUsesTheDefaultRadiusAndOrdersRealVillages() throws Exception {
        long sebastia = jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Sebastia'", Long.class);
        String body = mvc.perform(get(nearby(sebastia))).andExpect(status().isOk())
                .andExpect(jsonPath("$.radiusKm").value(20.0))
                .andReturn().getResponse().getContentAsString();
        List<String> names = JsonPath.read(body, "$.villages[*].nameEn");
        List<Double> distances = JsonPath.read(body, "$.villages[*].distanceKm");
        assertThat(names).containsExactlyInAnyOrder("Beit Furik", "Deir Istiya");
        assertThat(distances).isSorted().allSatisfy(d -> assertThat(d).isBetween(10.0, 20.0));
        assertThat(distances.get(0)).isCloseTo(17.0, within(1.0));
    }

    @Test void nearbyWithNoNeighboursIsAnEmptySuccess() throws Exception {
        long isolated = verifiedVillage("Synthetic isolated", 1.0, 3.0);
        mvc.perform(get(nearby(isolated)).param("radiusKm", "5")).andExpect(status().isOk())
                .andExpect(jsonPath("$.locationAvailable").value(true)).andExpect(jsonPath("$.villages").isEmpty());
    }

    @Test void nearbyForVillageWithoutCoordinatesInventsNothing() throws Exception {
        long missing = village("Synthetic missing", null, null);
        mvc.perform(get(nearby(missing))).andExpect(status().isOk())
                .andExpect(jsonPath("$.locationAvailable").value(false))
                .andExpect(jsonPath("$.origin.latitude").isEmpty())
                .andExpect(jsonPath("$.villages").isEmpty());
    }

    @Test void nearbyRejectsMissingVillagesAndInvalidInput() throws Exception {
        mvc.perform(get(nearby(999999))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/villages/no-number/nearby")).andExpect(status().isBadRequest());
        long id = jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Battir'", Long.class);
        for (String radius : List.of("0", "-5", "200.5", "abc", "NaN", "Infinity")) {
            mvc.perform(get(nearby(id)).param("radiusKm", radius)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").exists());
        }
        mvc.perform(get(nearby(id)).param("radiusKm", "200")).andExpect(status().isOk());
    }

    @Test void citationStopsApplyingOnceCoordinatesChange() throws Exception {
        long id = jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Battir'", Long.class);
        mvc.perform(get("/api/v1/villages/" + id + "/profile"))
                .andExpect(jsonPath("$.locationSource.publisher").value("OpenStreetMap contributors"));
        jdbc.update("UPDATE villages SET latitude=1, longitude=3 WHERE id=?", id);
        mvc.perform(get(MAP).param("name", "Battir"))
                .andExpect(jsonPath("$.locatedCount").value(0))
                .andExpect(jsonPath("$.villages[0].locationAvailable").value(false))
                .andExpect(jsonPath("$.villages[0].latitude").isEmpty())
                .andExpect(jsonPath("$.villages[0].longitude").isEmpty())
                .andExpect(jsonPath("$.villages[0].locationSource").isEmpty());
        mvc.perform(get("/api/v1/villages/" + id + "/profile")).andExpect(status().isOk())
                .andExpect(jsonPath("$.locationSource").isEmpty());
    }

    @Test void unverifiedCitationsCannotRevealCoordinatesThroughMapBoundsOrNearby() throws Exception {
        long id = verifiedVillage("Synthetic withheld", 1, 3);
        jdbc.update("UPDATE village_location_sources SET verified=FALSE WHERE village_id=?", id);
        mvc.perform(get(MAP).param("name", "Synthetic withheld"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.locatedCount").value(0))
                .andExpect(jsonPath("$.villages[0].locationAvailable").value(false))
                .andExpect(jsonPath("$.villages[0].latitude").isEmpty())
                .andExpect(jsonPath("$.villages[0].longitude").isEmpty());
        mvc.perform(get(MAP).param("name", "Synthetic withheld").param("minLat", "0").param("maxLat", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(nearby(id))).andExpect(status().isOk())
                .andExpect(jsonPath("$.origin.latitude").isEmpty()).andExpect(jsonPath("$.villages").isEmpty());
    }

    @Test void provenanceDoesNotChangeTheRevisionColumnsOfVillages() {
        // Pending UPDATE proposals compare md5(to_jsonb(villages row)); new columns would stale them all.
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema='public' AND table_name='villages'", String.class))
                .containsExactlyInAnyOrder("id", "name_ar", "name_en", "governorate", "latitude", "longitude",
                        "location_description", "name_origin");
    }

    @Test void mapRoutesAreReadOnlyForAnonymousVisitors() throws Exception {
        mvc.perform(post(MAP).contentType(APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/villages/1/nearby").contentType(APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get(MAP)).andExpect(status().isOk());
    }
}
