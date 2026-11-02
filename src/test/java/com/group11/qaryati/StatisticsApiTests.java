package com.group11.qaryati;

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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Records named "Synthetic" are rolled-back fixtures. They are not facts about any place. */
@SpringBootTest
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class StatisticsApiTests {
    private static final String OVERVIEW = "/api/v1/statistics/overview";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    private long village(String name, String governorate, Double latitude, Double longitude) {
        return jdbc.queryForObject("""
                INSERT INTO villages(name_ar, name_en, governorate, latitude, longitude)
                VALUES (?, ?, ?, CAST(? AS NUMERIC), CAST(? AS NUMERIC)) RETURNING id
                """, Long.class, name, name, governorate, latitude, longitude);
    }

    private long source(String title) {
        return jdbc.queryForObject("INSERT INTO sources(title) VALUES (?) RETURNING id", Long.class, title);
    }

    @Test void overviewIsPublicAndDescribesTheMigratedDataExactly() throws Exception {
        mvc.perform(get(OVERVIEW)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalVillages").value(5))
                .andExpect(jsonPath("$.locatedVillages").value(5))
                .andExpect(jsonPath("$.villagesWithHistory").value(5))
                .andExpect(jsonPath("$.villagesWithPopulation").value(5))
                .andExpect(jsonPath("$.historyEvents").value(13))
                .andExpect(jsonPath("$.populationRecords").value(23))
                .andExpect(jsonPath("$.landmarks").value(5))
                .andExpect(jsonPath("$.sources").value(10))
                .andExpect(jsonPath("$.populationTrendVillages.length()").value(5))
                .andExpect(jsonPath("$.governorates[0].governorate").value("Nablus"))
                .andExpect(jsonPath("$.governorates[0].villages").value(2))
                .andExpect(jsonPath("$.governorates[0].locatedVillages").value(2))
                .andExpect(jsonPath("$.governorates.length()").value(4));
    }

    @Test void overviewCountsAddedRecordsAndTreatsHalfACoordinateAsNoLocation() throws Exception {
        long full = village("Synthetic located", "Synthetic Governorate", 1.0, 3.0);
        long half = village("Synthetic half located", "Synthetic Governorate", 1.0, null);
        village("Synthetic no location", "Synthetic Governorate", null, null);
        long cited = source("Synthetic statistics source");
        // Two events on one village: two events, but still one village with history.
        jdbc.update("INSERT INTO village_history_events(village_id,event_year,title,source_id) VALUES (?,1900,'Synthetic event',?)", full, cited);
        jdbc.update("INSERT INTO village_history_events(village_id,title,source_id) VALUES (?,'Synthetic undated event',?)", full, cited);
        jdbc.update("INSERT INTO village_landmarks(village_id,name,category) VALUES (?,'Synthetic landmark','Test')", half);
        jdbc.update("INSERT INTO village_population(village_id,population_count,reference_year,source_id) VALUES (?,10,2000,?)", half, cited);
        mvc.perform(get(OVERVIEW)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalVillages").value(8))
                .andExpect(jsonPath("$.locatedVillages").value(6))
                .andExpect(jsonPath("$.villagesWithHistory").value(6))
                .andExpect(jsonPath("$.historyEvents").value(15))
                .andExpect(jsonPath("$.villagesWithPopulation").value(6))
                .andExpect(jsonPath("$.populationRecords").value(24))
                .andExpect(jsonPath("$.landmarks").value(6))
                .andExpect(jsonPath("$.sources").value(11))
                .andExpect(jsonPath("$.governorates[0].governorate").value("Synthetic Governorate"))
                .andExpect(jsonPath("$.governorates[0].villages").value(3))
                .andExpect(jsonPath("$.governorates[0].locatedVillages").value(1));
    }

    @Test void onlyVillagesWithTwoDistinctRecordYearsOfferATrend() throws Exception {
        long sameYear = village("Synthetic same year", "Synthetic Governorate", null, null);
        long twoYears = village("Synthetic two years", "Synthetic Governorate", null, null);
        long first = source("Synthetic first source");
        long second = source("Synthetic second source");
        jdbc.update("INSERT INTO village_population(village_id,population_count,reference_year,source_id) VALUES (?,10,2000,?),(?,12,2000,?)", sameYear, first, sameYear, second);
        jdbc.update("INSERT INTO village_population(village_id,population_count,reference_year,source_id) VALUES (?,10,2000,?),(?,12,2010,?)", twoYears, first, twoYears, first);
        mvc.perform(get(OVERVIEW)).andExpect(status().isOk())
                .andExpect(jsonPath("$.populationTrendVillages[?(@.id==" + twoYears + ")].years").value(2))
                .andExpect(jsonPath("$.populationTrendVillages[?(@.id==" + sameYear + ")]").isEmpty());
    }

    @Test void overviewIsReadOnly() throws Exception {
        mvc.perform(post(OVERVIEW)).andExpect(status().isUnauthorized());
    }

    @Test void searchIgnoresArabicSpellingVariantsAndTreatsWildcardsAsPlainText() throws Exception {
        village("دير إستيا الاختبارية", "Synthetic Governorate", null, null);
        mvc.perform(get("/api/v1/villages/search").param("name", "دير استيا الاختباريه"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        for (String wildcard : new String[] {"%", "_", "\\"}) {
            mvc.perform(get("/api/v1/villages/search").param("name", wildcard))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
        mvc.perform(get("/api/v1/villages/search").param("name", "\u0000")).andExpect(status().isOk());
    }
}
