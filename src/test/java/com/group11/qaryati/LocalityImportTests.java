package com.group11.qaryati;

import com.group11.qaryati.locality.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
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
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print=org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class LocalityImportTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired com.group11.qaryati.auth.AppUserRepository users;
    @Autowired com.group11.qaryati.auth.SessionService sessions;
    private final JsonMapper json=JsonMapper.builder().build();
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) throws Exception { QaryatiApplicationTests.database(properties); }
    private LocalityImporter importer() { return new LocalityImporter(jdbc,LocalDate.of(2026,11,2),transactions); }
    private byte[] bytes(Object object) { return json.writeValueAsBytes(object); }
    private Map<String,Object> row(String key,String ar,String en,String type,String status,String governorate) {
        var row=new LinkedHashMap<String,Object>();
        row.put("key",key);row.put("nameAr",ar);row.put("nameEn",en);row.put("localityType",type);row.put("historicalStatus",status);row.put("governorate",governorate);
        row.put("verifiedOn","2026-11-02");row.put("identitySource","fixture");row.put("classificationSource","fixture");
        row.put("externalIds",List.of(Map.of("provider","WIKIDATA","value",key,"source","fixture")));
        row.put("aliases",List.of());row.put("population",List.of());row.put("history",List.of());return row;
    }
    private Map<String,Object> row() { return row("Q999900001","اختبار خيالي","Synthetic locality","TOWN","CURRENT","Synthetic"); }
    @SafeVarargs private final byte[] dataset(Map<String,Object>... rows) {
        var localities = new ArrayList<Map<String, Object>>(rows.length);
        for (Map<String, Object> row : rows) {
            localities.add(Objects.requireNonNull(row));
        }
        return bytes(Map.of("schemaVersion",1,"title","Synthetic isolated test only","sources",List.of(Map.of("key","fixture","title","Synthetic fixture source","publisher","Test fixtures","url","https://example.test/locality-fixture","retrievedOn","2026-11-02","license","Synthetic test data")),"localities",localities));
    }
    private ImportReport apply(byte[] bytes) { return importer().run(bytes,true,LocalityImporter.sha256(bytes)); }
    private long count(String table) { return jdbc.queryForObject("SELECT count(*) FROM "+table,Long.class); }

    @Test void dryRunListsCompleteChangesAndWritesNothing() {
        var before=List.of(count("villages"),count("sources"),count("village_population"),count("locality_import_runs"));
        var report=importer().run(dataset(row()),false,null);
        assertThat(report.applied()).isFalse();assertThat(report.newLocalities()).isEqualTo(1);assertThat(report.rows().getFirst().changes()).contains("locality","metadata","external:WIKIDATA");
        assertThat(List.of(count("villages"),count("sources"),count("village_population"),count("locality_import_runs"))).isEqualTo(before);
    }
    @Test void explicitApprovalIsRequiredBeforeAnyWrite() {
        long before=count("villages");
        assertThatThrownBy(()->importer().run(dataset(row()),true,"unreviewed")).isInstanceOf(IllegalArgumentException.class);
        assertThat(count("villages")).isEqualTo(before);
    }
    @Test void candidatePreviewValidatesButCannotPublishEvenWithMatchingChecksum() {
        var draft=row();
        draft.remove("verifiedOn");
        byte[] input=dataset(draft);
        long before=count("villages");
        assertThat(importer().previewCandidates(input).newLocalities()).isEqualTo(1);
        assertThat(importer().run(input,false,null).validationErrors()).isEqualTo(1);
        assertThatThrownBy(() -> apply(input)).isInstanceOf(IllegalArgumentException.class);
        assertThat(count("villages")).isEqualTo(before);
    }

    @Test void preparedGazaAnd1948FilesPreviewWithoutPublishingAndARealDraftEntersPendingReview() throws Exception {
        Path review = Path.of("data/localities/review-2026-11-28");
        var candidateImporter=new LocalityImporter(jdbc,LocalDate.of(2026,11,28),transactions);
        long villages = count("villages");
        long importRuns = count("locality_import_runs");
        for (var entry : Map.of("gaza-candidates.json",31,"palestine-1948-candidates.json",23).entrySet()) {
            byte[] input = Files.readAllBytes(review.resolve(entry.getKey()));
            var preview = candidateImporter.previewCandidates(input);
            assertThat(preview.ready()).as(entry.getKey()).isTrue();
            assertThat(preview.newLocalities()).isEqualTo(entry.getValue());
            assertThat(candidateImporter.run(input,false,null).validationErrors()).isEqualTo(entry.getValue());
        }
        assertThat(count("villages")).isEqualTo(villages);
        assertThat(count("locality_import_runs")).isEqualTo(importRuns);
        var drafts = json.readTree(Files.readAllBytes(review.resolve("gaza-contribution-drafts.json")));
        String editor = token("EDITOR");
        var result = mvc.perform(post("/api/v1/edit-requests").header("Authorization","Bearer "+editor)
                        .contentType("application/json").content(json.writeValueAsBytes(drafts.get("Q2914814"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long request = ((Number)com.jayway.jsonpath.JsonPath.read(result,"$.id")).longValue();
        assertThat(jdbc.queryForObject("SELECT status FROM edit_requests WHERE id=?",String.class,request)).isEqualTo("PENDING");
        assertThat(count("villages")).isEqualTo(villages);
    }

    @Test void liftaCandidateResolvesAgainstStableIdentityWithoutOverwritingIt() throws Exception {
        apply(Files.readAllBytes(Path.of("data/localities/starter-2026-11-02.json")));
        long lifta = jdbc.queryForObject("SELECT village_id FROM locality_external_ids WHERE external_id='Q2599091'",Long.class);
        var candidate = Files.readAllBytes(Path.of("data/localities/review-2026-11-28/lifta-correction.json"));
        var preview = new LocalityImporter(jdbc,LocalDate.of(2026,11,28),transactions).previewCandidates(candidate);
        assertThat(preview.ready()).isTrue();
        assertThat(preview.rows().getFirst().existingId()).isEqualTo(lifta);
        assertThat(preview.rows().getFirst().changes()).contains("geographic-region");
        assertThat(jdbc.queryForObject("SELECT geographic_region FROM locality_metadata WHERE village_id=?",String.class,lifta)).isNull();
    }

    @Test void initialSeedRehearsalPreservesExistingCatalogAndIsIdempotent() throws Exception {
        apply(Files.readAllBytes(Path.of("data/localities/starter-2026-11-02.json")));
        var seed = Files.readAllBytes(Path.of("data/localities/initial-seed-2026-11-28.review.json"));
        var rehearsal = new LocalityImporter(jdbc,LocalDate.of(2026,11,28),transactions);
        var preview = rehearsal.previewCandidates(seed);
        assertThat(preview.rows().stream().filter(item -> !item.issues().isEmpty()).toList()).isEmpty();
        assertThat(preview.newLocalities()).isEqualTo(111);
        assertThat(preview.matchedLocalities()).isEqualTo(1);
        assertThat(count("villages")).isEqualTo(38);
        var release = json.readTree(seed);
        for (var item : release.get("localities")) {
            var locality = (tools.jackson.databind.node.ObjectNode)item;
            // The approval is simulated only inside this rolled-back disposable database test.
            locality.put("verifiedOn","2026-11-28");
            if (locality.get("coordinates") instanceof tools.jackson.databind.node.ObjectNode coordinates) {
                coordinates.put("verified",true);
            }
        }
        byte[] bytes = json.writeValueAsBytes(release);
        var first = rehearsal.run(bytes,true,LocalityImporter.sha256(bytes));
        assertThat(first.newLocalities()).isEqualTo(111);
        var planned = rehearsal.run(bytes,false,null);
        assertThat(planned.rows().stream().filter(item -> !item.issues().isEmpty()).toList()).isEmpty();
        var repeated = rehearsal.run(bytes,true,LocalityImporter.sha256(bytes));
        assertThat(repeated.newLocalities()).isZero();
        assertThat(repeated.skippedRecords()).isEqualTo(112);
        assertThat(count("villages")).isEqualTo(149);
        assertThat(jdbc.queryForObject("SELECT location_description FROM villages WHERE name_en='Haifa'",String.class))
                .contains("البحر المتوسط");
        mvc.perform(get("/api/v1/villages/search").param("geographicRegion","GAZA_STRIP").param("name","Gaza City"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/villages/coverage").param("geographicRegion","PALESTINE_1948"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(67));
    }

    @Test void reviewedRegionCanBeAddedToStableExistingIdentityButCannotBeOverwritten() {
        var original=row("Q999900013", "تجمع تاريخي للمراجعة", "Synthetic region evidence", "VILLAGE", "DEPOPULATED", null);
        original.put("historicalDistrict", "Acre");
        assertThat(apply(dataset(original)).newLocalities()).isEqualTo(1);
        long id=jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Synthetic region evidence'",Long.class);
        original.put("geographicRegion", "PALESTINE_1948");
        assertThat(apply(dataset(original)).matchedLocalities()).isEqualTo(1);
        assertThat(apply(dataset(original)).skippedRecords()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT geographic_region FROM locality_metadata WHERE village_id=?",String.class,id))
                .isEqualTo("PALESTINE_1948");
        original.put("geographicRegion", "WEST_BANK");
        assertThat(importer().run(dataset(original),false,null).ambiguousMatches()).isEqualTo(1);
    }
    @Test void approvedApplyAndRepeatedApplyAreIdempotent() {
        byte[] input=dataset(row());
        assertThat(apply(input).newLocalities()).isEqualTo(1);
        var before=List.of(count("villages"),count("sources"),count("village_names"),count("village_sources"),count("locality_external_ids"));
        var again=apply(input);
        assertThat(again.newLocalities()).isZero();assertThat(again.updatedRecords()).isZero();assertThat(again.skippedRecords()).isEqualTo(1);
        assertThat(List.of(count("villages"),count("sources"),count("village_names"),count("village_sources"),count("locality_external_ids"))).isEqualTo(before);
    }
    @Test void reviewedCoverageBatchPreservesRegionsAndRejectsConflictingEvidence() {
        var gaza = row("Q999900011", "مخيم اختبار", "Synthetic camp", "CAMP", "CURRENT", "North Gaza");
        gaza.put("geographicRegion", "GAZA_STRIP");
        gaza.put("externalIds", List.of(Map.of("provider", "PCBS", "value", "24559999", "source", "fixture")));
        var historical = row("Q999900012", "تجمع تاريخي تجريبي", "Synthetic historical site", "VILLAGE", "DEPOPULATED", null);
        historical.put("geographicRegion", "PALESTINE_1948");
        historical.put("historicalDistrict", "Haifa");
        byte[] batch = dataset(gaza, historical);

        assertThat(importer().run(batch, false, null).newLocalities()).isEqualTo(2);
        assertThat(apply(batch).newLocalities()).isEqualTo(2);
        assertThat(apply(batch).skippedRecords()).isEqualTo(2);
        assertThat(jdbc.queryForList("""
                SELECT m.geographic_region FROM locality_metadata m JOIN villages v ON v.id=m.village_id
                WHERE v.name_en IN ('Synthetic camp','Synthetic historical site') ORDER BY v.name_en
                """, String.class)).containsExactly("GAZA_STRIP", "PALESTINE_1948");

        gaza.put("geographicRegion", "WEST_BANK");
        assertThat(importer().run(dataset(gaza), false, null).validationErrors()).isEqualTo(1);
        historical.put("geographicRegion", "WEST_BANK");
        assertThat(importer().run(dataset(historical), false, null).ambiguousMatches()).isEqualTo(1);
    }
    @Test void rejectsDuplicateExternalIdsEvenWithDifferentNames() {
        byte[] input=dataset(row(),row("Q999900001","اختبار مختلف","Different synthetic","CITY","CURRENT","Elsewhere"));
        assertThat(importer().run(input,false,null).validationErrors()).isEqualTo(2);
        assertThatThrownBy(()->apply(input)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void arabicVariantsMatchQualifiedExistingIdentityAndKeepItsId() {
        long id=jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Deir Istiya'",Long.class);
        String hash=jdbc.queryForObject("SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id=?",String.class,id);
        var r=row("Q5252508","دَيْر إِسْتِيَا","Deir Istiya","TOWN","CURRENT","Salfit");
        var report=apply(dataset(r));assertThat(report.matchedLocalities()).isEqualTo(1);assertThat(report.newLocalities()).isZero();
        assertThat(report.rows().getFirst().existingId()).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id=?",String.class,id)).isEqualTo(hash);
    }
    @Test void sameNameInDifferentRegionsDoesNotMerge() {
        jdbc.update("INSERT INTO villages(name_ar,name_en,governorate) VALUES ('اختبار خيالي','Synthetic locality','Another region')");
        assertThat(apply(dataset(row())).newLocalities()).isEqualTo(1);
    }
    @Test void ambiguousSameRegionIdentityNeedsReviewAndApplyIsAtomic() {
        jdbc.update("INSERT INTO villages(name_ar,name_en,governorate) VALUES ('اختبار خيالي','Synthetic locality','Synthetic'),('اختبار خيالي','Synthetic locality','Synthetic')");
        byte[] input=dataset(row(),row("Q999900002","اختبار آخر","Other fixture","CITY","CURRENT","Synthetic"));
        long before=count("villages");var report=importer().run(input,false,null);
        assertThat(report.ambiguousMatches()).isEqualTo(1);
        assertThatThrownBy(()->apply(input)).isInstanceOf(IllegalArgumentException.class);
        assertThat(count("villages")).isEqualTo(before);
    }
    @Test void externalIdMatchesTransliterationAliasesButRejectsWrongIdentity() {
        byte[] first=dataset(row());apply(first);
        var r=row();r.put("nameEn","Different spelling");r.put("aliases",List.of(Map.of("name","Synthetic locality","language","en","source","fixture")));
        assertThat(apply(dataset(r)).matchedLocalities()).isEqualTo(1);
        r.put("nameAr","اسم مختلف تماما");r.put("nameEn","Entirely unrelated identity");r.put("aliases",List.of());
        assertThat(importer().run(dataset(r),false,null).ambiguousMatches()).isEqualTo(1);
    }
    @Test void contradictoryExternalIdsCannotMergeTwoRecords() {
        var a=row();var b=row("Q999900002","اختبار آخر","Other fixture","CITY","CURRENT","Synthetic");
        b.put("externalIds",List.of(Map.of("provider","WIKIDATA","value","Q999900002","source","fixture"),Map.of("provider","PCBS","value","999999","source","fixture")));
        apply(dataset(a,b));a.put("externalIds",List.of(Map.of("provider","WIKIDATA","value","Q999900001","source","fixture"),Map.of("provider","PCBS","value","999999","source","fixture")));
        assertThat(importer().run(dataset(a),false,null).ambiguousMatches()).isEqualTo(1);
    }
    @Test void invalidCoordinatesMissingYearAndInvalidSourceAreRejected() {
        var c=row();c.put("coordinates",Map.of("latitude",91,"longitude",35,"verified",true,"kind","CURRENT","source","fixture"));
        assertThat(importer().run(dataset(c),false,null).validationErrors()).isEqualTo(1);
        var p=row();p.put("population",List.of(Map.of("count",100,"type","CENSUS","source","fixture")));
        assertThat(importer().run(dataset(p),false,null).validationErrors()).isEqualTo(1);
        p.put("population",List.of(Map.of("year",2017,"type","CENSUS","source","fixture")));
        assertThat(importer().run(dataset(p),false,null).validationErrors()).isEqualTo(1);
        var s=row();s.put("identitySource","missing");
        assertThat(importer().run(dataset(s),false,null).validationErrors()).isEqualTo(1);
    }
    @Test void unverifiedCoordinatesAndMismatchedHistoricalKindAreRejected() {
        var r=row();r.put("coordinates",Map.of("latitude",31.5,"longitude",35.2,"verified",false,"kind","CURRENT","source","fixture"));
        assertThat(importer().run(dataset(r),false,null).validationErrors()).isEqualTo(1);
        r.put("coordinates",Map.of("latitude",31.5,"longitude",35.2,"verified",true,"kind","HISTORICAL","source","fixture"));
        assertThat(importer().run(dataset(r),false,null).validationErrors()).isEqualTo(1);
    }
    @Test void unsafeSourceUrlsAndUnknownInputFieldsAreRejected() {
        String input=new String(dataset(row()),java.nio.charset.StandardCharsets.UTF_8);
        assertThat(importer().run(input.replace("https://example.test/locality-fixture","javascript:alert(1)").getBytes(java.nio.charset.StandardCharsets.UTF_8),false,null).validationErrors()).isEqualTo(1);
        var r=row();r.put("unreviewedField","unexpected");
        assertThatThrownBy(()->importer().run(dataset(r),false,null)).isInstanceOf(tools.jackson.core.JacksonException.class);
    }
    @Test void conflictingPopulationAndClassificationPreserveExistingRecords() {
        var r=row();r.put("population",List.of(Map.of("count",100,"year",2017,"type","CENSUS","source","fixture")));
        apply(dataset(r));r.put("population",List.of(Map.of("count",101,"year",2017,"type","CENSUS","source","fixture")));
        assertThat(importer().run(dataset(r),false,null).ambiguousMatches()).isEqualTo(1);
        String differentSource=new String(dataset(r),java.nio.charset.StandardCharsets.UTF_8).replace("https://example.test/locality-fixture","https://example.test/other-population-source");
        assertThat(importer().run(differentSource.getBytes(java.nio.charset.StandardCharsets.UTF_8),false,null).ambiguousMatches()).isEqualTo(1);
        r.put("population",List.of());r.put("localityType","CITY");
        assertThat(importer().run(dataset(r),false,null).ambiguousMatches()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT population_count FROM village_population p JOIN locality_external_ids e ON e.village_id=p.village_id WHERE e.external_id='Q999900001'",Long.class)).isEqualTo(100);
    }
    @Test void conflictingCoordinatesDoNotOverwriteVerifiedLocation() {
        var r=row();r.put("coordinates",Map.of("latitude",31.5,"longitude",35.2,"verified",true,"kind","CURRENT","source","fixture"));
        apply(dataset(r));r.put("coordinates",Map.of("latitude",31.6,"longitude",35.2,"verified",true,"kind","CURRENT","source","fixture"));
        assertThat(importer().run(dataset(r),false,null).ambiguousMatches()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT latitude FROM villages WHERE name_en='Synthetic locality'",java.math.BigDecimal.class)).isEqualByComparingTo("31.5");
    }
    @Test void cityTownHistoricalFiltersAndPopulationProvenanceAreBackwardCompatible() throws Exception {
        var city=row("Q999900001","مدينة اختبار","Synthetic city","CITY","CURRENT","Synthetic");
        var town=row("Q999900002","بلدة اختبار","Synthetic town","TOWN","CURRENT","Synthetic");
        town.put("population",List.of(Map.of("count",100,"year",2017,"type","CENSUS","source","fixture")));
        var historic=row("Q999900003","قرية تاريخية للاختبار","Synthetic historical","VILLAGE","DEPOPULATED",null);historic.put("historicalDistrict","Synthetic district");
        apply(dataset(city,town,historic));
        mvc.perform(get("/api/v1/villages/search").param("localityType","CITY").param("governorate","Synthetic")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/villages/search").param("localityType","TOWN").param("name","بلدة")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/villages/search").param("historicalStatus","DEPOPULATED").param("historicalDistrict","Synthetic district")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.villages[0].historicalDistrict").value("Synthetic district"));
        mvc.perform(get("/api/v1/villages/search").param("name","Synthetic").param("size","1").param("page","1")).andExpect(status().isOk()).andExpect(jsonPath("$.totalPages").value(3)).andExpect(jsonPath("$.villages.length()").value(1));
        long id=jdbc.queryForObject("SELECT village_id FROM locality_external_ids WHERE external_id='Q999900002'",Long.class);
        mvc.perform(get("/api/v1/villages/"+id+"/profile")).andExpect(status().isOk()).andExpect(jsonPath("$.localityType").value("TOWN")).andExpect(jsonPath("$.population[0].observationType").value("CENSUS")).andExpect(jsonPath("$.population[0].referenceYear").value(2017)).andExpect(jsonPath("$.population[0].sourceUrl").value("https://example.test/locality-fixture")).andExpect(jsonPath("$.names[0].sourceUrl").exists()).andExpect(jsonPath("$.localitySources.classification.url").exists());
        mvc.perform(get("/api/v1/villages/search").param("localityType","invalid")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/villages/search").param("historicalStatus","invalid")).andExpect(status().isBadRequest());
    }
    @Test void realCuratedBatchPassesIsolatedImportAndRepeatWithoutTouchingAccounts() throws Exception {
        byte[] input=Files.readAllBytes(Path.of("data/localities/starter-2026-11-02.json"));
        long users=count("app_users"),sessions=count("auth_sessions"),requests=count("edit_requests"),reviews=count("edit_reviews");
        var preview=importer().run(input,false,null);
        assertThat(preview.ready()).isTrue();assertThat(preview.processed()).isEqualTo(38);assertThat(preview.newLocalities()).isEqualTo(33);assertThat(preview.matchedLocalities()).isEqualTo(5);
        assertThat(apply(input).applied()).isTrue();assertThat(count("villages")).isEqualTo(38);
        assertThat(apply(input).skippedRecords()).isEqualTo(38);
        assertThat(List.of(count("app_users"),count("auth_sessions"),count("edit_requests"),count("edit_reviews"))).isEqualTo(List.of(users,sessions,requests,reviews));
        mvc.perform(get("/api/v1/statistics/overview")).andExpect(status().isOk()).andExpect(jsonPath("$.totalVillages").value(38)).andExpect(jsonPath("$.verifiedCoordinates").value(33)).andExpect(jsonPath("$.populationRecords").value(24));
        mvc.perform(get("/api/v1/villages/map").param("localityType","CITY").param("limit","2")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(18)).andExpect(jsonPath("$.villages.length()").value(2)).andExpect(jsonPath("$.truncated").value(true));
    }
    @Test void historicalStatusIsIndependentAndNeverForcesAModernGovernorate() {
        var r=row("Q999900001","تجمع تاريخي خيالي","Synthetic historic","VILLAGE","DEPOPULATED",null);r.put("historicalDistrict","Synthetic historical region");
        assertThat(apply(dataset(r)).statuses()).containsEntry("DEPOPULATED",1L);
        assertThat(jdbc.queryForObject("SELECT governorate FROM villages WHERE name_en='Synthetic historic'",String.class)).isNull();
    }

    private String token(String role) {
        long id=jdbc.queryForObject("INSERT INTO app_users(email,display_name,password_hash,role) VALUES (?,'Locality fixture','not-a-real-hash',?) RETURNING id",Long.class,"synthetic-locality-"+role.toLowerCase()+"@example.test",role);
        return sessions.issue(users.findById(id).orElseThrow()).accessToken();
    }
    private byte[] proposal(String change,Long id,String governorate) {
        var draft=new LinkedHashMap<String,Object>();draft.put("nameAr","اسم محدث للاختبار");draft.put("nameEn","Synthetic updated historical");draft.put("governorate",governorate);
        var body=new LinkedHashMap<String,Object>();body.put("changeType",change);body.put("villageId",id);body.put("draft",draft);return bytes(body);
    }
    @Test void documentedHistoricalLocalityCanBeProposedAndReviewedWithoutInventingAGovernorate() throws Exception {
        var r=row("Q999900001","تجمع تاريخي خيالي","Synthetic historic","VILLAGE","DEPOPULATED",null);r.put("historicalDistrict","Synthetic historical region");apply(dataset(r));
        long id=jdbc.queryForObject("SELECT village_id FROM locality_external_ids WHERE external_id='Q999900001'",Long.class);
        String editor=token("EDITOR"),verifier=token("VERIFIER");
        var response=mvc.perform(post("/api/v1/edit-requests").header("Authorization","Bearer "+editor).contentType("application/json").content(proposal("UPDATE",id,null))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Number request=com.jayway.jsonpath.JsonPath.read(response,"$.id");
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization","Bearer "+verifier).contentType("application/json").content("{\"decision\":\"APPROVED\",\"comment\":\"Synthetic historical edit\",\"evidence\":{\"title\":\"Synthetic historical source\",\"url\":\"https://example.test/historical-identity\",\"note\":\"Synthetic evidence assessed by verifier\"}}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT governorate FROM villages WHERE id=?",String.class,id)).isNull();
        assertThat(jdbc.queryForObject("SELECT historical_district FROM locality_metadata WHERE village_id=?",String.class,id)).isEqualTo("Synthetic historical region");
    }
    @Test void governorateRemainsRequiredForCurrentLocalitiesAndNewProposals() throws Exception {
        String editor=token("EDITOR");
        mvc.perform(post("/api/v1/edit-requests").header("Authorization","Bearer "+editor).contentType("application/json").content(proposal("CREATE",null,null))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/edit-requests").header("Authorization","Bearer "+editor).contentType("application/json").content(proposal("UPDATE",1L," "))).andExpect(status().isBadRequest());
    }

    @Test @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void previewOfAnUnmigratedV8DatabaseDoesNotCreateTablesOrSources() throws Exception {
        String schema="locality_v8_preview_fixture";
        var ds=new org.springframework.jdbc.datasource.DriverManagerDataSource(System.getenv("QARYATI_TEST_DB_URL")+"?currentSchema="+schema,"qaryati_test","");
        try {
            org.flywaydb.core.Flyway.configure().dataSource(ds).schemas(schema).defaultSchema(schema).target("8").load().migrate();
            var isolatedJdbc=new JdbcTemplate(ds);
            var input=Files.readAllBytes(Path.of("data/localities/starter-2026-11-02.json"));
            var preview=new LocalityImporter(isolatedJdbc,LocalDate.of(2026,11,2)).run(input,false,null);
            assertThat(preview.schemaReady()).isFalse();assertThat(preview.ready()).isTrue();assertThat(preview.newLocalities()).isEqualTo(33);
            assertThat(isolatedJdbc.queryForObject("SELECT count(*) FROM villages",Integer.class)).isEqualTo(5);
            assertThat(isolatedJdbc.queryForObject("SELECT count(*) FROM sources",Integer.class)).isEqualTo(10);
            assertThat(isolatedJdbc.queryForObject("SELECT to_regclass('"+schema+".locality_metadata') IS NULL",Boolean.class)).isTrue();
        } finally { jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE"); }
    }

    @Test @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void databaseFailureRollsBackEarlierRowsSourcesAndImportAudit() {
        long villages=count("villages"),sources=count("sources"),runs=count("locality_import_runs");
        try {
            jdbc.execute("CREATE FUNCTION locality_import_failure_fixture() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.name_en='Synthetic forced database failure' THEN RAISE EXCEPTION 'Synthetic transaction rollback fixture'; END IF; RETURN NEW; END $$");
            jdbc.execute("CREATE TRIGGER locality_import_failure_fixture BEFORE INSERT ON villages FOR EACH ROW EXECUTE FUNCTION locality_import_failure_fixture()");
            var failing=row("Q999900002","اختبار فشل خيالي","Synthetic forced database failure","CITY","CURRENT","Synthetic");
            byte[] input=dataset(row(),failing);
            assertThatThrownBy(()->new LocalityImporter(jdbc,LocalDate.of(2026,11,2)).run(input,true,LocalityImporter.sha256(input))).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(List.of(count("villages"),count("sources"),count("locality_import_runs"))).isEqualTo(List.of(villages,sources,runs));
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS locality_import_failure_fixture ON villages");
            jdbc.execute("DROP FUNCTION IF EXISTS locality_import_failure_fixture()");
        }
    }

    @Test @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void realCliExplicitlyMigratesV8AndAppliesOnlyWithTheReviewedChecksum() throws Exception {
        // The shared DynamicPropertySource proves this cluster is disposable before CREATE DATABASE.
        String database="qaryati_cli_fixture_"+System.getenv("QARYATI_TEST_RUN_ID").substring(0,8);
        String url=System.getenv("QARYATI_TEST_DB_URL").replace("/qaryati_test_db","/"+database);
        jdbc.execute("CREATE DATABASE "+database);
        try {
            var ds=new org.springframework.jdbc.datasource.DriverManagerDataSource(url,"qaryati_test","");
            org.flywaydb.core.Flyway.configure().dataSource(ds).target("8").load().migrate();
            Path file=Path.of("data/localities/starter-2026-11-02.json").toAbsolutePath();
            Path report=Path.of("target/cli-upgrade-fixture-report.json").toAbsolutePath();
            var process=new ProcessBuilder("java","-cp",System.getProperty("java.class.path"),LocalityImportCli.class.getName(),
                "--file",file.toString(),"--report",report.toString(),"--apply","--migrate","--approve-sha256",LocalityImporter.sha256(Files.readAllBytes(file)));
            process.environment().put("DB_URL",url);process.environment().put("DB_USER","qaryati_test");process.environment().put("DB_PASSWORD","");
            process.redirectErrorStream(true).redirectOutput(Path.of("target/cli-upgrade-fixture.log").toFile());
            Process child=process.start();
            if(!child.waitFor(45,java.util.concurrent.TimeUnit.SECONDS)) { child.destroyForcibly();throw new AssertionError("CLI fixture timed out"); }
            assertThat(child.exitValue()).as("See target/cli-upgrade-fixture.log").isZero();
            var isolatedJdbc=new JdbcTemplate(ds);
            assertThat(isolatedJdbc.queryForObject("SELECT max(version::integer) FROM flyway_schema_history",Integer.class)).isEqualTo(9);
            assertThat(isolatedJdbc.queryForObject("SELECT count(*) FROM villages",Integer.class)).isEqualTo(38);
            assertThat(isolatedJdbc.queryForObject("SELECT count(*) FROM app_users",Integer.class)).isZero();
            assertThat(Files.readString(report)).contains("\"applied\" : true");
        } finally { jdbc.execute("DROP DATABASE "+database+" WITH (FORCE)"); }
    }
}
