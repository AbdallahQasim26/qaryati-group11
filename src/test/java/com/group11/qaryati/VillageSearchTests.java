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
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print=org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class VillageSearchTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) throws Exception { QaryatiApplicationTests.database(properties); }

    private long village(String ar,String en,String region) {
        return jdbc.queryForObject("INSERT INTO villages(name_ar,name_en,governorate) VALUES (?,?,?) RETURNING id",Long.class,ar,en,region);
    }

    @Test void normalizedArabicAndEnglishExactMatchesAreExplicitAndKeepStableIds() throws Exception {
        long id=village("إِمُّ صَفَا","Synthetic Umm Safa","Synthetic north");
        mvc.perform(get("/api/v1/villages/search").param("name","ام صفا").param("match","EXACT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.villages[0].id").value(id));
        mvc.perform(get("/api/v1/villages/search").param("name","SYNTHETIC UMM SAFA").param("match","EXACT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages[0].id").value(id));
        assertThat(jdbc.queryForObject("SELECT name_ar FROM villages WHERE id=?",String.class,id)).isEqualTo("إِمُّ صَفَا");
    }

    @Test void exactPrefixAndContainsHaveDifferentBoundariesAndAliasesCountOnce() throws Exception {
        long exact=village("Synthetic Needle","Needle","Synthetic");
        village("Synthetic Needle ridge","Needle ridge","Synthetic");
        village("Synthetic South Needle","South Needle","Synthetic");
        long alias=village("Synthetic other identity","Other identity","Synthetic");
        jdbc.update("INSERT INTO village_names(village_id,name,language_code,name_kind) VALUES (?,'Needle','en','ALTERNATIVE'),(?,'Needle','en','TRANSLITERATION')",alias,exact);
        mvc.perform(get("/api/v1/villages/search").param("name","Needle").param("match","EXACT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/v1/villages/search").param("name","Needle").param("match","PREFIX"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get("/api/v1/villages/search").param("name","Needle"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4));
    }

    @Test void homonymsAreSeparateAndGeographicAndClassificationFiltersDisambiguate() throws Exception {
        long north=village("Synthetic homonym","Same synthetic name","Synthetic north");
        village("Synthetic homonym","Same synthetic name","Synthetic south");
        long source=jdbc.queryForObject("INSERT INTO sources(title) VALUES ('Synthetic identity source') RETURNING id",Long.class);
        jdbc.update("INSERT INTO locality_metadata(village_id,locality_type,historical_status,historical_district,verified_on,identity_source_id) VALUES (?,'VILLAGE','DEPOPULATED','Synthetic historic district',CURRENT_DATE,?)",north,source);
        mvc.perform(get("/api/v1/villages/search").param("name","Same synthetic name").param("match","EXACT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/v1/villages/search").param("name","Same synthetic name").param("match","EXACT")
                        .param("governorate","SYNTHETIC NORTH").param("localityType","VILLAGE").param("historicalStatus","DEPOPULATED").param("historicalDistrict","SYNTHETIC HISTORIC DISTRICT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.villages[0].id").value(north));
    }

    @Test void wildcardAndEscapeCharactersAreLiteralInEveryMatchMode() throws Exception {
        village("Synthetic literal 100%_!\\","Literal 100%_!\\","Synthetic");
        village("Synthetic similar 100XXX","Literal 100XXX","Synthetic");
        for(String mode:java.util.List.of("EXACT","PREFIX","CONTAINS")) {
            String name=mode.equals("EXACT")?"Literal 100%_!\\":mode.equals("PREFIX")?"Literal 100%_!":"100%_!\\";
            mvc.perform(get("/api/v1/villages/search").param("name",name).param("match",mode))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        }
        mvc.perform(get("/api/v1/villages/search").param("name","' OR 1=1 --"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void emptyTermListsFilteredRowsAndMarksOnlyTermDoesNotListEverything() throws Exception {
        village("Synthetic empty search","Empty search fixture","Synthetic region");
        mvc.perform(get("/api/v1/villages/search").param("name","   ").param("match","EXACT").param("governorate","Synthetic region"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/villages/search").param("name","َُِّ"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/villages/search").param("name","No such synthetic locality").param("page","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages").isEmpty()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void equalNamePaginationUsesTheIdTieBreakerWithoutMerging() throws Exception {
        long first=village("Synthetic stable tie","Stable tie","Synthetic stable");
        long second=village("Synthetic stable tie","Stable tie","Synthetic stable");
        mvc.perform(get("/api/v1/villages/search").param("name","Stable tie").param("match","EXACT").param("size","1").param("page","0"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.villages[0].id").value(first));
        mvc.perform(get("/api/v1/villages/search").param("name","Stable tie").param("match","EXACT").param("size","1").param("page","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages[0].id").value(second));
    }

    @Test void oversizedTermsInvalidModesAndOverflowingOffsetsFailBeforeQuerying() throws Exception {
        mvc.perform(get("/api/v1/villages/search").param("name","x".repeat(181))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/map").param("name","x".repeat(181))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/search").param("governorate","x".repeat(101))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/search").param("historicalDistrict","x".repeat(101))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/search").param("match","FUZZY")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/search").param("page",Integer.toString(Integer.MAX_VALUE)).param("size","50")).andExpect(status().isBadRequest());
    }

    @Test void javaAndPostgresArabicNormalizationAgree() {
        for(String text:java.util.List.of("أَريحا","إِمّ صَفَا","بَطّير","ٱختبارىة","Case %_!\\","ﺑﻴﺖ  لحم","بيت\u00a0لحم","أ\u200fريحا","ا\u0654ريحا","  multi\t space\nterm ")) {
            assertThat(jdbc.queryForObject("SELECT qaryati_search_normalize(?)",String.class,text))
                    .isEqualTo(com.group11.qaryati.village.NameSearch.normalize(text));
        }
    }

    @Test void compatibilityArabicLettersWhitespaceAndDirectionalMarksFindStoredAliases() throws Exception {
        long id=village("تجمع اصطناعي","Synthetic unicode identity","Bethlehem");
        jdbc.update("INSERT INTO village_names(village_id,name,language_code,name_kind) VALUES (?,'ﺑﻴﺖ  لحم','ar','ALTERNATIVE')",id);
        for(String term:java.util.List.of("بيت لحم","ﺑﻴﺖ\u00a0لحم","بيت\u200f لحم")) {
            mvc.perform(get("/api/v1/villages/search").param("name",term).param("match","EXACT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.villages[0].id").value(id));
        }
        mvc.perform(get("/api/v1/villages/search").param("name","\u200b\u200f")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void arabicEnglishRegionFiltersAndCaseInsensitiveTypeFiltersDisambiguate() throws Exception {
        long north=village("Synthetic region matching","Synthetic region matching","Jericho");
        village("Synthetic region matching","Synthetic region matching","Jenin");
        long source=jdbc.queryForObject("INSERT INTO sources(title) VALUES ('Synthetic region source') RETURNING id",Long.class);
        jdbc.update("INSERT INTO locality_metadata(village_id,locality_type,historical_status,historical_district,verified_on,identity_source_id) VALUES (?,'TOWN','CURRENT','Acre',CURRENT_DATE,?)",north,source);
        for(String region:java.util.List.of("أَرِيحَا","JERICHO")) {
            mvc.perform(get("/api/v1/villages/search").param("name","Synthetic region matching").param("governorate",region)
                .param("localityType"," town ").param("historicalStatus","current").param("historicalDistrict","عكا"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.villages[0].id").value(north));
        }
        mvc.perform(get("/api/v1/villages/map").param("name","Synthetic region matching").param("governorate","أريحا"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
    }

    @Test void descendingSortRetainsDeterministicTieBreaksAcrossPages() throws Exception {
        long first=village("Synthetic order tie","Zulu","Synthetic ordering");
        long second=village("Synthetic order tie","Zulu","Synthetic ordering");
        village("Synthetic order lower","Alpha","Synthetic ordering");
        for(int page=0;page<2;page++) mvc.perform(get("/api/v1/villages/search").param("governorate","Synthetic ordering")
            .param("sortBy","nameEn").param("direction","DESC").param("size","1").param("page",String.valueOf(page)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.villages[0].id").value(page==0?first:second));
        mvc.perform(get("/api/v1/villages/search").param("direction","DESC; DROP TABLE villages")).andExpect(status().isBadRequest());
    }
}
