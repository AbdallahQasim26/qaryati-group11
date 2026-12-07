package com.group11.qaryati;

import java.nio.charset.StandardCharsets;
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

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class LocalityExportApiTests {
    private static final String EXPORT = "/api/v1/villages/export";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @Test
    void publicJsonExportIncludesFilteredArabicAliasCitationsAndOnlyVerifiedCoordinates() throws Exception {
        long village = addLocality("قرية تصدير اختبارية", "=HYPERLINK(\"https://private.invalid\")",
                "Export test governorate");
        long source = addSource("Synthetic public source", "https://example.test/public-citation");
        jdbc.update("UPDATE villages SET latitude=31.5,longitude=35.0 WHERE id=?", village);
        jdbc.update("""
                INSERT INTO village_location_sources(village_id,latitude,longitude,source_id,retrieved_on,
                    verification_note,verified,location_kind)
                VALUES (?,31.5,35.0,?,CURRENT_DATE,'Synthetic verified location',true,'CURRENT')
                """, village, source);
        jdbc.update("""
                INSERT INTO village_names(village_id,name,language_code,name_kind,source_id)
                VALUES (?,'اسم بديل عربي للتصدير','ar','ALTERNATIVE',?)
                """, village, source);
        jdbc.update("""
                INSERT INTO village_population(village_id,population_count,reference_year,source_id,notes,observation_type)
                VALUES (?,0,2000,?,'Synthetic zero is an observed value','CENSUS')
                """, village, source);
        jdbc.update("""
                INSERT INTO village_history_events(village_id,event_year,title,description,source_id)
                VALUES (?,1948,'حدث تاريخي للتصدير','Synthetic historical description',?)
                """, village, source);
        jdbc.update("INSERT INTO village_sources(village_id,source_id,reference_note) VALUES (?,?,'Public reference')",
                village, source);
        addPrivateProposal(village);

        mvc.perform(get(EXPORT).param("format", "json")
                        .param("name", "بديل عربي")
                        .param("governorate", "Export test governorate")
                        .param("categories", "names,population,history,sources"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("qaryati-localities.json")))
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.categories").value(org.hamcrest.Matchers.contains(
                        "localities", "names", "population", "history", "sources")))
                .andExpect(jsonPath("$.data[0].nameAr").value("قرية تصدير اختبارية"))
                .andExpect(jsonPath("$.data[0].nameEn").value("=HYPERLINK(\"https://private.invalid\")"))
                .andExpect(jsonPath("$.data[0].locationAvailable").value(true))
                .andExpect(jsonPath("$.data[0].latitude").value(31.5))
                .andExpect(jsonPath("$.data[0].population[0].populationCount").value(0))
                .andExpect(jsonPath("$.data[0].population[0].observationType").value("CENSUS"))
                .andExpect(jsonPath("$.data[0].population[0].sourceUrl").value("https://example.test/public-citation"))
                .andExpect(jsonPath("$.data[0].names[0].name").value("اسم بديل عربي للتصدير"))
                .andExpect(jsonPath("$.data[0].history[0].title").value("حدث تاريخي للتصدير"))
                .andExpect(jsonPath("$.data[0].sources[0].referenceNote").value("Public reference"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private proposal payload"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private@example.test"))));
    }

    @Test
    void csvIsUtf8AndEscapesSpreadsheetFormulasWhileKeepingQuotedColumns() throws Exception {
        addLocality("قرية CSV عربية", "=1+1", "Export CSV governorate");
        var result = mvc.perform(get(EXPORT).param("format", "csv")
                        .param("governorate", "Export CSV governorate")
                        .param("categories", "localities"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("qaryati-localities.csv")))
                .andExpect(header().string("X-Export-Count", "1"))
                .andReturn();

        String csv = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\uFEFF").contains("قرية CSV عربية", "'=1+1", "\"name_ar\"");
    }

    @Test
    void pagesResultsAndReturnsStableEmptyAndInvalidParameterResponses() throws Exception {
        addLocality("Synthetic export page A", "A", "Export pagination governorate");
        addLocality("Synthetic export page B", "B", "Export pagination governorate");
        mvc.perform(get(EXPORT).param("governorate", "Export pagination governorate")
                        .param("categories", "localities").param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.hasMore").value(true));
        mvc.perform(get(EXPORT).param("governorate", "No matching export governorate"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0))
                .andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get(EXPORT).param("format", "xml")).andExpect(status().isBadRequest());
        mvc.perform(get(EXPORT).param("categories", "names,credentials")).andExpect(status().isBadRequest());
        mvc.perform(get(EXPORT).param("limit", "1001")).andExpect(status().isBadRequest());
    }

    private long addLocality(String nameAr, String nameEn, String governorate) {
        return jdbc.queryForObject("""
                INSERT INTO villages(name_ar,name_en,governorate) VALUES (?,?,?) RETURNING id
                """, Long.class, nameAr, nameEn, governorate);
    }

    private long addSource(String title, String url) {
        return jdbc.queryForObject("INSERT INTO sources(title,publisher,url) VALUES (?, 'Synthetic exporter', ?) RETURNING id",
                Long.class, title, url);
    }

    private void addPrivateProposal(long villageId) {
        long userId = jdbc.queryForObject("""
                INSERT INTO app_users(email,display_name,password_hash,role)
                VALUES ('private@example.test','Private fixture','not-a-real-hash','EDITOR') RETURNING id
                """, Long.class);
        jdbc.update("""
                INSERT INTO edit_requests(village_id,editor_id,change_type,proposed_data)
                VALUES (?,?,'UPDATE','{\"note\":\"private proposal payload\"}'::jsonb)
                """, villageId, userId);
    }
}
