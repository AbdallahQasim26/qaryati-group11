package com.group11.qaryati;

import com.group11.qaryati.village.VillageSearchRepository;
import java.util.List;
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
    @Autowired VillageSearchRepository candidates;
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

    @Test void unicodeWhitespaceActsLikeOmittedFiltersButRemovedMarksNeverMatchStoredText() throws Exception {
        long id = village("Synthetic whitespace", "\uFFFF", "Synthetic whitespace region");
        mvc.perform(get("/api/v1/villages/search")
                .param("name", "\u00a0\u2003\u202f")
                .param("governorate", "\u2003Synthetic whitespace region\u00a0")
                .param("historicalDistrict", "\u202f"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.villages[0].id").value(id));

        for (String mode : java.util.List.of("EXACT", "PREFIX", "CONTAINS")) {
            mvc.perform(get("/api/v1/villages/search")
                    .param("name", "\u200f\u064e").param("match", mode).param("page", "2"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.villages").isEmpty())
                    .andExpect(jsonPath("$.page").value(2))
                    .andExpect(jsonPath("$.size").value(6))
                    .andExpect(jsonPath("$.totalElements").value(0))
                    .andExpect(jsonPath("$.totalPages").value(0));
        }
        mvc.perform(get("/api/v1/villages/search").param("name", "\uFFFF").param("match", "EXACT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages[0].id").value(id));
    }

    @Test void candidateLimitCountsDistinctIdsAndNeverTruncatesFilteredPages() throws Exception {
        String name = "Synthetic candidate limit";
        jdbc.update("""
                INSERT INTO villages(name_ar, name_en, governorate)
                SELECT ?, ?, 'Candidate limit outside' FROM generate_series(1, 2004)
                """, name, name);
        long first = village(name, name, "Candidate limit inside");
        long second = village(name, name, "Candidate limit inside");
        jdbc.update("""
                INSERT INTO village_names(village_id, name, language_code, name_kind)
                VALUES (?, ?, 'en', 'ALTERNATIVE'), (?, ?, 'en', 'ALTERNATIVE')
                """, first, name, second, name);

        for (String mode : List.of("EXACT", "PREFIX", "CONTAINS")) {
            assertThat(candidates.findCandidateVillageIds(name, mode, 2001))
                    .hasSize(2001).doesNotHaveDuplicates();
            mvc.perform(get("/api/v1/villages/search").param("name", name).param("match", mode)
                    .param("size", "50").param("page", "40"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.villages.length()").value(6))
                    .andExpect(jsonPath("$.totalElements").value(2006));
            for (int page = 0; page < 3; page++) {
                var response = mvc.perform(get("/api/v1/villages/search").param("name", name)
                        .param("match", mode).param("governorate", "Candidate limit inside")
                        .param("size", "1").param("page", Integer.toString(page)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.totalElements").value(2))
                        .andExpect(jsonPath("$.totalPages").value(2));
                if (page < 2) {
                    response.andExpect(jsonPath("$.villages[0].id").value(page == 0 ? first : second));
                } else {
                    response.andExpect(jsonPath("$.villages").isEmpty());
                }
            }
        }
    }

    @Test void mapSearchSharesWhitespaceRulesAndKeepsFilterOptionsOnMarksOnlyInput() throws Exception {
        String governorate = "Synthetic map whitespace region";
        long id = village("Synthetic map whitespace", "\uFFFF", governorate);
        mvc.perform(get("/api/v1/villages/map")
                .param("name", "\u00a0\u2003\u202f")
                .param("governorate", "\u2003" + governorate + "\u00a0")
                .param("historicalDistrict", "\u202f"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.villages[0].id").value(id));

        mvc.perform(get("/api/v1/villages/map").param("name", "\u200f\u064e")
                .param("offset", "2").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.villages").isEmpty())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.locatedCount").value(0))
                .andExpect(jsonPath("$.offset").value(2))
                .andExpect(jsonPath("$.limit").value(1))
                .andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.governorates").value(org.hamcrest.Matchers.hasItem(governorate)));
    }

    @Test void shortSubstringMatchesLiteralWildcardsInAliasesWithOtherFilters() throws Exception {
        long id = village("Synthetic short literal", null, "Short substring inside");
        long distractor = village("Synthetic short distractor", null, "Short substring inside");
        long outside = village("Synthetic short outside", null, "Short substring outside");
        jdbc.update("""
                INSERT INTO village_names(village_id, name, language_code, name_kind)
                VALUES (?, 'Alias %_', 'en', 'ALTERNATIVE'), (?, 'Alias xy', 'en', 'ALTERNATIVE'),
                       (?, 'Another %_ alias', 'en', 'ALTERNATIVE')
                """, id, distractor, outside);
        mvc.perform(get("/api/v1/villages/search")
                .param("name", "%_").param("governorate", "Short substring inside"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.villages[0].id").value(id));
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

    @Test void aliasFanoutDoesNotInflateCountsOrDisplaceHomonymsOnAnyPage() throws Exception {
        long first=village("Synthetic paged alias", "Synthetic paged alias", "Synthetic paging");
        long second=village("Synthetic paged alias", "Synthetic paged alias", "Synthetic paging");
        village("Synthetic paged alias", "Synthetic paged alias", "Synthetic outside region");
        for (long id : java.util.List.of(first,second)) {
            for (String kind : java.util.List.of("FORMER","ALTERNATIVE","TRANSLITERATION")) {
                jdbc.update("INSERT INTO village_names(village_id,name,language_code,name_kind) VALUES (?,'Synthetic paged alias','en',?)",id,kind);
            }
        }
        var termByMode = java.util.Map.of("EXACT", java.util.List.of("Synthetic paged alias"),
                "PREFIX", java.util.List.of("Synthetic paged alias"),
                "CONTAINS", java.util.List.of("Synthetic paged alias", "paged alias"));
        for (var match : termByMode.entrySet()) {
            for (String term : match.getValue()) {
                for (int page=0;page<3;page++) {
                    var result=mvc.perform(get("/api/v1/villages/search").param("name",term)
                        .param("governorate","Synthetic paging")
                        .param("match",match.getKey()).param("size","1").param("page",String.valueOf(page)))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(page))
                        .andExpect(jsonPath("$.size").value(1)).andExpect(jsonPath("$.totalElements").value(2))
                        .andExpect(jsonPath("$.totalPages").value(2));
                    if (page<2) result.andExpect(jsonPath("$.villages.length()").value(1))
                        .andExpect(jsonPath("$.villages[0].id").value(page==0?first:second));
                    else result.andExpect(jsonPath("$.villages").isEmpty());
                }
            }
        }
        mvc.perform(get("/api/v1/villages/map").param("name","Synthetic paged alias")
            .param("governorate","Synthetic paging").param("limit","1").param("offset","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.villages[0].id").value(second)).andExpect(jsonPath("$.truncated").value(false));
    }

    @Test void everySortKeepsNullAndEqualValuesStableAcrossPagesInBothDirections() throws Exception {
        long first=village("Synthetic null ordering","Synthetic null ordering","Synthetic null ordering");
        long second=village("Synthetic null ordering","Synthetic null ordering","Synthetic null ordering");
        long missing=village("Synthetic null ordering",null,null);
        for (String field : java.util.List.of("id","nameAr","nameEn","governorate")) {
            for (String direction : java.util.List.of("ASC","DESC")) {
                java.util.List<Long> expected;
                if (field.equals("id") && direction.equals("DESC")) expected=java.util.List.of(missing,second,first);
                else if (!field.equals("nameAr") && direction.equals("DESC")) expected=java.util.List.of(missing,first,second);
                else expected=java.util.List.of(first,second,missing);
                for (int page=0;page<3;page++) {
                    mvc.perform(get("/api/v1/villages/search").param("name","Synthetic null ordering").param("match","EXACT")
                        .param("sortBy",field).param("direction",direction).param("size","1").param("page",String.valueOf(page)))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                        .andExpect(jsonPath("$.villages[0].id").value(expected.get(page)));
                }
            }
        }
    }

    @Test void missingMetadataIsUnknownAndHistoricalDistrictNeverReplacesGovernorate() throws Exception {
        long unknown=village("Synthetic metadata gap",null,null);
        long classified=village("Synthetic metadata gap",null,"Jenin");
        long source=jdbc.queryForObject("INSERT INTO sources(title) VALUES ('Synthetic metadata evidence') RETURNING id",Long.class);
        jdbc.update("INSERT INTO locality_metadata(village_id,locality_type,historical_status,historical_district,verified_on,identity_source_id) VALUES (?,'VILLAGE','CURRENT','Nablus',CURRENT_DATE,?)",classified,source);
        for (String endpoint : java.util.List.of("search","map")) {
            mvc.perform(get("/api/v1/villages/"+endpoint).param("name","Synthetic metadata gap").param("historicalStatus","UNKNOWN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages.length()").value(1))
                .andExpect(jsonPath("$.villages[0].id").value(unknown))
                .andExpect(jsonPath("$.villages[0].historicalStatus").value("UNKNOWN"));
            mvc.perform(get("/api/v1/villages/"+endpoint).param("name","Synthetic metadata gap").param("governorate","Nablus"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages").isEmpty());
            mvc.perform(get("/api/v1/villages/"+endpoint).param("name","Synthetic metadata gap")
                    .param("governorate","Jenin").param("historicalDistrict","نابلس"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages[0].id").value(classified));
        }
    }

    @Test void mapAndDirectoryNormalizeClassificationFiltersBeforeValidation() throws Exception {
        long id=village("Synthetic filter consistency","Synthetic filter consistency","Jenin");
        long source=jdbc.queryForObject("INSERT INTO sources(title) VALUES ('Synthetic filter evidence') RETURNING id",Long.class);
        jdbc.update("INSERT INTO locality_metadata(village_id,locality_type,historical_status,verified_on,identity_source_id) VALUES (?,'TOWN','CURRENT',CURRENT_DATE,?)",id,source);
        for (String endpoint : java.util.List.of("search","map")) {
            mvc.perform(get("/api/v1/villages/"+endpoint).param("name","Synthetic filter consistency")
                    .param("localityType"," town ").param("historicalStatus"," current "))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villages.length()").value(1))
                .andExpect(jsonPath("$.villages[0].id").value(id));
        }
    }

    @Test void arabicFormerNamesAndLiteralEscapesAgreeAcrossDiscoveryApis() throws Exception {
        long id=village("تجمع اختبار التسمية",null,"Synthetic alias region");
        jdbc.update("INSERT INTO village_names(village_id,name,language_code,name_kind) VALUES (?,'إِسْمٌ سابق 100%_!\\','ar','FORMER')",id);
        village("اسم سابق 100XXX",null,"Synthetic alias region");
        for (String mode : java.util.List.of("EXACT","PREFIX","CONTAINS")) {
            String term=mode.equals("EXACT")?"اسم سابق 100%_!\\":"اسم سابق 100%_!";
            mvc.perform(get("/api/v1/villages/search").param("name",term).param("match",mode))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.villages[0].id").value(id));
        }
        mvc.perform(get("/api/v1/villages/map").param("name","اسم سابق 100%_!\\"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.villages[0].id").value(id));
        mvc.perform(get("/api/v1/villages/identity-candidates").param("name","اسم سابق 100%_!\\"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.candidates.length()").value(1))
            .andExpect(jsonPath("$.candidates[0].id").value(id));
    }

    @Test void allModesReturnCompleteEmptyPageContractsForAbsentAndMarksOnlyTerms() throws Exception {
        for (String mode : java.util.List.of("EXACT","PREFIX","CONTAINS")) {
            for (String term : java.util.List.of("Synthetic impossible absent locality","َُِّ\u200f")) {
                mvc.perform(get("/api/v1/villages/search").param("name",term).param("match",mode))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.villages").isEmpty())
                    .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(6))
                    .andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.totalPages").value(0));
            }
        }
        mvc.perform(get("/api/v1/villages/identity-candidates").param("name","Synthetic impossible absent locality"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.candidates").isEmpty())
            .andExpect(jsonPath("$.hasMore").value(false)).andExpect(jsonPath("$.requiresHumanReview").value(true));
    }

    @Test void malformedNumbersAndUnsupportedFiltersReturn400AcrossDiscoveryApis() throws Exception {
        for (String endpoint : java.util.List.of("search","map")) {
            for (String field : java.util.List.of("localityType","historicalStatus")) {
                mvc.perform(get("/api/v1/villages/"+endpoint).param(field,"unsupported"))
                    .andExpect(status().isBadRequest());
            }
        }
        for (String value : java.util.List.of("-1","not-a-number","2147483648")) {
            mvc.perform(get("/api/v1/villages/search").param("page",value)).andExpect(status().isBadRequest());
            mvc.perform(get("/api/v1/villages/map").param("offset",value)).andExpect(status().isBadRequest());
        }
        for (String value : java.util.List.of("0","51","not-a-number")) {
            mvc.perform(get("/api/v1/villages/search").param("size",value)).andExpect(status().isBadRequest());
        }
        for (String value : java.util.List.of("0","1001","not-a-number")) {
            mvc.perform(get("/api/v1/villages/map").param("limit",value)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/villages/identity-candidates").param("name","x".repeat(181))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/identity-candidates").param("name","Synthetic").param("governorate","x".repeat(101)))
            .andExpect(status().isBadRequest());
    }
}
