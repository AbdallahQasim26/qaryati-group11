package com.group11.qaryati;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.SessionService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class CompletenessApiTests {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;

    private long completeVillage;
    private long sparseVillage;
    private long source;
    private String verifierToken;
    private String visitorToken;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @BeforeEach
    void fixtures() {
        String nonce = UUID.randomUUID().toString().replace("-", "");
        source = jdbc.queryForObject("""
            INSERT INTO sources(title,publisher,url,published_year)
            VALUES ('Synthetic completeness source','Synthetic publisher',?,2024) RETURNING id
            """, Long.class, "https://example.test/completeness/" + nonce);
        completeVillage = jdbc.queryForObject("""
            INSERT INTO villages(name_ar,name_en,governorate,latitude,longitude)
            VALUES ('Synthetic complete locality','Synthetic complete locality','Synthetic Completeness',0,0) RETURNING id
            """, Long.class);
        sparseVillage = sparse("Synthetic sparse A");
        sparse("Synthetic sparse B");
        jdbc.update("""
            INSERT INTO locality_metadata(village_id,locality_type,historical_status,verified_on,identity_source_id,historical_overview)
            VALUES (?, 'VILLAGE','CURRENT',CURRENT_DATE,?,'Synthetic sourced historical overview')
            """, completeVillage, source);
        jdbc.update("""
            INSERT INTO village_location_sources(village_id,latitude,longitude,source_id,retrieved_on,verification_note)
            VALUES (?,0,0,?,CURRENT_DATE,'Synthetic zero coordinate pair')
            """, completeVillage, source);
        jdbc.update("INSERT INTO village_sources(village_id,source_id,reference_note) VALUES (?,?,?)",
                completeVillage, source, "Synthetic documentary source");
        jdbc.update("""
            INSERT INTO village_population(village_id,population_count,reference_year,source_id,observation_type)
            VALUES (?,0,2024,?,'CENSUS')
            """, completeVillage, source);
        jdbc.update("INSERT INTO village_history_events(village_id,event_year,title,source_id) VALUES (?,2024,'Synthetic event',?)",
                completeVillage, source);
        jdbc.update("""
            INSERT INTO village_cultural_heritage(village_id,heritage_type,name,source_id)
            VALUES (?,'TRADITION','Synthetic heritage',NULL)
            """, completeVillage);
        jdbc.update("INSERT INTO village_agriculture(village_id,item_name,source_id) VALUES (?,'Synthetic crop',NULL)", completeVillage);
        jdbc.update("""
            INSERT INTO village_facilities(village_id,facility_name,facility_type,source_id)
            VALUES (?,'Synthetic clinic','HEALTH',?)
            """, completeVillage, source);
        jdbc.update("""
            INSERT INTO village_names(village_id,name,language_code,name_kind,source_id)
            VALUES (?,'Synthetic alias','en','ALTERNATIVE',NULL)
            """, completeVillage);
        String asset = nonce + nonce;
        jdbc.update("""
            INSERT INTO village_photos(village_id,source_id,asset_key,title,author,original_url,license_url,license,
                alt_text,caption,photo_kind,display_order,verified_on)
            VALUES (?,? ,?,'Synthetic photo','Synthetic author',?,'https://creativecommons.org/licenses/by/4.0/',
                'CC BY 4.0','Synthetic alt text','Synthetic caption','DOCUMENTARY',0,CURRENT_DATE)
            """, completeVillage, source, asset, "https://example.test/photo/" + nonce);

        verifierToken = token("VERIFIER");
        visitorToken = token("VISITOR");
    }

    @Test
    void completeLocalityScoresEveryCriterionAndZeroValuesRemainPresent() throws Exception {
        JsonNode response = body(mvc.perform(as(get("/api/v1/quality/completeness/localities/{id}", completeVillage), verifierToken))
                .andExpect(status().isOk()).andReturn());
        assertThat(response.path("score").asInt()).isEqualTo(100);
        assertThat(response.path("missingCategories").isEmpty()).isTrue();
        assertThat(response.path("notApplicableCategories").isEmpty()).isTrue();
        assertThat(response.path("criteria").size()).isEqualTo(10);
        JsonNode population = criterion(response, "POPULATION");
        assertThat(population.path("status").asText()).isEqualTo("COMPLETE");
        assertThat(population.path("evidenceCount").asLong()).isEqualTo(1);
        assertThat(population.path("pointsAwarded").asInt()).isEqualTo(10);
        JsonNode coordinates = criterion(response, "COORDINATES");
        assertThat(coordinates.path("status").asText()).isEqualTo("COMPLETE");
        JsonNode sourceCoverage = response.path("sourceCoverage");
        assertThat(sourceCoverage.path("referencesWithoutValidSource").asLong()).isEqualTo(3);
        assertThat(sourceCoverage.path("validReferences").asLong()).isPositive();
        assertThat(response.path("factualAccuracyAssessed").asBoolean()).isFalse();
        assertThat(response.path("accuracyLimit").asText()).contains("does not assess factual accuracy");
        assertThat(response.path("applicabilityLimit").asText()).contains("no explicit not-applicable declaration");
        assertThat(response.path("suggestions").toString()).contains("sourceCoverage");
    }

    @Test
    void incompleteLocalityListsMissingCategoriesInsteadOfInferringNonApplicability() throws Exception {
        JsonNode response = body(mvc.perform(as(get("/api/v1/quality/completeness/localities/{id}", sparseVillage), verifierToken))
                .andExpect(status().isOk()).andReturn());
        assertThat(response.path("score").asInt()).isEqualTo(10);
        assertThat(response.path("missingCategories").size()).isEqualTo(9);
        assertThat(response.path("missingCategories").toString()).contains("ENGLISH_NAME", "POPULATION", "CULTURAL_HERITAGE");
        assertThat(response.path("notApplicableCategories").isEmpty()).isTrue();
        assertThat(response.path("suggestions").size()).isEqualTo(9);
    }

    @Test
    void localityWithOnlyBlankNameAndNoEvidenceScoresZeroAndMatchesInclusiveZeroFilter() throws Exception {
        long emptyVillage = jdbc.queryForObject("""
            INSERT INTO villages(name_ar,governorate) VALUES ('   ','   ') RETURNING id
            """, Long.class);

        JsonNode response = body(mvc.perform(as(get("/api/v1/quality/completeness/localities/{id}", emptyVillage), verifierToken))
                .andExpect(status().isOk()).andReturn());
        assertThat(response.path("score").asInt()).isZero();
        assertThat(response.path("criteria").size()).isEqualTo(10);
        for (JsonNode criterion : response.path("criteria")) {
            assertThat(criterion.path("status").asText()).isEqualTo("MISSING");
        }
        assertThat(response.path("missingCategories").size()).isEqualTo(10);
        assertThat(response.path("suggestions").size()).isEqualTo(10);
        assertThat(response.path("sourceCoverage").path("references").asLong()).isZero();

        JsonNode zeroScorePage = body(mvc.perform(as(get("/api/v1/quality/completeness/localities")
                        .param("minScore", "0").param("maxScore", "0").param("size", "100"), verifierToken))
                .andExpect(status().isOk()).andReturn());
        assertThat(find(zeroScorePage.path("content"), "villageId", Long.toString(emptyVillage))).isNotNull();
        for (JsonNode item : zeroScorePage.path("content")) {
            assertThat(item.path("score").asInt()).isZero();
        }

        mvc.perform(as(get("/api/v1/quality/completeness/localities/{id}", 0), verifierToken))
                .andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/quality/completeness/localities").param("page", "-1"), verifierToken))
                .andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/quality/completeness/localities").param("size", "0"), verifierToken))
                .andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/quality/completeness/localities").param("size", "1"), verifierToken))
                .andExpect(status().isOk());
    }

    @Test
    void partialLocalityScoresOnlyPresentCriteriaAndSeparatesPopulationFromCoordinateCompleteness() throws Exception {
        long partialVillage = jdbc.queryForObject("""
            INSERT INTO villages(name_ar,name_en,governorate,latitude)
            VALUES ('محلة جزئية','   ','Synthetic Completeness',31.5) RETURNING id
            """, Long.class);
        jdbc.update("""
            INSERT INTO village_population(village_id,population_count,reference_year,source_id,observation_type)
            VALUES (?,0,2023,?,'CENSUS')
            """, partialVillage, source);

        JsonNode response = body(mvc.perform(as(get("/api/v1/quality/completeness/localities/{id}", partialVillage), verifierToken))
                .andExpect(status().isOk()).andReturn());
        assertThat(response.path("score").asInt()).isEqualTo(20);
        assertThat(criterion(response, "ARABIC_NAME").path("status").asText()).isEqualTo("COMPLETE");
        assertThat(criterion(response, "ENGLISH_NAME").path("status").asText()).isEqualTo("MISSING");
        assertThat(criterion(response, "COORDINATES").path("status").asText()).isEqualTo("MISSING");
        assertThat(criterion(response, "POPULATION").path("status").asText()).isEqualTo("COMPLETE");
        assertThat(criterion(response, "POPULATION").path("evidenceCount").asLong()).isEqualTo(1);
        assertThat(response.path("missingCategories").size()).isEqualTo(8);
        assertThat(response.path("suggestions").size()).isEqualTo(9);
        assertThat(response.path("suggestions").toString()).contains("source links");
        assertThat(response.path("sourceCoverage").path("referencesWithoutValidSource").asLong()).isEqualTo(1);

        JsonNode populationCoverage = find(response.path("sourceCoverage").path("byCategory"), "category", "POPULATION");
        assertThat(populationCoverage).isNotNull();
        assertThat(populationCoverage.path("references").asLong()).isEqualTo(1);
        assertThat(populationCoverage.path("referencesWithoutValidSource").asLong()).isZero();
    }

    @Test
    void summaryGovernorateGroupsRangeFiltersAndStablePaginationAreConsistent() throws Exception {
        JsonNode summary = body(mvc.perform(as(get("/api/v1/quality/completeness/summary"), verifierToken))
                .andExpect(status().isOk()).andReturn());
        assertThat(summary.path("localities").asLong()).isEqualTo(8);
        assertThat(summary.path("completeLocalities").asLong()).isEqualTo(1);
        assertThat(summary.path("criteria").size()).isEqualTo(10);
        assertThat(summary.path("sourceReferences").asLong()).isPositive();
        assertThat(summary.path("referencesWithoutValidSource").asLong()).isGreaterThanOrEqualTo(3);

        JsonNode governorates = body(mvc.perform(as(get("/api/v1/quality/completeness/governorates"), verifierToken))
                .andExpect(status().isOk()).andReturn());
        JsonNode syntheticGovernorate = find(governorates, "governorate", "Synthetic Completeness");
        assertThat(syntheticGovernorate.path("localities").asLong()).isEqualTo(3);
        assertThat(syntheticGovernorate.path("completeLocalities").asLong()).isEqualTo(1);

        JsonNode perfect = body(mvc.perform(as(get("/api/v1/quality/completeness/localities")
                        .param("minScore", "100").param("maxScore", "100").param("size", "100"), verifierToken))
                .andExpect(status().isOk()).andReturn());
        assertThat(find(perfect.path("content"), "villageId", Long.toString(completeVillage))).isNotNull();
        for (JsonNode item : perfect.path("content")) assertThat(item.path("score").asInt()).isEqualTo(100);

        JsonNode first = body(mvc.perform(as(get("/api/v1/quality/completeness/localities").param("size", "1"), verifierToken))
                .andExpect(status().isOk()).andReturn());
        JsonNode second = body(mvc.perform(as(get("/api/v1/quality/completeness/localities")
                        .param("size", "1").param("page", "1"), verifierToken))
                .andExpect(status().isOk()).andReturn());
        JsonNode firstItem = first.path("content").get(0);
        JsonNode secondItem = second.path("content").get(0);
        assertThat(firstItem.path("score").asInt()).isGreaterThanOrEqualTo(secondItem.path("score").asInt());
        if (firstItem.path("score").asInt() == secondItem.path("score").asInt()) {
            assertThat(firstItem.path("villageId").asLong()).isLessThan(secondItem.path("villageId").asLong());
        }

        for (String[] range : new String[][]{{"101", "101"}, {"80", "10"}, {"-1", "100"}}) {
            mvc.perform(as(get("/api/v1/quality/completeness/localities")
                            .param("minScore", range[0]).param("maxScore", range[1]), verifierToken))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(as(get("/api/v1/quality/completeness/localities").param("size", "101"), verifierToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void completenessEndpointsKeepExistingReviewerAuthorizationAndHandleEmptyCatalog() throws Exception {
        String scoreUrl = "/api/v1/quality/completeness/localities/" + completeVillage;
        mvc.perform(get(scoreUrl)).andExpect(status().isUnauthorized());
        mvc.perform(as(get(scoreUrl), visitorToken)).andExpect(status().isForbidden());
        mvc.perform(as(get(scoreUrl), verifierToken)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/quality/completeness/localities/99999999"), verifierToken))
                .andExpect(status().isNotFound());

        jdbc.update("DELETE FROM villages");
        JsonNode summary = body(mvc.perform(as(get("/api/v1/quality/completeness/summary"), verifierToken))
                .andExpect(status().isOk()).andReturn());
        assertThat(summary.path("localities").asLong()).isZero();
        assertThat(summary.path("averageScore").asDouble()).isZero();
        assertThat(summary.path("completeLocalities").asLong()).isZero();
        assertThat(summary.path("criteria").size()).isEqualTo(10);
        assertThat(summary.path("criteria").get(0).path("coveragePercent").asDouble()).isZero();
        JsonNode page = body(mvc.perform(as(get("/api/v1/quality/completeness/localities"), verifierToken))
                .andExpect(status().isOk()).andReturn());
        assertThat(page.path("content").isEmpty()).isTrue();
        assertThat(page.path("totalElements").asLong()).isZero();
        assertThat(body(mvc.perform(as(get("/api/v1/quality/completeness/governorates"), verifierToken))
                .andExpect(status().isOk()).andReturn()).isEmpty()).isTrue();
    }

    @Test
    void pagedScoreEndpointMeasuresAgainstTwoThousandLocalitiesInIsolatedPostgres() throws Exception {
        jdbc.update("""
            INSERT INTO villages(name_ar,name_en,governorate)
            SELECT 'Synthetic benchmark '||n, 'Synthetic benchmark '||n, 'Benchmark Governorate'
            FROM generate_series(1,2000) AS n
            """);
        long total = 0;
        long medianMs;
        long[] samples = new long[5];
        for (int i = 0; i < samples.length; i++) {
            long started = System.nanoTime();
            JsonNode page = body(mvc.perform(as(get("/api/v1/quality/completeness/localities").param("size", "100"), verifierToken))
                    .andExpect(status().isOk()).andReturn());
            samples[i] = (System.nanoTime() - started) / 1_000_000;
            total = page.path("totalElements").asLong();
        }
        java.util.Arrays.sort(samples);
        medianMs = samples[samples.length / 2];
        assertThat(total).isEqualTo(2008);
        System.out.printf(java.util.Locale.ROOT,
                "COMPLETENESS_POSTGRES_PAGE localities=%d page_size=100 median_mockmvc_ms=%d samples_ms=%s%n",
                total, medianMs, java.util.Arrays.toString(samples));
    }

    private long sparse(String name) {
        return jdbc.queryForObject("INSERT INTO villages(name_ar,governorate) VALUES (?, 'Synthetic Completeness') RETURNING id",
                Long.class, name);
    }

    private String token(String role) {
        String email = "completeness-" + UUID.randomUUID() + "@example.test";
        AppUser user = users.saveAndFlush(new AppUser(email, "Synthetic " + role, "not-a-login-password", role));
        return sessions.issue(user).accessToken();
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private static JsonNode body(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsByteArray());
    }

    private static JsonNode criterion(JsonNode response, String code) {
        return find(response.path("criteria"), "code", code);
    }

    private static JsonNode find(JsonNode array, String field, String value) {
        for (JsonNode item : array) {
            JsonNode fieldValue = item.path(field);
            if (fieldValue.isNumber() && fieldValue.asText().equals(value) || fieldValue.asText().equals(value)) return item;
        }
        return null;
    }
}
