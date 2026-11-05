package com.group11.qaryati;

import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.SessionService;
import com.group11.qaryati.integration.LocalityEvidencePort;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real HTTP/security/database flow with a deterministic provider port; no live network. */
@SpringBootTest
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class ExternalEvidenceApiTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;
    @MockitoBean LocalityEvidencePort provider;
    private final JsonMapper json = JsonMapper.builder().build();

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    private String token(String name, String role) {
        return sessions.issue(users.saveAndFlush(new AppUser(name + "@example.test", "Synthetic " + name,
                "not-a-login-password", role))).accessToken();
    }
    private long locality() {
        long id = jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Deir Istiya'", Long.class);
        long source = jdbc.queryForObject("SELECT id FROM sources ORDER BY id LIMIT 1", Long.class);
        jdbc.update("INSERT INTO locality_external_ids(village_id,provider,external_id,source_id) VALUES (?,'WIKIDATA','Q5252508',?)", id, source);
        return id;
    }
    private LocalityEvidencePort.NameEvidence evidence() {
        return new LocalityEvidencePort.NameEvidence("WIKIDATA", "Q5252508", 123456,
                Instant.parse("2026-11-04T12:00:00Z"),
                new LocalityEvidencePort.EvidenceSource("Synthetic Wikidata name fixture", "Wikidata contributors",
                        "https://www.wikidata.org/w/index.php?title=Q5252508&oldid=123456",
                        LocalDate.of(2026, 11, 4), "CC0"),
                List.of(new LocalityEvidencePort.NameCandidate("Synthetic external spelling", "en", "ALIAS")));
    }

    @Test void anonymousCannotFetchEvidenceAndCommunityMemberHasNoUndocumentedIdentityFallback() throws Exception {
        mvc.perform(get("/api/v1/edit-requests/evidence/wikidata/1")).andExpect(status().isUnauthorized());
        String visitor = token("external-visitor", "VISITOR");
        mvc.perform(get("/api/v1/edit-requests/evidence/wikidata/1").header("Authorization", "Bearer " + visitor))
                .andExpect(status().isNotFound());
        verifyNoInteractions(provider);
    }
    @Test void missingLocalityOrMissingExternalIdentityDoesNotCallNetwork() throws Exception {
        String editor = token("external-missing", "EDITOR");
        mvc.perform(get("/api/v1/edit-requests/evidence/wikidata/99999999").header("Authorization", "Bearer " + editor))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/edit-requests/evidence/wikidata/1").header("Authorization", "Bearer " + editor))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/edit-requests/evidence/wikidata/0").header("Authorization", "Bearer " + editor))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(provider);
    }
    @Test void mappingIncludesReviewableSourceAndDoesNotPublishOrInsertSources() throws Exception {
        long id = locality();
        String editor = token("external-editor", "EDITOR");
        when(provider.fetchNames("Q5252508")).thenReturn(evidence());
        long names = jdbc.queryForObject("SELECT count(*) FROM village_names", Long.class);
        long sources = jdbc.queryForObject("SELECT count(*) FROM sources", Long.class);
        long requests = jdbc.queryForObject("SELECT count(*) FROM edit_requests", Long.class);
        mvc.perform(get("/api/v1/edit-requests/evidence/wikidata/" + id).header("Authorization", "Bearer " + editor))
                .andExpect(status().isOk()).andExpect(jsonPath("$.villageId").value(id))
                .andExpect(jsonPath("$.requiresHumanReview").value(true))
                .andExpect(jsonPath("$.evidence.names[0].name").value("Synthetic external spelling"))
                .andExpect(jsonPath("$.evidence.source.license").value("CC0"))
                .andExpect(jsonPath("$.suggestedEvidence.url").value(evidence().source().url()))
                .andExpect(jsonPath("$.suggestedEvidence.note").value(org.hamcrest.Matchers.containsString("123456")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_names", Long.class)).isEqualTo(names);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sources", Long.class)).isEqualTo(sources);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_requests", Long.class)).isEqualTo(requests);
        verify(provider).fetchNames("Q5252508");
    }
    @Test void upstreamFailureUsesSafeApiErrorContract() throws Exception {
        long id = locality();
        String editor = token("external-failure", "EDITOR");
        when(provider.fetchNames("Q5252508")).thenThrow(new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,
                "External evidence source timed out"));
        mvc.perform(get("/api/v1/edit-requests/evidence/wikidata/" + id).header("Authorization", "Bearer " + editor))
                .andExpect(status().isGatewayTimeout()).andExpect(jsonPath("$.status").value(504))
                .andExpect(jsonPath("$.message").value("External evidence source timed out"))
                .andExpect(jsonPath("$.time").exists()).andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test void externalCandidatePassesThroughNormalSubmissionAndHumanApprovalWithProvenance() throws Exception {
        long id = locality();
        String editor = token("external-contributor", "VISITOR");
        String verifier = token("external-verifier", "VERIFIER");
        when(provider.fetchNames("Q5252508")).thenReturn(evidence());
        String response = mvc.perform(get("/api/v1/edit-requests/evidence/wikidata/" + id)
                .header("Authorization", "Bearer " + editor)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> source = JsonPath.read(response, "$.suggestedEvidence");
        String proposal = json.writeValueAsString(Map.of("changeType", "ADD_FACT", "villageId", id,
                "fact", Map.of("category", "ALTERNATIVE_NAME", "name", "Synthetic external spelling",
                        "languageCode", "en", "nameKind", "ALTERNATIVE"), "evidence", source));
        long before = jdbc.queryForObject("SELECT count(*) FROM village_names WHERE village_id=?", Long.class, id);
        String submitted = mvc.perform(post("/api/v1/edit-requests").header("Authorization", "Bearer " + editor)
                .contentType(APPLICATION_JSON).content(proposal)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Number requestId = JsonPath.read(submitted, "$.id");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_names WHERE village_id=?", Long.class, id)).isEqualTo(before);
        mvc.perform(post("/api/v1/edit-requests/" + requestId + "/review")
                .header("Authorization", "Bearer " + verifier).contentType(APPLICATION_JSON)
                .content("{\"decision\":\"APPROVED\",\"comment\":\"Synthetic fixture source and identity checked by verifier\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/villages/" + id + "/names")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name == 'Synthetic external spelling')].sourceUrl",
                        org.hamcrest.Matchers.hasItem(evidence().source().url())));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM village_names WHERE village_id=?", Long.class, id)).isEqualTo(before + 1);
    }

    @Test void providerCannotAttachEvidenceForAnotherExternalIdentity() throws Exception {
        long id=locality();String token=token("external-wrong-identity","VISITOR");
        var expected=evidence();
        when(provider.fetchNames("Q5252508")).thenReturn(new LocalityEvidencePort.NameEvidence("WIKIDATA","Q42",expected.revision(),expected.fetchedAt(),expected.source(),expected.names()));
        mvc.perform(get("/api/v1/edit-requests/evidence/wikidata/"+id).header("Authorization","Bearer "+token))
            .andExpect(status().isBadGateway()).andExpect(jsonPath("$.message").value("External evidence source returned an unexpected identity"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_requests",Long.class)).isZero();
    }
}
