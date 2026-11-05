package com.group11.qaryati;

import java.util.UUID;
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
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print=org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class LocalityIdentityTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) throws Exception {QaryatiApplicationTests.database(p);}
    private long village(String name,String region) {return jdbc.queryForObject("INSERT INTO villages(name_ar,governorate) VALUES (?,?) RETURNING id",Long.class,name,region);}
    private long source() {return jdbc.queryForObject("INSERT INTO sources(title,url) VALUES ('Synthetic identity source',?) RETURNING id",Long.class,"https://example.test/identity/"+UUID.randomUUID());}

    @Test void ambiguousNamesReturnDistinctIdsRegionsAndDocumentedExternalIdentifiers() throws Exception {
        long first=village("قرية اختبار الهوية","Jenin"),second=village("قرية اختبار الهوية","Nablus"),source=source();
        jdbc.update("INSERT INTO locality_external_ids(village_id,provider,external_id,source_id) VALUES (?,'WIKIDATA','Q999000001',?)",first,source);
        mvc.perform(get("/api/v1/villages/identity-candidates").param("name","قَرْيَة اختبار الهوية"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.requiresHumanReview").value(true))
            .andExpect(jsonPath("$.candidates.length()").value(2)).andExpect(jsonPath("$.candidates[0].id").value(first))
            .andExpect(jsonPath("$.candidates[1].id").value(second)).andExpect(jsonPath("$.candidates[0].externalIds[0].value").value("Q999000001"));
        mvc.perform(get("/api/v1/villages/identity-candidates").param("name","قرية اختبار الهوية").param("governorate","نابلس"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.candidates.length()").value(1)).andExpect(jsonPath("$.candidates[0].id").value(second));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM villages WHERE name_ar='قرية اختبار الهوية'",Long.class)).isEqualTo(2);
    }

    @Test void aliasMatchesAreDeduplicatedAndCandidateResultsAreBounded() throws Exception {
        long first=village("Synthetic first identity","Synthetic"),second=village("Synthetic second identity","Synthetic");
        jdbc.update("INSERT INTO village_names(village_id,name,language_code,name_kind) VALUES (?,'Synthetic identity alias','en','ALTERNATIVE'),(?,'Synthetic identity alias','en','FORMER'),(?,'Synthetic identity alias','en','ALTERNATIVE')",first,first,second);
        mvc.perform(get("/api/v1/villages/identity-candidates").param("name","Synthetic identity alias").param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.hasMore").value(true)).andExpect(jsonPath("$.candidates.length()").value(1))
            .andExpect(jsonPath("$.candidates[0].id").value(first)).andExpect(jsonPath("$.candidates[0].matchKind").value("ALTERNATIVE_NAME"));
        for(String limit:java.util.List.of("0","21"))mvc.perform(get("/api/v1/villages/identity-candidates").param("name","Synthetic").param("limit",limit)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/identity-candidates").param("name","\u200f")).andExpect(status().isBadRequest());
    }

    @Test void providerIdentityCannotBeAssignedToTwoDifferentLocalities() {
        long first=village("Synthetic provider identity","Synthetic"),second=village("Synthetic provider homonym","Synthetic"),source=source();
        jdbc.update("INSERT INTO locality_external_ids(village_id,provider,external_id,source_id) VALUES (?,'WIKIDATA','Q999000002',?)",first,source);
        assertThatThrownBy(()->jdbc.update("INSERT INTO locality_external_ids(village_id,provider,external_id,source_id) VALUES (?,'WIKIDATA','Q999000002',?)",second,source))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
