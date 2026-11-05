package com.group11.qaryati;

import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.review.EditDtos;
import com.group11.qaryati.review.EditRequestService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.*;

/** Competing transactions against committed fixtures; no production/developer database is used. */
@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class ContributionConcurrencyTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired EditRequestService requests;
    private final List<Long> userIds = new ArrayList<>();
    private Long village;
    private String marker;
    private ApiPrincipal firstEditor, secondEditor, firstVerifier, secondVerifier;

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @BeforeEach void fixture() {
        marker = "Synthetic concurrency " + UUID.randomUUID();
        village = jdbc.queryForObject("INSERT INTO villages(name_ar,name_en,governorate) VALUES (?,?,?) RETURNING id",
                Long.class, marker, marker, "Synthetic concurrency fixtures");
        firstEditor = user("EDITOR");
        secondEditor = user("EDITOR");
        firstVerifier = user("VERIFIER");
        secondVerifier = user("VERIFIER");
    }

    @AfterEach void removeOnlyOwnedFixtures() {
        SecurityContextHolder.clearContext();
        var createdVillages=new ArrayList<Long>();
        for (Long id:userIds) {
            createdVillages.addAll(jdbc.queryForList("SELECT village_id FROM edit_requests WHERE editor_id=? AND change_type='CREATE' AND village_id IS NOT NULL",Long.class,id));
            jdbc.update("DELETE FROM edit_reviews WHERE request_id IN (SELECT id FROM edit_requests WHERE editor_id=? AND change_type='CREATE')",id);
            jdbc.update("DELETE FROM edit_requests WHERE editor_id=? AND change_type='CREATE'",id);
        }
        for (Long id:createdVillages) jdbc.update("DELETE FROM villages WHERE id=?",id);
        if (village != null) {
            jdbc.update("DELETE FROM edit_reviews WHERE request_id IN (SELECT id FROM edit_requests WHERE village_id=?)", village);
            // Requests cascade their typed proposal rows and publication audit. Remove them
            // before the facts referenced by typed correction target foreign keys.
            jdbc.update("DELETE FROM edit_requests WHERE village_id=?", village);
            jdbc.update("DELETE FROM village_population WHERE village_id=?", village);
            jdbc.update("DELETE FROM village_sources WHERE village_id=?", village);
            jdbc.update("DELETE FROM villages WHERE id=?", village);
        }
        for (Long id : userIds) {
            jdbc.update("DELETE FROM auth_sessions WHERE user_id=?", id);
            jdbc.update("DELETE FROM app_users WHERE id=?", id);
        }
        if (marker != null) jdbc.update("DELETE FROM sources WHERE title=?", marker);
    }

    private ApiPrincipal user(String role) {
        String email = UUID.randomUUID() + "@concurrency.example.test";
        Long id = jdbc.queryForObject("INSERT INTO app_users(email,display_name,password_hash,role) VALUES (?,?,?,?) RETURNING id",
                Long.class, email, marker, "not-a-login-password", role);
        userIds.add(id);
        return new ApiPrincipal(id, email, role);
    }

    private EditDtos.Evidence citation(boolean print) {
        return new EditDtos.Evidence(null, marker, "Synthetic fixture publisher",
                print ? null : "https://example.test/concurrency/" + marker.substring(marker.lastIndexOf(' ') + 1),
                2000, "Synthetic claim-specific evidence for independent review");
    }

    private EditDtos.SubmitRequest add(long value, EditDtos.Evidence source) {
        return new EditDtos.SubmitRequest("ADD_FACT", village, null, null,
                new EditDtos.PopulationDraft(value, 2000, "CENSUS", "Synthetic observation"), null, source);
    }

    private EditDtos.SubmitRequest correct(long target, long value) {
        return new EditDtos.SubmitRequest("CORRECT_FACT", village, null, null,
                new EditDtos.PopulationDraft(value, 2000, "CENSUS", "Synthetic correction"), target, citation(false));
    }

    private EditDtos.SubmitRequest identity(String type) {
        return new EditDtos.SubmitRequest(type,type.equals("UPDATE")?village:null,
            new EditDtos.VillageDraft(marker+" revised",null,"Synthetic concurrency fixtures",
                new java.math.BigDecimal("31.5"),new java.math.BigDecimal("35.5"),null,null),
            null,null,null,citation(false));
    }

    private <T> T as(ApiPrincipal principal, Callable<T> operation) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + principal.role()))));
        try { return operation.call(); }
        finally { SecurityContextHolder.clearContext(); }
    }

    private long submit(EditDtos.SubmitRequest proposal, ApiPrincipal editor) throws Exception {
        return as(editor, () -> requests.submit(proposal, editor));
    }

    private Outcome submitOutcome(EditDtos.SubmitRequest proposal, ApiPrincipal editor) throws Exception {
        try { return new Outcome(201, submit(proposal, editor)); }
        catch (ResponseStatusException failure) { return new Outcome(failure.getStatusCode().value(), null); }
    }

    private Outcome review(long request, String decision, ApiPrincipal reviewer) throws Exception {
        try {
            as(reviewer, () -> requests.review(request, decision, "Synthetic independent review", reviewer));
            return new Outcome(200, request);
        } catch (ResponseStatusException failure) { return new Outcome(failure.getStatusCode().value(), request); }
    }

    private List<Outcome> race(Callable<Outcome> first, Callable<Outcome> second) throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> { start.await(10, TimeUnit.SECONDS); return first.call(); });
            var right = executor.submit(() -> { start.await(10, TimeUnit.SECONDS); return second.call(); });
            return List.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS));
        }
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE village_id=?", Long.class, village);
    }
    private long decisions() {
        return jdbc.queryForObject("SELECT count(*) FROM edit_reviews rv JOIN edit_requests r ON r.id=rv.request_id WHERE r.village_id=?",
                Long.class, village);
    }
    private long sources() { return jdbc.queryForObject("SELECT count(*) FROM sources WHERE title=?", Long.class, marker); }

    @Test void distinctEditorsCompetingToPublishSameSourceObservationYieldOnePublication() throws Exception {
        var proposal = add(100, citation(false));
        long first = submit(proposal, firstEditor);
        long second = submit(proposal, secondEditor);
        var outcomes = race(() -> review(first, "APPROVED", firstVerifier),
                () -> review(second, "APPROVED", secondVerifier));
        assertThat(outcomes).extracting(outcome -> outcome.status()).containsExactlyInAnyOrder(200, 409);
        assertThat(count("village_population")).isEqualTo(1);
        assertThat(count("contribution_publications")).isEqualTo(1);
        assertThat(decisions()).isEqualTo(1);
        assertThat(sources()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT status FROM edit_requests WHERE village_id=? ORDER BY id", String.class, village))
                .containsExactlyInAnyOrder("APPROVED", "PENDING");
    }

    @Test void simultaneousIdenticalSubmissionsByOneEditorCreateOnlyOnePendingRequest() throws Exception {
        var proposal = add(100, citation(false));
        var outcomes = race(() -> submitOutcome(proposal, firstEditor), () -> submitOutcome(proposal, firstEditor));
        assertThat(outcomes).extracting(outcome -> outcome.status()).containsExactlyInAnyOrder(201, 409);
        assertThat(count("edit_requests")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_population_proposals p JOIN edit_requests r ON r.id=p.request_id WHERE r.village_id=?",
                Long.class, village)).isEqualTo(1);
        assertThat(count("village_population")).isZero();
        assertThat(count("contribution_publications")).isZero();
        assertThat(sources()).isEqualTo(1);
    }

    @Test void concurrentCorrectionsToSameBaselineAllowOneWinnerWithoutLostUpdate() throws Exception {
        long initial = submit(add(100, citation(false)), firstEditor);
        assertThat(review(initial, "APPROVED", firstVerifier).status()).isEqualTo(200);
        long record = jdbc.queryForObject("SELECT record_id FROM contribution_publications WHERE request_id=?", Long.class, initial);
        long first = submit(correct(record, 200), firstEditor);
        long second = submit(correct(record, 300), secondEditor);
        var baselines = jdbc.queryForList("SELECT base_hash FROM edit_requests WHERE id IN (?,?)", String.class, first, second);
        assertThat(baselines).hasSize(2);
        assertThat(baselines.getFirst()).isEqualTo(baselines.getLast());
        var outcomes = race(() -> review(first, "APPROVED", firstVerifier),
                () -> review(second, "APPROVED", secondVerifier));
        assertThat(outcomes).extracting(outcome -> outcome.status()).containsExactlyInAnyOrder(200, 409);
        assertThat(count("village_population")).isEqualTo(1);
        assertThat(count("contribution_publications")).isEqualTo(2);
        assertThat(decisions()).isEqualTo(2);
        long winner = outcomes.stream().filter(result -> result.status() == 200).findFirst().orElseThrow().id();
        assertThat(jdbc.queryForObject("SELECT population_count FROM village_population WHERE id=?", Long.class, record))
                .isEqualTo(winner == first ? 200L : 300L);
        assertThat(jdbc.queryForObject("SELECT record_id FROM contribution_publications WHERE request_id=?", Long.class, winner)).isEqualTo(record);
        assertThat(jdbc.queryForObject("SELECT before_data->>'population_count' FROM contribution_publications WHERE request_id=?", String.class, winner))
                .isEqualTo("100");
    }

    @Test void exactPrintCitationIsReusedForDuplicateAndRejectedResubmission() throws Exception {
        var proposal = add(100, citation(true));
        long first = submit(proposal, firstEditor);
        assertThat(submitOutcome(proposal, firstEditor).status()).isEqualTo(409);
        assertThat(sources()).isEqualTo(1);
        assertThat(review(first, "REJECTED", firstVerifier).status()).isEqualTo(200);
        long second = submit(proposal, firstEditor);
        assertThat(second).isNotEqualTo(first);
        assertThat(sources()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT evidence_source_id FROM edit_requests WHERE village_id=?", Long.class, village))
                .hasSize(2).allMatch(source -> source.equals(jdbc.queryForObject("SELECT id FROM sources WHERE title=?", Long.class, marker)));
        assertThat(review(second, "APPROVED", firstVerifier).status()).isEqualTo(200);
        assertThat(submitOutcome(proposal, firstEditor).status()).isEqualTo(409);
        assertThat(sources()).isEqualTo(1);
        assertThat(count("village_population")).isEqualTo(1);
    }

    @Test void simultaneousIdenticalIdentityUpdatesCreateOnePendingRequest() throws Exception {
        var proposal=identity("UPDATE");
        var outcomes=race(()->submitOutcome(proposal,firstEditor),()->submitOutcome(proposal,firstEditor));
        assertThat(outcomes).extracting(outcome->outcome.status()).containsExactlyInAnyOrder(201,409);
        assertThat(count("edit_requests")).isEqualTo(1);
        assertThat(count("contribution_publications")).isZero();
        assertThat(jdbc.queryForObject("SELECT name_ar FROM villages WHERE id=?",String.class,village)).isEqualTo(marker);
    }

    @Test void simultaneousIdenticalCreationsCreateOnePendingRequest() throws Exception {
        var proposal=identity("CREATE");
        var outcomes=race(()->submitOutcome(proposal,firstEditor),()->submitOutcome(proposal,firstEditor));
        assertThat(outcomes).extracting(outcome->outcome.status()).containsExactlyInAnyOrder(201,409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_requests WHERE editor_id=? AND change_type='CREATE'",Long.class,firstEditor.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM villages WHERE name_ar=?",Long.class,marker+" revised")).isZero();
        assertThat(sources()).isEqualTo(1);
    }

    @Test void differentEditorsCompetingToCreateIdenticalVillagePublishOneIdentity() throws Exception {
        var proposal=identity("CREATE");
        long first=submit(proposal,firstEditor),second=submit(proposal,secondEditor);
        // Older pending rows also receive the publication guard; no backfill is needed.
        jdbc.update("UPDATE edit_requests SET submission_key=NULL WHERE id IN (?,?)",first,second);
        jdbc.update("UPDATE edit_requests SET proposed_data=proposed_data || '{\"latitude\":31.50000001,\"longitude\":35.5}'::jsonb WHERE id=?",second);
        var outcomes=race(()->review(first,"APPROVED",firstVerifier),()->review(second,"APPROVED",secondVerifier));
        assertThat(outcomes).extracting(outcome->outcome.status()).containsExactlyInAnyOrder(200,409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM villages WHERE name_ar=?",Long.class,marker+" revised")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM contribution_publications WHERE request_id IN (?,?)",Long.class,first,second)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM edit_reviews WHERE request_id IN (?,?)",Long.class,first,second)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT status FROM edit_requests WHERE id IN (?,?)",String.class,first,second))
            .containsExactlyInAnyOrder("APPROVED","PENDING");
    }

    private record Outcome(int status, Long id) { }
}
