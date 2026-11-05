package com.group11.qaryati;

import com.group11.qaryati.auth.*;
import com.group11.qaryati.review.*;
import com.jayway.jsonpath.JsonPath;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print=org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class ContributionWorkflowTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;
    @Autowired EditRequestService requests;
    private final JsonMapper json=JsonMapper.builder().build();
    private long village;
    private AppUser editor, verifier;
    private String editorToken,verifierToken;
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) throws Exception { QaryatiApplicationTests.database(p); }
    @BeforeEach void fixture() {
        village=jdbc.queryForObject("INSERT INTO villages(name_ar,name_en,governorate) VALUES ('Synthetic fact locality','Synthetic fact locality','Synthetic') RETURNING id",Long.class);
        editor=user("EDITOR");verifier=user("VERIFIER");
        editorToken=sessions.issue(editor).accessToken();verifierToken=sessions.issue(verifier).accessToken();
    }
    private AppUser user(String role) {
        String key="fact-"+UUID.randomUUID();
        return users.saveAndFlush(new AppUser(key+"@example.test",key,"not-a-login-password",role));
    }
    private Map<String,Object> citation() { return Map.of("title","Synthetic fact citation","publisher","Synthetic fixtures","url","https://example.test/fact-evidence","note","Synthetic claim-specific evidence assessed by a verifier"); }
    private Map<String,Object> population(long count,int year) { return Map.of("category","POPULATION","populationCount",count,"referenceYear",year,"observationType","CENSUS","notes","Synthetic observation"); }
    private Map<String,Object> body(Map<String,Object> fact) { return new LinkedHashMap<>(Map.of("changeType","ADD_FACT","villageId",village,"fact",fact,"evidence",citation())); }
    private String bearer(String token) { return "Bearer "+token; }
    private long submit(Map<String,Object> body) throws Exception { return submit(body,editorToken); }
    private long submit(Map<String,Object> body,String token) throws Exception {
        String result=mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(token)).contentType(APPLICATION_JSON).content(json.writeValueAsString(body)))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number)JsonPath.read(result,"$.id")).longValue();
    }
    private void review(long request,String decision,int expected) throws Exception {
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",bearer(verifierToken)).contentType(APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("decision",decision,"comment","Synthetic verifier assessment"))))
            .andExpect(status().is(expected));
    }
    private long count(String table) { return jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE village_id=?",Long.class,village); }

    @Test void editorFactRemainsPrivateUntilReviewThenPublishesExactlyOnceWithProvenance() throws Exception {
        long request=submit(body(population(123,2001)));
        assertThat(count("village_population")).isZero();
        mvc.perform(get("/api/v1/edit-requests/mine").header("Authorization",bearer(editorToken)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(request)).andExpect(jsonPath("$[0].category").value("POPULATION"));
        mvc.perform(get("/api/v1/edit-requests/pending").header("Authorization",bearer(verifierToken)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+request+")].status",org.hamcrest.Matchers.hasItem("PENDING")));
        mvc.perform(get("/api/v1/edit-requests/"+request).header("Authorization",bearer(verifierToken)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fact.populationCount").value(123))
            .andExpect(jsonPath("$.evidence.note").exists()).andExpect(jsonPath("$.conflict").value(false));
        mvc.perform(get("/api/v1/villages/"+village+"/population")).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        review(request,"APPROVED",200);
        assertThat(count("village_population")).isEqualTo(1);
        mvc.perform(get("/api/v1/villages/"+village+"/profile")).andExpect(status().isOk())
            .andExpect(jsonPath("$.population[0].populationCount").value(123))
            .andExpect(jsonPath("$.population[0].sourceUrl").value(citation().get("url")))
            .andExpect(jsonPath("$.population[0].referenceYear").value(2001));
        assertThat(jdbc.queryForMap("SELECT r.editor_id,rv.reviewer_id,p.source_id,p.after_data->>'population_count' AS value FROM edit_requests r JOIN edit_reviews rv ON rv.request_id=r.id JOIN contribution_publications p ON p.request_id=r.id WHERE r.id=?",request))
            .containsEntry("editor_id",editor.getId()).containsEntry("reviewer_id",verifier.getId()).containsEntry("value","123");
        mvc.perform(get("/api/v1/edit-requests/"+request).header("Authorization",bearer(editorToken)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.publication.after_data").exists());
        review(request,"APPROVED",409);review(request,"REJECTED",409);
        assertThat(count("village_population")).isEqualTo(1);
    }

    @Test void rejectionRetainsReasonEvidenceAndActorsWithoutPublication() throws Exception {
        long request=submit(body(population(321,2002)));
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",bearer(verifierToken)).contentType(APPLICATION_JSON).content("{\"decision\":\"REJECTED\"}"))
            .andExpect(status().isBadRequest());
        review(request,"REJECTED",200);
        assertThat(count("village_population")).isZero();assertThat(count("contribution_publications")).isZero();
        mvc.perform(get("/api/v1/edit-requests/"+request).header("Authorization",bearer(editorToken)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.request.status").value("REJECTED"))
            .andExpect(jsonPath("$.request.reviewComment").value("Synthetic verifier assessment"))
            .andExpect(jsonPath("$.request.reviewerId").value(verifier.getId())).andExpect(jsonPath("$.evidence.url").exists());
        review(request,"APPROVED",409);
    }

    @Test void historyLandmarkAndAliasHaveTypedStorageAndCanBeCorrectedWithoutReplacingIdentity() throws Exception {
        var facts=List.of(
            Map.<String,Object>of("category","HISTORY","eventYear",1900,"title","Synthetic event","description","Synthetic first account"),
            Map.<String,Object>of("category","LANDMARK","name","Synthetic landmark","landmarkCategory","CULTURAL","description","Synthetic first account"),
            Map.<String,Object>of("category","ALTERNATIVE_NAME","name","Synthetic alias","languageCode","en","nameKind","ALTERNATIVE"));
        for(var fact:facts) {
            long request=submit(body(fact));review(request,"APPROVED",200);
            long target=jdbc.queryForObject("SELECT record_id FROM contribution_publications WHERE request_id=?",Long.class,request);
            var corrected=new LinkedHashMap<>(fact);
            corrected.put(fact.get("category").equals("ALTERNATIVE_NAME")?"name":"description","Synthetic corrected account");
            var proposal=body(corrected);proposal.put("changeType","CORRECT_FACT");proposal.put("targetRecordId",target);
            long correction=submit(proposal);
            mvc.perform(get("/api/v1/edit-requests/"+correction).header("Authorization",bearer(verifierToken)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.baseline").isString()).andExpect(jsonPath("$.currentFact.id").value(target));
            review(correction,"APPROVED",200);
            assertThat(jdbc.queryForObject("SELECT record_id FROM contribution_publications WHERE request_id=?",Long.class,correction)).isEqualTo(target);
            assertThat(jdbc.queryForObject("SELECT before_data IS NOT NULL AND after_data<>before_data FROM contribution_publications WHERE request_id=?",Boolean.class,correction)).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT name_ar FROM villages WHERE id=?",String.class,village)).isEqualTo("Synthetic fact locality");
        assertThat(count("village_history_events")).isEqualTo(1);assertThat(count("village_landmarks")).isEqualTo(1);assertThat(count("village_names")).isEqualTo(1);
    }

    @Test void duplicatePendingPublishedAndSourceYearConflictsAreDistinctFromHistoricalObservations() throws Exception {
        var proposal=body(population(123,2001));long request=submit(proposal);
        mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(editorToken)).contentType(APPLICATION_JSON).content(json.writeValueAsString(proposal)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("An identical contribution is already pending"));
        review(request,"APPROVED",200);
        for(var fact:List.of(population(123,2001),population(124,2001))) {
            mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(editorToken)).contentType(APPLICATION_JSON).content(json.writeValueAsString(body(fact))))
                .andExpect(status().isConflict());
        }
        long historical=submit(body(population(50,1900)));review(historical,"APPROVED",200);
        assertThat(count("village_population")).isEqualTo(2);
        var otherSource=body(population(125,2001));otherSource.put("evidence",Map.of("title","Synthetic other source","url","https://example.test/other-evidence","note","Different evidence for same reference year"));
        review(submit(otherSource),"APPROVED",200);
        assertThat(count("village_population")).isEqualTo(3);
    }

    @Test void validationRejectsMissingEvidenceInvalidSourceMalformedCategoryAndUnknownLocality() throws Exception {
        var missing=body(population(1,2000));missing.remove("evidence");
        var badUrl=body(population(1,2000));badUrl.put("evidence",Map.of("title","Synthetic","url","file:///secret","note","Claim evidence"));
        var invalidCount=body(population(-1,2000));
        var badYear=body(population(1,1700));
        var badCategory=body(Map.of("category","PASSWORD","value","invalid"));
        var mixed=body(population(1,2000));mixed.put("draft",Map.of("nameAr","Synthetic","governorate","Synthetic"));
        var noId=body(population(1,2000));noId.remove("villageId");
        for(var proposal:List.of(missing,badUrl,invalidCount,badYear,badCategory,mixed,noId)) {
            mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(editorToken)).contentType(APPLICATION_JSON).content(json.writeValueAsString(proposal)))
                .andExpect(status().isBadRequest());
        }
        var noVillage=body(population(1,2000));noVillage.put("villageId",999999999);
        var noSource=body(population(1,2000));noSource.put("evidence",Map.of("sourceId",999999999,"note","Synthetic"));
        for(var proposal:List.of(noVillage,noSource)) mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(editorToken)).contentType(APPLICATION_JSON).content(json.writeValueAsString(proposal)))
            .andExpect(status().isNotFound());
        assertThat(count("village_population")).isZero();assertThat(count("edit_requests")).isZero();
    }

    @Test void permissionsPreventUnauthorizedContributionReviewAndCrossEditorDisclosure() throws Exception {
        String body=json.writeValueAsString(body(population(1,2000)));
        mvc.perform(post("/api/v1/edit-requests").contentType(APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.time").exists()).andExpect(jsonPath("$.status").value(401)).andExpect(jsonPath("$.message").value("Authentication required"));
        for(String role:List.of("VISITOR","VERIFIER")) mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(sessions.issue(user(role)).accessToken())).contentType(APPLICATION_JSON).content(body))
            .andExpect(status().isForbidden());
        long request=submit(body(population(1,2000)));
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",bearer(editorToken)).contentType(APPLICATION_JSON).content("{\"decision\":\"APPROVED\"}"))
            .andExpect(status().isForbidden());
        String another=sessions.issue(user("EDITOR")).accessToken();
        mvc.perform(get("/api/v1/edit-requests/"+request).header("Authorization",bearer(another))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/edit-requests/mine").header("Authorization",bearer(another))).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/v1/edit-requests/pending").header("Authorization",bearer(editorToken))).andExpect(status().isForbidden());
        assertThat(count("village_population")).isZero();
    }

    @Test void evenAnAdminCannotApproveTheirOwnFact() throws Exception {
        String admin=sessions.issue(user("ADMIN")).accessToken();long request=submit(body(population(1,2000)),admin);
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",bearer(admin)).contentType(APPLICATION_JSON).content("{\"decision\":\"APPROVED\"}"))
            .andExpect(status().isForbidden());
        assertThat(count("village_population")).isZero();
    }

    @Test void staleCorrectionIsVisibleAndCannotOverwriteNewerPublishedFact() throws Exception {
        long first=submit(body(population(1,2000)));review(first,"APPROVED",200);
        long target=jdbc.queryForObject("SELECT record_id FROM contribution_publications WHERE request_id=?",Long.class,first);
        var correction=body(population(2,2000));correction.put("changeType","CORRECT_FACT");correction.put("targetRecordId",target);
        long request=submit(correction);
        jdbc.update("UPDATE village_population SET notes='Synthetic newer publication' WHERE id=?",target);
        mvc.perform(get("/api/v1/edit-requests/"+request).header("Authorization",bearer(verifierToken))).andExpect(status().isOk()).andExpect(jsonPath("$.conflict").value(true));
        review(request,"APPROVED",409);
        assertThat(jdbc.queryForObject("SELECT population_count FROM village_population WHERE id=?",Long.class,target)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM edit_requests WHERE id=?",String.class,request)).isEqualTo("PENDING");
    }

    @Test void correctionMustTargetFactInExactVillageAndCannotChangeCanonicalName() throws Exception {
        long target=jdbc.queryForObject("SELECT id FROM village_population WHERE village_id<>? LIMIT 1",Long.class,village);
        var proposal=body(population(2,2000));proposal.put("changeType","CORRECT_FACT");proposal.put("targetRecordId",target);
        mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(editorToken)).contentType(APPLICATION_JSON).content(json.writeValueAsString(proposal))).andExpect(status().isNotFound());
        long name=jdbc.queryForObject("INSERT INTO village_names(village_id,name,language_code,name_kind) VALUES (?,'Synthetic fact locality','ar','CURRENT') RETURNING id",Long.class,village);
        var canonical=body(Map.of("category","ALTERNATIVE_NAME","name","Synthetic new identity","languageCode","ar","nameKind","FORMER"));canonical.put("changeType","CORRECT_FACT");canonical.put("targetRecordId",name);
        mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(editorToken)).contentType(APPLICATION_JSON).content(json.writeValueAsString(canonical))).andExpect(status().isBadRequest());
    }

    @Test void legacyVillageProposalCannotPublishUntilReviewerSuppliesTraceableEvidence() throws Exception {
        var legacy=Map.<String,Object>of("changeType","UPDATE","villageId",village,"draft",Map.of("nameAr","Synthetic renamed identity","governorate","Synthetic"));
        long request=submit(legacy);review(request,"APPROVED",400);
        assertThat(jdbc.queryForObject("SELECT name_ar FROM villages WHERE id=?",String.class,village)).isEqualTo("Synthetic fact locality");
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",bearer(verifierToken)).contentType(APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("decision","APPROVED","comment","Identity source checked","evidence",citation())))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT id FROM villages WHERE name_ar='Synthetic renamed identity'",Long.class)).isEqualTo(village);
        mvc.perform(get("/api/v1/villages/"+village+"/names")).andExpect(status().isOk()).andExpect(jsonPath("$[0].sourceUrl").value(citation().get("url")));
    }

    @Test void unrelatedIdentityEditPreservesCanonicalNameRowAndItsOriginalSource() throws Exception {
        long source=jdbc.queryForObject("INSERT INTO sources(title,url) VALUES ('Synthetic original name source','https://example.test/original-name') RETURNING id",Long.class);
        long name=jdbc.queryForObject("INSERT INTO village_names(village_id,name,language_code,name_kind,source_id) VALUES (?,'Synthetic fact locality','ar','CURRENT',?) RETURNING id",Long.class,village,source);
        var proposal=Map.<String,Object>of("changeType","UPDATE","villageId",village,"draft",Map.of("nameAr","Synthetic fact locality","governorate","Synthetic","locationDescription","Synthetic changed description"),"evidence",citation());
        review(submit(proposal),"APPROVED",200);
        assertThat(jdbc.queryForMap("SELECT id,source_id FROM village_names WHERE village_id=? AND name_kind='CURRENT'",village))
            .containsEntry("id",name).containsEntry("source_id",source);
    }

    @Test void futureCensusAndHistoricalEventAreRefusedButExplicitProjectionIsSupported() throws Exception {
        int future=java.time.Year.now(java.time.ZoneOffset.UTC).getValue()+1;
        for(var fact:List.of(population(123,future),Map.<String,Object>of("category","HISTORY","title","Synthetic future event","description","Not a historical observation","eventYear",future)))
            mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(editorToken)).contentType(APPLICATION_JSON).content(json.writeValueAsString(body(fact))))
                .andExpect(status().isBadRequest());
        var projection=new LinkedHashMap<>(population(123,future));projection.put("observationType","PROJECTION");
        review(submit(body(projection)),"APPROVED",200);
        mvc.perform(get("/api/v1/villages/"+village+"/population")).andExpect(status().isOk()).andExpect(jsonPath("$[0].observationType").value("PROJECTION"));
    }

    @Test void sameNameLocalitiesStaySeparateAndAliasNeverReplacesCanonicalIdentity() throws Exception {
        long homonym=jdbc.queryForObject("INSERT INTO villages(name_ar,name_en,governorate) SELECT name_ar,name_en,'Different synthetic governorate' FROM villages WHERE id=? RETURNING id",Long.class,village);
        long request=submit(body(Map.of("category","ALTERNATIVE_NAME","name","Synthetic former name","languageCode","en","nameKind","FORMER")));review(request,"APPROVED",200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM villages WHERE name_ar='Synthetic fact locality'",Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_names WHERE village_id=?",Long.class,homonym)).isZero();
        assertThat(jdbc.queryForObject("SELECT name_ar FROM villages WHERE id=?",String.class,village)).isEqualTo("Synthetic fact locality");
    }

    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void concurrentApprovalsOfSameFactRequestPublishOnlyOnce() throws Exception { race("APPROVED","APPROVED"); }
    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void approvalRejectionRaceHasOneDecisionAndConsistentPublication() throws Exception { race("APPROVED","REJECTED"); }
    private void race(String first,String second) throws Exception {
        long request=submit(body(population(1,2000)));AppUser other=user("VERIFIER");var barrier=new CyclicBarrier(2);
        try {
            try(var pool=Executors.newFixedThreadPool(2)) {
                var a=pool.submit(()->concurrentReview(request,first,verifier,barrier));var b=pool.submit(()->concurrentReview(request,second,other,barrier));
                assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
            }
            String status=jdbc.queryForObject("SELECT status FROM edit_requests WHERE id=?",String.class,request);
            assertThat(count("village_population")).isEqualTo(status.equals("APPROVED")?1:0);
            assertThat(count("contribution_publications")).isEqualTo(status.equals("APPROVED")?1:0);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_reviews WHERE request_id=?",Long.class,request)).isEqualTo(1);
        } finally { cleanup(request); }
    }
    private int concurrentReview(long request,String decision,AppUser reviewer,CyclicBarrier barrier) throws Exception {
        var principal=new ApiPrincipal(reviewer.getId(),reviewer.getEmail(),reviewer.getRole());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,null,List.of(new SimpleGrantedAuthority("ROLE_"+reviewer.getRole()))));
        try { barrier.await(10,TimeUnit.SECONDS);requests.review(request,decision,"Synthetic concurrent assessment",principal);return 200; }
        catch(org.springframework.web.server.ResponseStatusException ex) { return ex.getStatusCode().value(); }
        finally { SecurityContextHolder.clearContext(); }
    }

    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void failedFinalReviewWriteRollsBackFactSourceLinkPublicationAndStatus() throws Exception {
        long request=submit(body(population(1,2000)));
        jdbc.update("INSERT INTO edit_reviews(request_id,reviewer_id,decision) VALUES (?,?,'REJECTED')",request,verifier.getId());
        var principal=new ApiPrincipal(verifier.getId(),verifier.getEmail(),"VERIFIER");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,null,List.of(new SimpleGrantedAuthority("ROLE_VERIFIER"))));
        try {
            assertThatThrownBy(()->requests.review(request,"APPROVED","Synthetic failure",principal)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(count("village_population")).isZero();assertThat(count("village_sources")).isZero();assertThat(count("contribution_publications")).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM edit_requests WHERE id=?",String.class,request)).isEqualTo("PENDING");
        } finally { SecurityContextHolder.clearContext();cleanup(request); }
    }
    private void cleanup(long request) {
        jdbc.update("DELETE FROM edit_reviews WHERE request_id=?",request);jdbc.update("DELETE FROM edit_requests WHERE id=?",request);
        jdbc.update("DELETE FROM village_population WHERE village_id=?",village);jdbc.update("DELETE FROM villages WHERE id=?",village);
        jdbc.update("DELETE FROM sources WHERE url='https://example.test/fact-evidence'");
    }
}
