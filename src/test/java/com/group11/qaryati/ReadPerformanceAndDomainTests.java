package com.group11.qaryati;

import com.group11.qaryati.village.details.VillageProfileQueryRepository;
import com.group11.qaryati.village.details.VillageProfileService;
import java.sql.Connection;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class ReadPerformanceAndDomainTests {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired VillageProfileService profileService;
    @MockitoSpyBean VillageProfileQueryRepository profileRepo;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @Test
    void v20MetadataAndCulturalHeritageEndpointsExposeDataAndRespectPagination() throws Exception {
        long battirId = jdbc.queryForObject("SELECT id FROM villages WHERE name_en = 'Battir'", Long.class);
        long sourceId = jdbc.queryForObject("SELECT id FROM sources ORDER BY id LIMIT 1", Long.class);

        jdbc.update("""
                INSERT INTO locality_metadata(
                    village_id, locality_type, historical_status, historical_district, verified_on, identity_source_id,
                    historical_overview, municipal_affiliation, sub_district, topography, elevation_meters, land_area_dunums)
                VALUES (?, 'VILLAGE', 'CURRENT', 'Bethlehem', CURRENT_DATE, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (village_id) DO UPDATE SET
                    historical_overview = EXCLUDED.historical_overview,
                    municipal_affiliation = EXCLUDED.municipal_affiliation,
                    sub_district = EXCLUDED.sub_district,
                    topography = EXCLUDED.topography,
                    elevation_meters = EXCLUDED.elevation_meters,
                    land_area_dunums = EXCLUDED.land_area_dunums
                """,
                battirId, sourceId,
                "Ancient Roman agricultural terraces preserved through communal irrigation.",
                "Battir Village Council",
                "Bethlehem Governorate Western Countryside",
                "Terraced limestone hills",
                760,
                8020.50);

        jdbc.update("""
                INSERT INTO village_cultural_heritage(village_id, heritage_type, name, description, source_id)
                VALUES (?, 'PRACTICE', 'Al-Jinan Irrigation System', 'Traditional eight-family rotational water channel system.', ?),
                       (?, 'FOOD', 'Battiri Eggplant', 'Heirloom violet eggplant cultivated on irrigated terraces.', ?)
                """, battirId, sourceId, battirId, sourceId);

        mvc.perform(get("/api/v1/villages/" + battirId + "/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.historicalOverview").value("Ancient Roman agricultural terraces preserved through communal irrigation."))
                .andExpect(jsonPath("$.municipalAffiliation").value("Battir Village Council"))
                .andExpect(jsonPath("$.subDistrict").value("Bethlehem Governorate Western Countryside"))
                .andExpect(jsonPath("$.topography").value("Terraced limestone hills"))
                .andExpect(jsonPath("$.elevationMeters").value(760))
                .andExpect(jsonPath("$.landAreaDunums").value(8020.50))
                .andExpect(jsonPath("$.culturalHeritage.length()").value(2))
                .andExpect(jsonPath("$.culturalHeritage[0].heritageType").value("PRACTICE"));

        mvc.perform(get("/api/v1/villages/" + battirId + "/cultural-heritage")
                        .param("limit", "1").param("offset", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Battiri Eggplant"));

        mvc.perform(get("/api/v1/villages/" + battirId + "/agriculture"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/villages/" + battirId + "/facilities"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/villages/9999999/cultural-heritage"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/villages/" + battirId + "/cultural-heritage").param("limit", "201"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void culturalHeritageCheckConstraintRejectsInvalidHeritageType() {
        long battirId = jdbc.queryForObject("SELECT id FROM villages WHERE name_en = 'Battir'", Long.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO village_cultural_heritage(village_id, heritage_type, name) VALUES (?, 'INVALID_TYPE', 'Bad')",
                battirId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void getProfileEliminatesRedundantVillageExistenceLookups() {
        long sebastiaId = jdbc.queryForObject("SELECT id FROM villages WHERE name_en = 'Sebastia'", Long.class);
        reset(profileRepo);

        var profile = profileService.getProfile(sebastiaId);
        assertThat(profile.id()).isEqualTo(sebastiaId);

        verify(profileRepo, times(1)).findBaseProfile(sebastiaId);
        verify(profileRepo, never()).villageExistsById(sebastiaId);
    }

    @Test
    void mapEndpointSupportsBoundingBoxFilteringAndValidatesBounds() throws Exception {
        // Battir is ~31.725N, 35.135E; Sebastia is ~32.275N, 35.195E.
        mvc.perform(get("/api/v1/villages/map")
                        .param("minLat", "31.70").param("maxLat", "31.80")
                        .param("minLon", "35.10").param("maxLon", "35.20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.villages[?(@.nameEn=='Battir')]").isNotEmpty())
                .andExpect(jsonPath("$.villages[?(@.nameEn=='Sebastia')]").isEmpty());

        mvc.perform(get("/api/v1/villages/map").param("minLat", "31.70"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/map").param("minLat", "33.0").param("maxLat", "31.0"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void explainVerifiesTrigramAndRegionKeyIndexUsageWhenSeqScanDisabled() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("SET LOCAL enable_seqscan = off");

                StringBuilder trigramPlan = new StringBuilder();
                try (var rs = stmt.executeQuery(
                        "EXPLAIN SELECT id FROM villages WHERE qaryati_search_normalize(name_en) LIKE '%battir%'")) {
                    while (rs.next()) {
                        trigramPlan.append(rs.getString(1)).append('\n');
                    }
                }
                assertThat(trigramPlan.toString()).contains("idx_villages_name_en_trgm");

                StringBuilder regionPlan = new StringBuilder();
                try (var rs = stmt.executeQuery(
                        "EXPLAIN SELECT id FROM villages WHERE qaryati_region_key(governorate) = qaryati_region_key('Nablus')")) {
                    while (rs.next()) {
                        regionPlan.append(rs.getString(1)).append('\n');
                    }
                }
                assertThat(regionPlan.toString()).contains("idx_villages_region_key");

                StringBuilder districtPlan = new StringBuilder();
                try (var rs = stmt.executeQuery(
                        "EXPLAIN SELECT village_id FROM locality_metadata WHERE qaryati_region_key(historical_district) = qaryati_region_key('Nablus')")) {
                    while (rs.next()) {
                        districtPlan.append(rs.getString(1)).append('\n');
                    }
                }
                assertThat(districtPlan.toString()).contains("idx_locality_district_key");
            } finally {
                conn.rollback();
            }
        }
    }
}
