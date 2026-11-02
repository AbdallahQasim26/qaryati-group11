package com.group11.qaryati;

import com.group11.qaryati.statistics.StatisticsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class StatisticsContractTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired StatisticsService statistics;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @Test void overviewIsPublicAndCountsTheMigratedRecords() throws Exception {
        mvc.perform(get("/api/v1/statistics/overview")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalVillages").value(5))
                .andExpect(jsonPath("$.villagesWithCoordinates").value(5))
                .andExpect(jsonPath("$.villagesWithPopulationRecords").value(5))
                .andExpect(jsonPath("$.populationRecords").value(23))
                .andExpect(jsonPath("$.historicalEvents").value(13))
                .andExpect(jsonPath("$.landmarks").value(5))
                .andExpect(jsonPath("$.sources").value(10))
                .andExpect(jsonPath("$.villageSourceReferences").value(5))
                .andExpect(jsonPath("$.populationByYear[0].year").value(1922))
                .andExpect(jsonPath("$.villagesByGovernorate[0].governorate").value("Nablus"))
                .andExpect(jsonPath("$.villagesByGovernorate[0].villages").value(2));
    }

    @Test void aggregatesCountUniqueVillagesAndEveryRecordWithoutJoinMultiplication() {
        var before = statistics.overview();
        long a = village("Synthetic A", "Synthetic governorate", 1.0, 3.0);
        long b = village("Synthetic B", "Synthetic governorate", null, null);
        long source1 = source("one"), source2 = source("two");
        population(a, source1, 2000); population(a, source2, 2000);
        population(a, source1, 2010); population(b, source1, 2010);
        jdbc.update("INSERT INTO village_history_events(village_id,event_year,title,source_id) VALUES (?,2000,'Synthetic history',?),(?,NULL,'Undated synthetic history',?)", a, source1, a, source2);
        jdbc.update("INSERT INTO village_landmarks(village_id,name,category) VALUES (?,'Synthetic landmark','Test'),(?,'Another synthetic landmark','Test')", a, b);
        jdbc.update("INSERT INTO village_sources(village_id,source_id) VALUES (?,?),(?,?),(?,?)", a, source1, a, source2, b, source1);
        var data = statistics.overview();
        assertThat(data.totalVillages()).isEqualTo(7);
        assertThat(data.villagesWithCoordinates()).isEqualTo(6);
        assertThat(data.villagesWithPopulationRecords()).isEqualTo(before.villagesWithPopulationRecords() + 2);
        assertThat(data.populationRecords()).isEqualTo(before.populationRecords() + 4);
        assertThat(data.historicalEvents()).isEqualTo(before.historicalEvents() + 2);
        assertThat(data.landmarks()).isEqualTo(before.landmarks() + 2);
        assertThat(data.sources()).isEqualTo(before.sources() + 2);
        assertThat(data.villageSourceReferences()).isEqualTo(before.villageSourceReferences() + 3);
        assertThat(data.villagesByGovernorate()).filteredOn(g -> g.governorate().equals("Synthetic governorate"))
                .singleElement().satisfies(g -> assertThat(g.villages()).isEqualTo(2));
        assertThat(data.populationByYear()).hasSize(before.populationByYear().size() + 2);
        assertThat(data.populationByYear()).filteredOn(y -> y.year() == 2000).singleElement().satisfies(y -> {
            assertThat(y.records()).isEqualTo(2); assertThat(y.villages()).isEqualTo(1);
        });
        assertThat(data.populationByYear()).filteredOn(y -> y.year() == 2010).singleElement().satisfies(y -> {
            assertThat(y.records()).isEqualTo(2); assertThat(y.villages()).isEqualTo(2);
        });
        assertThat(data.villagesByGovernorate().stream().mapToLong(g -> g.villages()).sum()).isEqualTo(data.totalVillages());
    }

    @Test void halfCoordinatesDoNotCountButZeroCoordinatesDo() {
        village("Synthetic latitude only", "Test", 1.0, null);
        village("Synthetic longitude only", "Test", null, 3.0);
        village("Synthetic zeros", "Test", 0.0, 0.0);
        var data = statistics.overview();
        assertThat(data.totalVillages()).isEqualTo(8);
        assertThat(data.villagesWithCoordinates()).isEqualTo(6);
    }

    @Test void emptyDatabaseHasZeroCountsAndEmptyCharts() {
        // These deletions roll back, and the shared identity guard proves this is the disposable cluster.
        jdbc.update("DELETE FROM villages"); jdbc.update("DELETE FROM sources");
        var data = statistics.overview();
        assertThat(data.totalVillages()).isZero();
        assertThat(data.villagesWithCoordinates()).isZero();
        assertThat(data.villagesWithPopulationRecords()).isZero();
        assertThat(data.populationRecords()).isZero();
        assertThat(data.historicalEvents()).isZero();
        assertThat(data.landmarks()).isZero();
        assertThat(data.sources()).isZero();
        assertThat(data.villageSourceReferences()).isZero();
        assertThat(data.villagesByGovernorate()).isEmpty(); assertThat(data.populationByYear()).isEmpty();
    }

    @Test void statisticsCannotBeWrittenAnonymously() throws Exception {
        mvc.perform(post("/api/v1/statistics/overview").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test void bothStatisticsContractsDescribeTheSameSnapshot() throws Exception {
        var body = mvc.perform(get("/api/v1/statistics/overview")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(com.jayway.jsonpath.JsonPath.<Object>read(body, "$.locatedVillages"))
                .isEqualTo(com.jayway.jsonpath.JsonPath.read(body, "$.villagesWithCoordinates"));
        assertThat(com.jayway.jsonpath.JsonPath.<Object>read(body, "$.villagesWithPopulation"))
                .isEqualTo(com.jayway.jsonpath.JsonPath.read(body, "$.villagesWithPopulationRecords"));
        assertThat(com.jayway.jsonpath.JsonPath.<Object>read(body, "$.historyEvents"))
                .isEqualTo(com.jayway.jsonpath.JsonPath.read(body, "$.historicalEvents"));
    }

    @Test void paginatedSearchMatchesMapArabicVariantsAndTreatsWildcardCharactersLiterally() throws Exception {
        for (String name : new String[]{"دير إستيا", "سبسطيه", "bAtTiR", "  furik  ", "Bat\u0000tir"}) {
            mvc.perform(get("/api/v1/villages/search").param("name", name)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1));
        }
        for (String name : new String[]{"%", "_", "!", "\\", "' OR 1=1 --"}) {
            mvc.perform(get("/api/v1/villages/search").param("name", name)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(0));
        }
        village("Synthetic 100%_!", "Test", null, null);
        village("Synthetic 100 ordinary", "Test", null, null);
        mvc.perform(get("/api/v1/villages/search").param("name", "100%_!")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test void newPagesAndSharedAssetsArePublic() throws Exception {
        for (String path : new String[]{"/", "/compare.html", "/favorites.html", "/statistics.html", "/js/site.js", "/js/compare.js", "/js/favorites.js", "/js/home.js", "/css/vendor/fonts/ibm-plex-sans-arabic-arabic-400-normal.woff2", "/css/vendor/fonts/noto-naskh-arabic-arabic-700-normal.woff2", "/js/statistics.js", "/css/site.css"}) {
            mvc.perform(get(path)).andExpect(status().isOk());
        }
    }

    private long village(String name, String governorate, Double latitude, Double longitude) {
        return jdbc.queryForObject("INSERT INTO villages(name_ar,governorate,latitude,longitude) VALUES (?,?,CAST(? AS NUMERIC),CAST(? AS NUMERIC)) RETURNING id", Long.class, name, governorate, latitude, longitude);
    }
    private long source(String name) {
        return jdbc.queryForObject("INSERT INTO sources(title) VALUES (?) RETURNING id", Long.class, "Synthetic source " + name);
    }
    private void population(long village, long source, int year) {
        jdbc.update("INSERT INTO village_population(village_id,population_count,reference_year,source_id) VALUES (?,123,?,?)", village, year, source);
    }
}
