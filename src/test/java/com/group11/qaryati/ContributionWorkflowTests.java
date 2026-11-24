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
    @Autowired jakarta.persistence.EntityManager entities;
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

    @Test void newlyRegisteredCommunityMemberSubmitsWithCookieButCannotPublishReviewOrChangeRoles() throws Exception {
        String email="community-"+UUID.randomUUID()+"@example.test",password="community-test-password-2026";
        mvc.perform(post("/api/v1/auth/register").contentType(APPLICATION_JSON).content(json.writeValueAsString(
            Map.of("email",email,"password",password,"displayName","Synthetic community member","role","ADMIN"))))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("VISITOR"));
        var response=mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON).content(json.writeValueAsString(Map.of("email",email,"password",password))))
            .andExpect(status().isOk()).andReturn().getResponse();
        var cookie=response.getCookie("qaryati_session");assertThat(cookie).isNotNull();
        var proposal=body(population(456,2003));proposal.put("status","APPROVED");proposal.put("editorId",verifier.getId());
        mvc.perform(post("/api/v1/edit-requests").cookie(cookie).contentType(APPLICATION_JSON).content(json.writeValueAsString(proposal))).andExpect(status().isForbidden());
        String submitted=mvc.perform(post("/api/v1/edit-requests").cookie(cookie).header("X-Qaryati-Request","1")
            .contentType(APPLICATION_JSON).content(json.writeValueAsString(proposal))).andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING")).andReturn().getResponse().getContentAsString();
        long request=((Number)JsonPath.read(submitted,"$.id")).longValue();
        long contributor=jdbc.queryForObject("SELECT id FROM app_users WHERE email=?",Long.class,email);
        assertThat(jdbc.queryForMap("SELECT editor_id,status FROM edit_requests WHERE id=?",request)).containsEntry("editor_id",contributor).containsEntry("status","PENDING");
        assertThat(count("village_population")).isZero();
        mvc.perform(get("/api/v1/edit-requests/mine").cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(request));
        mvc.perform(get("/api/v1/edit-requests/pending").cookie(cookie)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").cookie(cookie).header("X-Qaryati-Request","1").contentType(APPLICATION_JSON)
            .content("{\"decision\":\"APPROVED\",\"comment\":\"Attempted self publication\"}")).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/admin/users/"+contributor+"/role").cookie(cookie).header("X-Qaryati-Request","1").contentType(APPLICATION_JSON)
            .content("{\"role\":\"ADMIN\"}")).andExpect(status().isForbidden());
        review(request,"APPROVED",200);
        mvc.perform(get("/api/v1/villages/"+village+"/population")).andExpect(status().isOk()).andExpect(jsonPath("$[0].populationCount").value(456));
        assertThat(jdbc.queryForObject("SELECT role FROM app_users WHERE id=?",String.class,contributor)).isEqualTo("VISITOR");
    }

    @Test void communityIdentityRequiresEvidenceAndRejectsDuplicateWithoutPublicChanges() throws Exception {
        String token=sessions.issue(user("VISITOR")).accessToken();
        for(String type:List.of("CREATE","UPDATE")) {
            var proposal=identity(type,"Synthetic community identity");proposal.remove("evidence");
            mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(token)).contentType(APPLICATION_JSON).content(json.writeValueAsString(proposal)))
                .andExpect(status().isBadRequest());
            proposal.put("evidence",citation());long request=submit(proposal,token);
            mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(token)).contentType(APPLICATION_JSON).content(json.writeValueAsString(proposal)))
                .andExpect(status().isConflict());
            review(request,"REJECTED",200);
        }
        assertThat(jdbc.queryForObject("SELECT name_ar FROM villages WHERE id=?",String.class,village)).isEqualTo("Synthetic fact locality");
        assertThat(count("contribution_publications")).isZero();
    }

    @Test void aVerifierWhoContributesCannotReviewTheirOwnRequest() throws Exception {
        long request=submit(body(population(456,2003)),verifierToken);
        review(request,"APPROVED",403);review(request,"REJECTED",403);
        assertThat(count("village_population")).isZero();
    }

    @Test void publicFactRevisionPreventsCorrectionsBasedOnAnOlderLoadedValue() throws Exception {
        long initial=submit(body(population(100,2000)));review(initial,"APPROVED",200);
        long target=jdbc.queryForObject("SELECT record_id FROM contribution_publications WHERE request_id=?",Long.class,initial);
        String read=mvc.perform(get("/api/v1/villages/"+village+"/facts/POPULATION/"+target)).andExpect(status().isOk())
            .andExpect(jsonPath("$.fact.populationCount").value(100)).andExpect(jsonPath("$.sourceId").isNumber())
            .andReturn().getResponse().getContentAsString();
        String baseline=JsonPath.read(read,"$.baseline");
        var correction=body(population(200,2000));correction.put("changeType","CORRECT_FACT");correction.put("targetRecordId",target);correction.put("baseHash",baseline);
        review(submit(correction),"APPROVED",200);
        correction.put("fact",population(300,2000));expectSubmission(correction,409);
        mvc.perform(get("/api/v1/villages/1/facts/POPULATION/"+target)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/villages/"+village+"/facts/SESSIONS/"+target)).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT population_count FROM village_population WHERE id=?",Long.class,target)).isEqualTo(200);
    }

    private Map<String,Object> identity(String type, String name) {
        var proposal=new LinkedHashMap<String,Object>();
        proposal.put("changeType",type);
        if (type.equals("UPDATE")) proposal.put("villageId",village);
        proposal.put("draft",Map.of("nameAr",name,"governorate","Synthetic"));
        proposal.put("evidence",citation());
        return proposal;
    }

    private void expectSubmission(Map<String,Object> proposal,int expected) throws Exception {
        mvc.perform(post("/api/v1/edit-requests").header("Authorization",bearer(editorToken))
            .contentType(APPLICATION_JSON).content(json.writeValueAsString(proposal))).andExpect(status().is(expected));
    }

    @Test void approvalRequiresAnAssessmentAndStoresItsTrimmedReasonAtomically() throws Exception {
        long request=submit(body(population(100,2000)));
        for(var assessment:List.of(Map.of("decision","APPROVED"),Map.of("decision","APPROVED","comment","  "))) {
            mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",bearer(verifierToken))
                .contentType(APPLICATION_JSON).content(json.writeValueAsString(assessment))).andExpect(status().isBadRequest());
        }
        assertThat(count("village_population")).isZero();
        assertThat(count("contribution_publications")).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM edit_requests WHERE id=?",String.class,request)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_reviews WHERE request_id=?",Long.class,request)).isZero();
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",bearer(verifierToken))
            .contentType(APPLICATION_JSON).content("{\"decision\":\"APPROVED\",\"comment\":\"  Source and locality checked  \"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.reviewComment").value("Source and locality checked"));
    }

    @Test void identityPendingDuplicatesAreBlockedEvenForLegacyRowsWithoutFingerprint() throws Exception {
        var proposal=identity("UPDATE","Synthetic revised identity");
        long request=submit(proposal);
        jdbc.update("UPDATE edit_requests SET submission_key=NULL,proposed_data=proposed_data || '{\"nameEn\":\"  \"}'::jsonb WHERE id=?",request);
        expectSubmission(proposal,409);
        assertThat(count("edit_requests")).isEqualTo(1);
        review(request,"REJECTED",200);
        long replacement=submit(proposal);
        assertThat(replacement).isNotEqualTo(request);
    }

    @Test void unchangedIdentityCannotCreateAMisleadingPublication() throws Exception {
        var proposal=identity("UPDATE","Synthetic fact locality");
        var draft=new LinkedHashMap<String,Object>(Map.of("nameAr","Synthetic fact locality","nameEn","Synthetic fact locality","governorate","Synthetic"));
        proposal.put("draft",draft);
        expectSubmission(proposal,409);
        assertThat(count("edit_requests")).isZero();
    }

    @Test void identicalPublishedCreationIsBlockedWithoutMergingHomonyms() throws Exception {
        var proposal=identity("CREATE","Synthetic new identity");
        long request=submit(proposal);review(request,"APPROVED",200);
        expectSubmission(proposal,409);
        var homonym=identity("CREATE","Synthetic new identity");
        homonym.put("draft",Map.of("nameAr","Synthetic new identity","governorate","Different synthetic governorate"));
        review(submit(homonym),"APPROVED",200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM villages WHERE name_ar='Synthetic new identity'",Long.class)).isEqualTo(2);
    }

    @Test void identityCoordinatesMustBeAPair() throws Exception {
        var partial=identity("UPDATE","Synthetic revised identity");
        partial.put("draft",Map.of("nameAr","Synthetic revised identity","governorate","Synthetic","latitude",31.5));
        expectSubmission(partial,400);
        assertThat(count("edit_requests")).isZero();
    }

    @Test void fractionalIdentifiersAndCountsAreRejectedWithoutRounding() throws Exception {
        var fractional=body(population(100,2000));fractional.put("villageId",new java.math.BigDecimal(village+".5"));
        expectSubmission(fractional,400);
        var fractionalCount=body(population(100,2000));
        var fact=new LinkedHashMap<>(population(100,2000));fact.put("populationCount",1.5);fractionalCount.put("fact",fact);
        expectSubmission(fractionalCount,400);
        var fractionalYear=body(population(100,2000));
        fact=new LinkedHashMap<>(population(100,2000));fact.put("referenceYear",2000.5);fractionalYear.put("fact",fact);
        expectSubmission(fractionalYear,400);
        var fractionalSource=body(population(100,2000));fractionalSource.put("evidence",Map.of("sourceId",1.5,"note","Synthetic evidence"));
        expectSubmission(fractionalSource,400);
        var fractionalTarget=body(population(100,2000));fractionalTarget.put("changeType","CORRECT_FACT");fractionalTarget.put("targetRecordId",1.5);
        expectSubmission(fractionalTarget,400);
        assertThat(count("edit_requests")).isZero();
    }

    private <T> T as(ApiPrincipal principal,Callable<T> operation) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,null,
            List.of(new SimpleGrantedAuthority("ROLE_"+principal.role()))));
        try { return operation.call(); } finally { SecurityContextHolder.clearContext(); }
    }

    @Test void serviceCannotAttributeAContributionOrDecisionToADifferentAuthenticatedUser() throws Exception {
        var authenticated=new ApiPrincipal(editor.getId(),editor.getEmail(),editor.getRole());
        AppUser another=user("EDITOR");var impersonated=new ApiPrincipal(another.getId(),another.getEmail(),another.getRole());
        var proposal=new EditDtos.SubmitRequest("ADD_FACT",village,null,null,new EditDtos.PopulationDraft(100L,2000,"CENSUS",null),null,
            new EditDtos.Evidence(null,"Synthetic citation",null,"https://example.test/identity-binding",null,"Synthetic evidence"));
        assertThatThrownBy(()->as(authenticated,()->requests.submit(proposal,impersonated)))
            .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,ex->assertThat(ex.getStatusCode().value()).isEqualTo(403));
        long request=submit(body(population(100,2000)));
        AppUser otherVerifier=user("VERIFIER");var forgedReviewer=new ApiPrincipal(otherVerifier.getId(),otherVerifier.getEmail(),otherVerifier.getRole());
        var actualReviewer=new ApiPrincipal(verifier.getId(),verifier.getEmail(),verifier.getRole());
        assertThatThrownBy(()->as(actualReviewer,()->requests.review(request,"APPROVED","Synthetic assessment",forgedReviewer)))
            .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,ex->assertThat(ex.getStatusCode().value()).isEqualTo(403));
        assertThat(count("village_population")).isZero();
    }

    @Test void serviceReadsBindOwnerAndRecheckRevokedReviewerRole() throws Exception {
        long request=submit(body(population(100,2000)));
        AppUser another=user("EDITOR");var other=new ApiPrincipal(another.getId(),another.getEmail(),another.getRole());
        var owner=new ApiPrincipal(editor.getId(),editor.getEmail(),editor.getRole());
        assertThatThrownBy(()->as(other,()->requests.detail(request,owner)))
            .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,ex->assertThat(ex.getStatusCode().value()).isEqualTo(403));
        assertThatThrownBy(()->as(other,()->requests.mine(editor.getId(),0,50)))
            .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,ex->assertThat(ex.getStatusCode().value()).isEqualTo(403));
        var stale=new ApiPrincipal(verifier.getId(),verifier.getEmail(),verifier.getRole());
        jdbc.update("UPDATE app_users SET role='VISITOR' WHERE id=?",verifier.getId());
        assertThatThrownBy(()->as(stale,()->requests.detail(request,stale)))
            .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,ex->assertThat(ex.getStatusCode().value()).isEqualTo(403));
        assertThatThrownBy(()->as(stale,()->requests.pending(0,50)))
            .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,ex->assertThat(ex.getStatusCode().value()).isEqualTo(403));
    }

    @Test void cookieAuthenticatedSubmissionAndReviewKeepCsrfAndPublicVisibilityBoundaries() throws Exception {
        var editorCookie=new jakarta.servlet.http.Cookie("qaryati_session",editorToken);
        var reviewerCookie=new jakarta.servlet.http.Cookie("qaryati_session",verifierToken);
        String response=mvc.perform(post("/api/v1/edit-requests").cookie(editorCookie).header("X-Qaryati-Request","1")
            .contentType(APPLICATION_JSON).content(json.writeValueAsString(body(population(100,2000)))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long request=((Number)JsonPath.read(response,"$.id")).longValue();
        String assessment="{\"decision\":\"APPROVED\",\"comment\":\"Synthetic source and locality verified\"}";
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").cookie(reviewerCookie)
            .contentType(APPLICATION_JSON).content(assessment)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").cookie(reviewerCookie).header("X-Qaryati-Request","1")
            .header("Origin","https://attacker.example").contentType(APPLICATION_JSON).content(assessment)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/villages/"+village+"/population")).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").cookie(reviewerCookie).header("X-Qaryati-Request","1")
            .header("Origin","http://localhost").contentType(APPLICATION_JSON).content(assessment)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/villages/"+village+"/population")).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].populationCount").value(100)).andExpect(jsonPath("$[0].sourceUrl").value(citation().get("url")));
        mvc.perform(get("/api/v1/edit-requests/"+request)).andExpect(status().isUnauthorized());
    }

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
            String section=switch((String)fact.get("category")) {
                case "HISTORY" -> "history";
                case "LANDMARK" -> "landmarks";
                default -> "names";
            };
            mvc.perform(get("/api/v1/villages/"+village+"/"+section)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
            long request=submit(body(fact));review(request,"APPROVED",200);
            mvc.perform(get("/api/v1/villages/"+village+"/"+section)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sourceUrl").value(citation().get("url")));
            long target=jdbc.queryForObject("SELECT record_id FROM contribution_publications WHERE request_id=?",Long.class,request);
            var corrected=new LinkedHashMap<>(fact);
            corrected.put(fact.get("category").equals("ALTERNATIVE_NAME")?"name":"description","Synthetic corrected account");
            var proposal=body(corrected);proposal.put("changeType","CORRECT_FACT");proposal.put("targetRecordId",target);
            long correction=submit(proposal);
            mvc.perform(get("/api/v1/edit-requests/"+correction).header("Authorization",bearer(verifierToken)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.baseline").isString()).andExpect(jsonPath("$.currentFact.id").value(target));
            review(correction,"APPROVED",200);
            // This rollback test shares an EntityManager across MockMvc calls.
            // A real subsequent HTTP read gets a fresh persistence context.
            entities.clear();
            mvc.perform(get("/api/v1/villages/"+village+"/"+section)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0]."+(section.equals("names")?"name":"description")).value("Synthetic corrected account"));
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
            .andExpect(status().isCreated());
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
    // Implemented by: AliFoq
    @Test void submittingAndApprovingAgricultureFactPublishesToVillageAgriculture() throws Exception {
        Map<String, Object> fact = Map.of(
            "category", "AGRICULTURE",
            "itemName", "Olive oil and citrus",
            "description", "Renowned for traditional cold-press olive oil and citrus groves"
        );
        long request = submit(body(fact));
        assertThat(count("village_agriculture")).isZero();
        
        review(request, "APPROVED", 200);
        assertThat(count("village_agriculture")).isEqualTo(1);
        assertThat(count("contribution_publications")).isEqualTo(1);
        
        var rows = jdbc.queryForList("SELECT item_name, description FROM village_agriculture WHERE village_id=?", village);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().get("item_name")).isEqualTo("Olive oil and citrus");
        assertThat(rows.getFirst().get("description")).isEqualTo("Renowned for traditional cold-press olive oil and citrus groves");
    }

    // Implemented by: AliFoq
    @Test void submittingAndApprovingFacilityFactPublishesToVillageFacilities() throws Exception {
        Map<String, Object> fact = Map.of(
            "category", "FACILITY",
            "facilityName", "Al-Quds Secondary School",
            "facilityType", "SCHOOL",
            "description", "Public secondary school serving the village and neighboring hamlets"
        );
        long request = submit(body(fact));
        assertThat(count("village_facilities")).isZero();
        
        review(request, "APPROVED", 200);
        assertThat(count("village_facilities")).isEqualTo(1);
        assertThat(count("contribution_publications")).isEqualTo(1);
        
        var rows = jdbc.queryForList("SELECT facility_name, facility_type FROM village_facilities WHERE village_id=?", village);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().get("facility_name")).isEqualTo("Al-Quds Secondary School");
        assertThat(rows.getFirst().get("facility_type")).isEqualTo("SCHOOL");
    }

    // Implemented by: AliFoq
    @Test void duplicateAgricultureFactIsRejectedWithConflict() throws Exception {
        Map<String, Object> fact = Map.of(
            "category", "AGRICULTURE",
            "itemName", "Grapes and Vineyards",
            "description", "Ancient stone terraces cultivated with heirloom grape vines"
        );
        long request = submit(body(fact));
        review(request, "APPROVED", 200);
        
        // Submitting duplicate with same item_name and source returns 409
        mvc.perform(post("/api/v1/edit-requests").header("Authorization", bearer(editorToken))
            .contentType(APPLICATION_JSON).content(json.writeValueAsString(body(fact))))
            .andExpect(status().isConflict());
    }

    /**
     * @author AliFoq
     */
    @Test void historicalDepopulatedLocalityCreationWorkflowEndToEnd() throws Exception {
        // 1. Prepare historical locality draft without modern governorate
        var draft = new LinkedHashMap<String, Object>();
        draft.put("nameAr", "لفتا المهجرة");
        draft.put("nameEn", "Lifta Depopulated");
        draft.put("historicalDistrict", "القدس");
        draft.put("historicalStatus", "DEPOPULATED");
        draft.put("localityType", "VILLAGE");
        draft.put("latitude", 31.795000);
        draft.put("longitude", 35.195000);
        draft.put("locationDescription", "قرية فلسطينية مهجرة في قضاء القدس");

        var proposal = new LinkedHashMap<String, Object>();
        proposal.put("changeType", "CREATE");
        proposal.put("draft", draft);
        proposal.put("evidence", citation());

        // 2. Reject proposal when governorate is missing and historicalDistrict is absent
        var invalidDraft = new LinkedHashMap<String, Object>(draft);
        invalidDraft.remove("historicalDistrict");
        var invalidProposal = new LinkedHashMap<String, Object>(proposal);
        invalidProposal.put("draft", invalidDraft);
        mvc.perform(post("/api/v1/edit-requests")
                .header("Authorization", bearer(editorToken))
                .contentType(APPLICATION_JSON)
                .content(json.writeValueAsString(invalidProposal)))
            .andExpect(status().isBadRequest());

        // 3. Submit valid historical locality creation proposal
        long requestId = submit(proposal, editorToken);
        assertThat(requestId).isPositive();

        // 4. Verify request detail returns historical fields
        mvc.perform(get("/api/v1/edit-requests/" + requestId)
                .header("Authorization", bearer(verifierToken)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.proposed.historicalDistrict").value("القدس"))
            .andExpect(jsonPath("$.proposed.historicalStatus").value("DEPOPULATED"))
            .andExpect(jsonPath("$.proposed.governorate").doesNotExist());

        // 5. Review and APPROVE the proposal
        review(requestId, "APPROVED", 200);

        // 6. Verify villages row was created with null governorate
        Long newVillageId = jdbc.queryForObject(
                "SELECT village_id FROM edit_requests WHERE id = ?", Long.class, requestId);
        assertThat(newVillageId).isNotNull();
        var villageRow = jdbc.queryForMap("SELECT * FROM villages WHERE id = ?", newVillageId);
        assertThat(villageRow.get("name_ar")).isEqualTo("لفتا المهجرة");
        assertThat(villageRow.get("governorate")).isNull();

        // 7. Verify locality_metadata was properly populated
        var metadataRow = jdbc.queryForMap("SELECT * FROM locality_metadata WHERE village_id = ?", newVillageId);
        assertThat(metadataRow.get("historical_district")).isEqualTo("القدس");
        assertThat(metadataRow.get("historical_status")).isEqualTo("DEPOPULATED");
        assertThat(metadataRow.get("locality_type")).isEqualTo("VILLAGE");
        assertThat(metadataRow.get("verified_on")).isNotNull();
        assertThat(metadataRow.get("identity_source_id")).isNotNull();

        // 8. Verify search finds the locality by historical district
        mvc.perform(get("/api/v1/villages/search").param("historicalDistrict", "القدس"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.villages[0].id").value(newVillageId))
            .andExpect(jsonPath("$.villages[0].nameAr").value("لفتا المهجرة"))
            .andExpect(jsonPath("$.villages[0].historicalDistrict").value("القدس"))
            .andExpect(jsonPath("$.villages[0].historicalStatus").value("DEPOPULATED"));
    }

    private void cleanup(long request) {
        jdbc.update("DELETE FROM edit_reviews WHERE request_id=?",request);jdbc.update("DELETE FROM edit_requests WHERE id=?",request);
        jdbc.update("DELETE FROM village_population WHERE village_id=?",village);jdbc.update("DELETE FROM villages WHERE id=?",village);
        jdbc.update("DELETE FROM sources WHERE url='https://example.test/fact-evidence'");
    }
}
