package com.group11.qaryati;

import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.SessionService;
import com.jayway.jsonpath.JsonPath;
import java.util.*;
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
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Every locality, source and fact named "Synthetic" is a rolled-back fixture, not a claim about a real place. */
@SpringBootTest
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class DataQualityTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;
    private final JsonMapper json = JsonMapper.builder().build();
    private long village;
    private AppUser editor, verifier, admin;
    private String editorToken, verifierToken, adminToken, visitorToken;

    @DynamicPropertySource static void database(DynamicPropertyRegistry p) throws Exception { QaryatiApplicationTests.database(p); }

    @BeforeEach void fixture() {
        village = jdbc.queryForObject("INSERT INTO villages(name_ar,name_en,governorate) VALUES ('Synthetic quality locality','Synthetic quality locality','Synthetic') RETURNING id", Long.class);
        editor = user("EDITOR"); verifier = user("VERIFIER"); admin = user("ADMIN");
        editorToken = token(editor); verifierToken = token(verifier); adminToken = token(admin); visitorToken = token(user("VISITOR"));
    }
    private AppUser user(String role) {
        String key = "quality-" + UUID.randomUUID();
        return users.saveAndFlush(new AppUser(key + "@example.test", "Synthetic " + role, "not-a-login-password", role));
    }
    private String token(AppUser user) { return sessions.issue(user).accessToken(); }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) { return request.header("Authorization", "Bearer " + token); }
    private long source(String title, String url) {
        return jdbc.queryForObject("INSERT INTO sources(title,publisher,url,published_year) VALUES (?,'Synthetic publisher',?,2020) RETURNING id", Long.class, title, url);
    }
    private long population(long count, int year, long source) {
        return jdbc.queryForObject("INSERT INTO village_population(village_id,population_count,reference_year,source_id,observation_type) VALUES (?,?,?,?,'CENSUS') RETURNING id",
                Long.class, village, count, year, source);
    }
    private String published() {
        return jdbc.queryForObject("""
            SELECT md5(string_agg(to_jsonb(t)::text, ',' ORDER BY t.id)) FROM (
              SELECT id, population_count, reference_year, source_id FROM village_population WHERE village_id=?
              UNION ALL SELECT id, NULL, event_year, source_id FROM village_history_events WHERE village_id=?
              UNION ALL SELECT id, NULL, NULL, source_id FROM village_landmarks WHERE village_id=?) t
            """, String.class, village, village, village);
    }
    private String body(Object value) throws Exception { return json.writeValueAsString(value); }
    private String scan(String token) throws Exception {
        return mvc.perform(as(post("/api/v1/quality/conflicts/scan").param("villageId", String.valueOf(village)), token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
    private long flagFor(String type) {
        return jdbc.queryForObject("SELECT id FROM fact_conflict_flags WHERE village_id=? AND conflict_type=? AND status='OPEN'", Long.class, village, type);
    }

    @Test void onlyCurrentActiveVerifiersAndAdminsReachQualityEndpoints() throws Exception {
        for (String path : List.of("/api/v1/quality/summary", "/api/v1/quality/missing-sources", "/api/v1/quality/incomplete-localities",
                "/api/v1/quality/sources", "/api/v1/quality/conflicts", "/api/v1/quality/villages/" + village + "/versions")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(as(get(path), visitorToken)).andExpect(status().isForbidden());
            mvc.perform(as(get(path), editorToken)).andExpect(status().isForbidden());
            mvc.perform(as(get(path), verifierToken)).andExpect(status().isOk());
            mvc.perform(as(get(path), adminToken)).andExpect(status().isOk());
        }
        mvc.perform(as(post("/api/v1/quality/conflicts/scan"), editorToken)).andExpect(status().isForbidden());
        // The role in the database decides, even for a token issued before a demotion or deactivation.
        jdbc.update("UPDATE app_users SET active=false WHERE id=?", verifier.getId());
        mvc.perform(as(get("/api/v1/quality/summary"), verifierToken)).andExpect(status().is4xxClientError());
    }

    @Test void pagesAndFiltersAreValidated() throws Exception {
        for (String query : List.of("page=-1", "size=0", "size=101", "category=VILLAGE", "category=POPULATION"))
            mvc.perform(as(get("/api/v1/quality/missing-sources?" + query), verifierToken)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/quality/incomplete-localities?missing=EVERYTHING"), verifierToken)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/quality/sources?issue=BAD"), verifierToken)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/quality/conflicts?status=CLOSED"), verifierToken)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/quality/villages/" + village + "/versions?category=OTHER"), verifierToken)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/quality/villages/" + village + "/versions?recordId=1"), verifierToken)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/quality/villages/999999999/versions"), verifierToken)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/quality/sources/999999999"), verifierToken)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/quality/sources?size=1&page=0"), verifierToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1)).andExpect(jsonPath("$.content.length()").value(1)).andExpect(jsonPath("$.first").value(true));
    }

    @Test void provenanceReportNamesExactlyWhatIsMissingAndChangesNoSource() throws Exception {
        long insecure = source("Synthetic insecure source", "http://example.test/insecure");
        long untraceable = jdbc.queryForObject("INSERT INTO sources(title) VALUES ('Synthetic untraceable source') RETURNING id", Long.class);
        long complete = source("Synthetic complete source", "https://example.test/complete");
        jdbc.update("INSERT INTO source_metadata(source_id,retrieved_on,license) VALUES (?,DATE '2026-11-01','Synthetic licence')", complete);
        String before = jdbc.queryForObject("SELECT md5(string_agg(to_jsonb(s)::text, ',' ORDER BY id)) FROM sources s", String.class);
        mvc.perform(as(get("/api/v1/quality/sources/" + insecure), verifierToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.issues").value(org.hamcrest.Matchers.containsInAnyOrder("UNCLASSIFIED", "INSECURE_URL", "NO_RETRIEVAL_DATE")));
        mvc.perform(as(get("/api/v1/quality/sources/" + untraceable), verifierToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.issues").value(org.hamcrest.Matchers.containsInAnyOrder("UNCLASSIFIED", "NOT_TRACEABLE", "NO_PUBLISHER")));
        mvc.perform(as(get("/api/v1/quality/sources/" + complete), verifierToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.issues").value(org.hamcrest.Matchers.contains("UNCLASSIFIED")))
                .andExpect(jsonPath("$.retrievedOn").value("2026-11-01")).andExpect(jsonPath("$.classification").isEmpty());
        String insecureOnly = mvc.perform(as(get("/api/v1/quality/sources?issue=INSECURE_URL&size=100"), verifierToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Integer> ids = JsonPath.read(insecureOnly, "$.content[*].id");
        assertThat(ids).contains((int) insecure).doesNotContain((int) complete);
        assertThat(jdbc.queryForObject("SELECT md5(string_agg(to_jsonb(s)::text, ',' ORDER BY id)) FROM sources s", String.class)).isEqualTo(before);
    }

    @Test void classificationIsValidatedVersionedAndAudited() throws Exception {
        long source = source("Synthetic classified source", "https://example.test/classified");
        String path = "/api/v1/quality/sources/" + source + "/classification";
        var first = new LinkedHashMap<String, Object>(Map.of("sourceType", "OFFICIAL_STATISTICS", "provenanceLevel", "PRIMARY", "reason", "Synthetic census publisher"));
        mvc.perform(as(put(path), editorToken).contentType(APPLICATION_JSON).content(body(first))).andExpect(status().isForbidden());
        for (var invalid : List.of(Map.of("sourceType", "RUMOUR", "provenanceLevel", "PRIMARY", "reason", "x"),
                Map.of("sourceType", "OTHER", "provenanceLevel", "FIRST", "reason", "x"),
                Map.of("sourceType", "OTHER", "provenanceLevel", "PRIMARY", "reason", " ")))
            mvc.perform(as(put(path), verifierToken).contentType(APPLICATION_JSON).content(body(invalid))).andExpect(status().isBadRequest());
        mvc.perform(as(put("/api/v1/quality/sources/999999999/classification"), verifierToken).contentType(APPLICATION_JSON).content(body(first)))
                .andExpect(status().isNotFound());
        mvc.perform(as(put(path), verifierToken).contentType(APPLICATION_JSON).content(body(first))).andExpect(status().isOk())
                .andExpect(jsonPath("$.classification.sourceType").value("OFFICIAL_STATISTICS"))
                .andExpect(jsonPath("$.classification.version").value(0))
                .andExpect(jsonPath("$.classification.classifiedBy.id").value(verifier.getId()))
                .andExpect(jsonPath("$.issues").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("UNCLASSIFIED"))));
        var second = new LinkedHashMap<String, Object>(Map.of("sourceType", "REFERENCE_WORK", "provenanceLevel", "TERTIARY", "reason", "Synthetic reassessment"));
        // Reclassifying must name the version it replaces.
        mvc.perform(as(put(path), adminToken).contentType(APPLICATION_JSON).content(body(second))).andExpect(status().isConflict());
        second.put("expectedVersion", 5);
        mvc.perform(as(put(path), adminToken).contentType(APPLICATION_JSON).content(body(second))).andExpect(status().isConflict());
        second.put("expectedVersion", 0);
        mvc.perform(as(put(path), adminToken).contentType(APPLICATION_JSON).content(body(second))).andExpect(status().isOk())
                .andExpect(jsonPath("$.classification.version").value(1))
                .andExpect(jsonPath("$.history.length()").value(2))
                .andExpect(jsonPath("$.history[0].previousType").value("OFFICIAL_STATISTICS"))
                .andExpect(jsonPath("$.history[0].newType").value("REFERENCE_WORK"))
                .andExpect(jsonPath("$.history[0].reason").value("Synthetic reassessment"))
                .andExpect(jsonPath("$.history[1].previousType").isEmpty());
        second.put("expectedVersion", 1);
        mvc.perform(as(put(path), adminToken).contentType(APPLICATION_JSON).content(body(second))).andExpect(status().isConflict());
    }

    @Test void disagreeingFactsAreFlaggedOnceAndReviewNeverChangesThem() throws Exception {
        long census = source("Synthetic census", "https://example.test/census");
        long estimate = source("Synthetic estimate", "https://example.test/estimate");
        long first = population(1000, 1990, census), second = population(1200, 1990, estimate);
        population(1100, 2000, census);
        long history = jdbc.queryForObject("INSERT INTO village_history_events(village_id,event_year,title,source_id) VALUES (?,1900,'Synthetic founding',?) RETURNING id", Long.class, village, census);
        jdbc.update("INSERT INTO village_history_events(village_id,event_year,title,source_id) VALUES (?,1905,'synthetic  FOUNDING',?)", village, estimate);
        jdbc.update("INSERT INTO village_landmarks(village_id,name,category,source_id) VALUES (?,'Synthetic well','Water',?),(?,'Synthetic Well','Religious',?)", village, census, village, estimate);
        String facts = published();
        String result = scan(verifierToken);
        assertThat((Integer) JsonPath.read(result, "$.newFlags")).isEqualTo(3);
        long populationFlag = flagFor("POPULATION_VALUE_DISAGREEMENT");
        mvc.perform(as(get("/api/v1/quality/conflicts/" + populationFlag), verifierToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.recordIds").value(org.hamcrest.Matchers.contains((int) first, (int) second)))
                .andExpect(jsonPath("$.details.referenceYear").value(1990))
                .andExpect(jsonPath("$.details.records[1].populationCount").value(1200))
                .andExpect(jsonPath("$.status").value("OPEN"));
        assertThat(flagFor("HISTORY_DATE_DISAGREEMENT")).isPositive();
        assertThat(flagFor("LANDMARK_CATEGORY_DISAGREEMENT")).isPositive();
        // Scanning again records that it saw them, without raising duplicates.
        assertThat((Integer) JsonPath.read(scan(adminToken), "$.newFlags")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_conflict_flags WHERE village_id=?", Integer.class, village)).isEqualTo(3);
        mvc.perform(as(get("/api/v1/quality/conflicts?villageId=" + village), verifierToken)).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(as(get("/api/v1/quality/conflicts?villageId=" + village + "&category=HISTORY"), verifierToken)).andExpect(jsonPath("$.totalElements").value(1));

        String path = "/api/v1/quality/conflicts/" + populationFlag + "/review";
        mvc.perform(as(post(path), editorToken).contentType(APPLICATION_JSON).content(body(Map.of("decision", "DISMISSED", "note", "x")))).andExpect(status().isForbidden());
        mvc.perform(as(post(path), verifierToken).contentType(APPLICATION_JSON).content(body(Map.of("decision", "DISMISSED", "note", " ")))).andExpect(status().isBadRequest());
        mvc.perform(as(post(path), verifierToken).contentType(APPLICATION_JSON).content(body(Map.of("decision", "OBSOLETE", "note", "x")))).andExpect(status().isBadRequest());
        mvc.perform(as(post(path), verifierToken).contentType(APPLICATION_JSON).content(body(Map.of("decision", "DISMISSED",
                "note", "Synthetic: census and estimate legitimately differ")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED")).andExpect(jsonPath("$.reviewedBy.id").value(verifier.getId()));
        mvc.perform(as(post(path), adminToken).contentType(APPLICATION_JSON).content(body(Map.of("decision", "CORRECTION_REQUESTED", "note", "Again"))))
                .andExpect(status().isConflict());
        // A dismissed disagreement is not raised again while the values are the same.
        assertThat((Integer) JsonPath.read(scan(verifierToken), "$.newFlags")).isZero();
        mvc.perform(as(get("/api/v1/quality/conflicts?villageId=" + village), verifierToken)).andExpect(jsonPath("$.totalElements").value(2));
        assertThat(published()).isEqualTo(facts);
        assertThat(jdbc.queryForObject("SELECT event_year FROM village_history_events WHERE id=?", Integer.class, history)).isEqualTo(1900);
    }

    @Test void aChangeThatEndsTheDisagreementMakesTheFlagObsolete() throws Exception {
        long one = source("Synthetic one", "https://example.test/one"), two = source("Synthetic two", "https://example.test/two");
        population(500, 1995, one);
        long changed = population(650, 1995, two);
        scan(verifierToken);
        long flag = flagFor("POPULATION_VALUE_DISAGREEMENT");
        // Models an approved CORRECT_FACT; the flag itself never edits a record.
        jdbc.update("UPDATE village_population SET population_count=500 WHERE id=?", changed);
        assertThat((Integer) JsonPath.read(scan(verifierToken), "$.obsoleteFlags")).isEqualTo(1);
        mvc.perform(as(get("/api/v1/quality/conflicts/" + flag), verifierToken)).andExpect(jsonPath("$.status").value("OBSOLETE"))
                .andExpect(jsonPath("$.obsoleteAt").isNotEmpty());
        mvc.perform(as(get("/api/v1/quality/conflicts?villageId=" + village + "&status=ALL"), verifierToken)).andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test void approvalStillPublishesUnderExistingRulesButFlagsTheNewDisagreement() throws Exception {
        long census = source("Synthetic published census", "https://example.test/published-census");
        long existing = population(2000, 2007, census);
        var proposal = Map.of("changeType", "ADD_FACT", "villageId", village,
                "fact", Map.of("category", "POPULATION", "populationCount", 2400, "referenceYear", 2007, "observationType", "ESTIMATE", "notes", "Synthetic estimate"),
                "evidence", Map.of("title", "Synthetic estimate report", "publisher", "Synthetic fixtures", "url", "https://example.test/estimate-report",
                        "note", "Synthetic claim-specific evidence"));
        String created = mvc.perform(as(post("/api/v1/edit-requests"), editorToken).contentType(APPLICATION_JSON).content(body(proposal)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long request = ((Number) JsonPath.read(created, "$.id")).longValue();
        mvc.perform(as(get("/api/v1/quality/edit-requests/" + request + "/conflicts"), editorToken)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/quality/edit-requests/" + request + "/conflicts"), verifierToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.conflictingRecords[0].recordId").value(existing))
                .andExpect(jsonPath("$.conflictingRecords[0].values.populationCount").value(2000));
        // Previewing changes nothing, and nothing is published before a reviewer decides.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_population WHERE village_id=?", Integer.class, village)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_conflict_flags WHERE village_id=?", Integer.class, village)).isZero();
        mvc.perform(as(post("/api/v1/edit-requests/" + request + "/review"), verifierToken).contentType(APPLICATION_JSON)
                .content(body(Map.of("decision", "APPROVED", "comment", "Synthetic: estimate documented separately")))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_population WHERE village_id=?", Integer.class, village)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM fact_conflict_flags WHERE village_id=? AND conflict_type='POPULATION_VALUE_DISAGREEMENT'",
                String.class, village)).isEqualTo("OPEN");
        // A rejected proposal is never published and never creates a flag.
        var rejected = new LinkedHashMap<String, Object>(proposal);
        rejected.put("fact", Map.of("category", "POPULATION", "populationCount", 2600, "referenceYear", 2008, "observationType", "ESTIMATE", "notes", "Synthetic"));
        String other = mvc.perform(as(post("/api/v1/edit-requests"), editorToken).contentType(APPLICATION_JSON).content(body(rejected)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mvc.perform(as(post("/api/v1/edit-requests/" + JsonPath.read(other, "$.id") + "/review"), verifierToken).contentType(APPLICATION_JSON)
                .content(body(Map.of("decision", "REJECTED", "comment", "Synthetic rejection")))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_population WHERE village_id=?", Integer.class, village)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_conflict_flags WHERE village_id=?", Integer.class, village)).isEqualTo(1);
    }

    @Test void correctionRequestLinksOnlyAMatchingCorrectFact() throws Exception {
        long one = source("Synthetic link one", "https://example.test/link-one"), two = source("Synthetic link two", "https://example.test/link-two");
        long target = population(300, 1980, one);
        population(350, 1980, two);
        scan(verifierToken);
        long flag = flagFor("POPULATION_VALUE_DISAGREEMENT");
        String hash = jdbc.queryForObject("SELECT md5(to_jsonb(t)::text) FROM village_population t WHERE id=?", String.class, target);
        var correction = Map.of("changeType", "CORRECT_FACT", "villageId", village, "targetRecordId", target, "baseHash", hash,
                "fact", Map.of("category", "POPULATION", "populationCount", 320, "referenceYear", 1980, "observationType", "CENSUS", "notes", "Synthetic correction"),
                "evidence", Map.of("sourceId", one, "note", "Synthetic corrected reading"));
        String created = mvc.perform(as(post("/api/v1/edit-requests"), editorToken).contentType(APPLICATION_JSON).content(body(correction)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long request = ((Number) JsonPath.read(created, "$.id")).longValue();
        long unrelated = jdbc.queryForObject("INSERT INTO edit_requests(village_id,editor_id,change_type,proposed_data,evidence_note) VALUES (?,?,'UPDATE','{}'::jsonb,'x') RETURNING id",
                Long.class, village, editor.getId());
        String path = "/api/v1/quality/conflicts/" + flag + "/review";
        mvc.perform(as(post(path), verifierToken).contentType(APPLICATION_JSON).content(body(Map.of("decision", "CORRECTION_REQUESTED", "note", "Needs correction", "linkedRequestId", unrelated))))
                .andExpect(status().isBadRequest());
        mvc.perform(as(post(path), verifierToken).contentType(APPLICATION_JSON).content(body(Map.of("decision", "DISMISSED", "note", "x", "linkedRequestId", request))))
                .andExpect(status().isBadRequest());
        mvc.perform(as(post(path), verifierToken).contentType(APPLICATION_JSON).content(body(Map.of("decision", "CORRECTION_REQUESTED", "note", "Synthetic: census misread", "linkedRequestId", request))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CORRECTION_REQUESTED")).andExpect(jsonPath("$.linkedRequestId").value(request));
        // Still unresolved: the correction is only pending, and the published value is untouched.
        mvc.perform(as(get("/api/v1/quality/conflicts?villageId=" + village), verifierToken)).andExpect(jsonPath("$.totalElements").value(1));
        assertThat(jdbc.queryForObject("SELECT population_count FROM village_population WHERE id=?", Long.class, target)).isEqualTo(300);
        assertThat(jdbc.queryForObject("SELECT status FROM edit_requests WHERE id=?", String.class, request)).isEqualTo("PENDING");
    }

    @Test void versionHistoryShowsReviewerEvidenceTimesAndReasonsForApprovedChangesOnly() throws Exception {
        var add = Map.of("changeType", "ADD_FACT", "villageId", village,
                "fact", Map.of("category", "HISTORY", "eventYear", 1920, "title", "Synthetic school opening", "description", "Synthetic description"),
                "evidence", Map.of("title", "Synthetic history book", "publisher", "Synthetic press", "url", "https://example.test/history-book", "note", "Synthetic page 12"));
        String created = mvc.perform(as(post("/api/v1/edit-requests"), editorToken).contentType(APPLICATION_JSON).content(body(add)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long addition = ((Number) JsonPath.read(created, "$.id")).longValue();
        mvc.perform(as(post("/api/v1/edit-requests/" + addition + "/review"), verifierToken).contentType(APPLICATION_JSON)
                .content(body(Map.of("decision", "APPROVED", "comment", "Synthetic: matches the cited page")))).andExpect(status().isOk());
        long record = jdbc.queryForObject("SELECT record_id FROM contribution_publications WHERE request_id=?", Long.class, addition);
        String hash = jdbc.queryForObject("SELECT md5(to_jsonb(t)::text) FROM village_history_events t WHERE id=?", String.class, record);
        long source = jdbc.queryForObject("SELECT source_id FROM village_history_events WHERE id=?", Long.class, record);
        var fix = Map.of("changeType", "CORRECT_FACT", "villageId", village, "targetRecordId", record, "baseHash", hash,
                "fact", Map.of("category", "HISTORY", "eventYear", 1921, "title", "Synthetic school opening", "description", "Synthetic description"),
                "evidence", Map.of("sourceId", source, "note", "Synthetic page 13 gives 1921"));
        String corrected = mvc.perform(as(post("/api/v1/edit-requests"), editorToken).contentType(APPLICATION_JSON).content(body(fix)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long correction = ((Number) JsonPath.read(corrected, "$.id")).longValue();
        mvc.perform(as(post("/api/v1/edit-requests/" + correction + "/review"), adminToken).contentType(APPLICATION_JSON)
                .content(body(Map.of("decision", "APPROVED", "comment", "Synthetic: year corrected from page 13")))).andExpect(status().isOk());
        var pending = new LinkedHashMap<String, Object>(add);
        pending.put("fact", Map.of("category", "HISTORY", "eventYear", 1950, "title", "Synthetic pending event", "description", "Synthetic"));
        mvc.perform(as(post("/api/v1/edit-requests"), editorToken).contentType(APPLICATION_JSON).content(body(pending))).andExpect(status().isCreated());

        String path = "/api/v1/quality/villages/" + village + "/versions";
        mvc.perform(as(get(path), editorToken)).andExpect(status().isForbidden());
        mvc.perform(as(get(path), verifierToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].requestId").value(correction))
                .andExpect(jsonPath("$.content[0].version").value(2))
                .andExpect(jsonPath("$.content[0].reviewer.id").value(admin.getId()))
                .andExpect(jsonPath("$.content[0].contributor.id").value(editor.getId()))
                .andExpect(jsonPath("$.content[0].changeReason").value("Synthetic: year corrected from page 13"))
                .andExpect(jsonPath("$.content[0].evidence.note").value("Synthetic page 13 gives 1921"))
                .andExpect(jsonPath("$.content[0].evidence.url").value("https://example.test/history-book"))
                .andExpect(jsonPath("$.content[0].before.event_year").value(1920))
                .andExpect(jsonPath("$.content[0].after.event_year").value(1921))
                .andExpect(jsonPath("$.content[0].approvedAt").isNotEmpty())
                .andExpect(jsonPath("$.content[0].submittedAt").isNotEmpty())
                .andExpect(jsonPath("$.content[1].version").value(1))
                .andExpect(jsonPath("$.content[1].before").isEmpty())
                .andExpect(jsonPath("$.content[1].reviewer.id").value(verifier.getId()));
        mvc.perform(as(get(path + "?category=HISTORY&recordId=" + record + "&size=1"), verifierToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(1));
        mvc.perform(as(get(path + "?category=POPULATION"), verifierToken)).andExpect(jsonPath("$.totalElements").value(0));
        // The response never carries account secrets.
        String full = mvc.perform(as(get(path), adminToken)).andReturn().getResponse().getContentAsString();
        assertThat(full).doesNotContain("password", "email", "@example.test");
    }

    @Test void missingSourcesIncompleteLocalitiesAndSummaryAgree() throws Exception {
        long cited = source("Synthetic cited source", "https://example.test/cited");
        long landmark = jdbc.queryForObject("INSERT INTO village_landmarks(village_id,name,category) VALUES (?,'Synthetic unsourced landmark','Test') RETURNING id", Long.class, village);
        jdbc.update("INSERT INTO village_landmarks(village_id,name,category,source_id) VALUES (?,'Synthetic sourced landmark','Test',?)", village, cited);
        jdbc.update("UPDATE villages SET latitude=1.000001, longitude=3.000001 WHERE id=?", village);
        String missing = mvc.perform(as(get("/api/v1/quality/missing-sources?villageId=" + village + "&size=100"), verifierToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> categories = JsonPath.read(missing, "$.content[*].category");
        assertThat(categories).containsExactlyInAnyOrder("LOCALITY", "LOCATION", "LANDMARK");
        assertThat((List<Integer>) JsonPath.read(missing, "$.content[?(@.category=='LANDMARK')].recordId")).containsExactly((int) landmark);
        mvc.perform(as(get("/api/v1/quality/missing-sources?villageId=" + village + "&category=LANDMARK"), verifierToken))
                .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].label").value("Synthetic unsourced landmark"));
        jdbc.update("INSERT INTO village_sources(village_id,source_id) VALUES (?,?)", village, cited);
        mvc.perform(as(get("/api/v1/quality/missing-sources?villageId=" + village + "&category=LOCALITY"), verifierToken)).andExpect(jsonPath("$.totalElements").value(0));

        String incomplete = mvc.perform(as(get("/api/v1/quality/incomplete-localities?missing=POPULATION&size=100"), verifierToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<List<String>> fields = JsonPath.read(incomplete, "$.content[?(@.villageId==" + village + ")].missing");
        assertThat(fields.getFirst()).contains("POPULATION", "HISTORY", "LOCATION_DESCRIPTION", "NAME_ORIGIN", "LOCALITY_TYPE", "HISTORICAL_STATUS")
                .doesNotContain("COORDINATES", "NAME_EN", "REGION");

        String summary = mvc.perform(as(get("/api/v1/quality/summary"), adminToken)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long allIncomplete = ((Number) JsonPath.read(mvc.perform(as(get("/api/v1/quality/incomplete-localities"), adminToken)).andReturn().getResponse().getContentAsString(), "$.totalElements")).longValue();
        long landmarks = ((Number) JsonPath.read(mvc.perform(as(get("/api/v1/quality/missing-sources?category=LANDMARK"), adminToken)).andReturn().getResponse().getContentAsString(), "$.totalElements")).longValue();
        assertThat(((Number) JsonPath.read(summary, "$.incompleteLocalities")).longValue()).isEqualTo(allIncomplete);
        assertThat(((Number) JsonPath.read(summary, "$.recordsMissingSources.LANDMARK")).longValue()).isEqualTo(landmarks);
        assertThat(((Number) JsonPath.read(summary, "$.localities")).longValue()).isEqualTo(jdbc.queryForObject("SELECT count(*) FROM villages", Long.class));
        // The same locality is incomplete for the Admin dashboard, which uses the same definition.
        mvc.perform(as(get("/api/v1/admin/data-quality?issue=INCOMPLETE&q=Synthetic quality locality"), adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.records.content[0].id").value(village));
    }
}
