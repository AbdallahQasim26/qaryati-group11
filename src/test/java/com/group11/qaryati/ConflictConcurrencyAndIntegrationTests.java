package com.group11.qaryati;

import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.integration.CachingLocalityEvidencePort;
import com.group11.qaryati.integration.LocalityEvidencePort;
import com.group11.qaryati.review.EditDtos;
import com.group11.qaryati.review.EditRequestService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class ConflictConcurrencyAndIntegrationTests {

    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired EditRequestService edits;

    private final List<Long> createdVillages = new ArrayList<>();
    private final List<Long> createdUsers = new ArrayList<>();
    private String sourceTitle;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @AfterEach
    void cleanupOwnedFixtures() {
        SecurityContextHolder.clearContext();
        for (Long villageId : createdVillages) {
            jdbc.update("DELETE FROM fact_conflict_flags WHERE village_id=?", villageId);
            jdbc.update("DELETE FROM edit_reviews WHERE request_id IN (SELECT id FROM edit_requests WHERE village_id=?)", villageId);
            jdbc.update("DELETE FROM edit_requests WHERE village_id=?", villageId);
            jdbc.update("DELETE FROM village_population WHERE village_id=?", villageId);
            jdbc.update("DELETE FROM village_sources WHERE village_id=?", villageId);
            jdbc.update("DELETE FROM villages WHERE id=?", villageId);
        }
        for (Long userId : createdUsers) {
            jdbc.update("DELETE FROM auth_sessions WHERE user_id=?", userId);
            jdbc.update("DELETE FROM app_users WHERE id=?", userId);
        }
        if (sourceTitle != null) {
            jdbc.update("DELETE FROM sources WHERE title=?", sourceTitle);
        }
    }

    private static void as(AppUser user) {
        var auth = new UsernamePasswordAuthenticationToken(
                new ApiPrincipal(user.getId(), user.getEmail(), user.getRole()),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    void concurrentApprovalsAcrossDistinctVillagesDoNotBlockOnGlobalConflictLock() throws Exception {
        String tag = Long.toHexString(System.nanoTime());
        long villageA = jdbc.queryForObject(
                "INSERT INTO villages(name_ar, name_en, governorate) VALUES (?, ?, 'Jenin') RETURNING id",
                Long.class, "قرية التوازي أ " + tag, "Concurrent Village A " + tag);
        long villageB = jdbc.queryForObject(
                "INSERT INTO villages(name_ar, name_en, governorate) VALUES (?, ?, 'Hebron') RETURNING id",
                Long.class, "قرية التوازي ب " + tag, "Concurrent Village B " + tag);
        createdVillages.add(villageA);
        createdVillages.add(villageB);

        AppUser editor = users.saveAndFlush(new AppUser("par-editor-" + tag + "@example.test",
                "Parallel Editor", passwords.encode("correct-horse-battery"), "EDITOR"));
        AppUser reviewer = users.saveAndFlush(new AppUser("par-rev-" + tag + "@example.test",
                "Parallel Reviewer", passwords.encode("correct-horse-battery"), "VERIFIER"));
        createdUsers.add(editor.getId());
        createdUsers.add(reviewer.getId());

        sourceTitle = "Parallel Source " + tag;
        long reqA;
        long reqB;
        as(editor);
        try {
            var ev = new EditDtos.Evidence(null, sourceTitle, "Archive", null, 2020, "Note " + tag);
            reqA = edits.submit(new EditDtos.SubmitRequest("ADD_FACT", villageA, null, null,
                    new EditDtos.PopulationDraft(1200L, 2017, "CENSUS", "A"), null, ev),
                    new ApiPrincipal(editor.getId(), editor.getEmail(), editor.getRole()));
            reqB = edits.submit(new EditDtos.SubmitRequest("ADD_FACT", villageB, null, null,
                    new EditDtos.PopulationDraft(2400L, 2017, "CENSUS", "B"), null, ev),
                    new ApiPrincipal(editor.getId(), editor.getEmail(), editor.getRole()));
        } finally {
            SecurityContextHolder.clearContext();
        }

        // Approve both distinct-village contributions concurrently.
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Callable<String>> tasks = List.of(
                    () -> approveTask(reviewer, reqA, ready, start),
                    () -> approveTask(reviewer, reqB, ready, start));
            List<Future<String>> futures = new ArrayList<>();
            for (Callable<String> task : tasks) {
                futures.add(pool.submit(task));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<String> future : futures) {
                assertThat(future.get(10, TimeUnit.SECONDS)).isEqualTo("APPROVED");
            }
        }
    }

    private String approveTask(AppUser reviewer, long requestId, CountDownLatch ready, CountDownLatch start)
            throws Exception {
        ready.countDown();
        start.await(5, TimeUnit.SECONDS);
        as(reviewer);
        try {
            return edits.review(requestId, "APPROVED", "Verified independently",
                    new ApiPrincipal(reviewer.getId(), reviewer.getEmail(), reviewer.getRole())).status();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void singleflightCoalescesConcurrentCacheMissesAndDoesNotPoisonFailures() throws Exception {
        Instant now = Instant.parse("2026-11-24T12:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch insideUpstream = new CountDownLatch(1);
        CountDownLatch releaseUpstream = new CountDownLatch(1);

        LocalityEvidencePort delegate = externalId -> {
            calls.incrementAndGet();
            insideUpstream.countDown();
            try {
                releaseUpstream.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if ("Q999".equals(externalId)) {
                throw new IllegalStateException("Transient error");
            }
            return new LocalityEvidencePort.NameEvidence(
                    "WIKIDATA", externalId, 1L, now,
                    new LocalityEvidencePort.EvidenceSource("T", "P", "https://example.org", LocalDate.now(clock), "CC0"),
                    List.of(new LocalityEvidencePort.NameCandidate("Name", "en", "LABEL")));
        };

        CachingLocalityEvidencePort coalesced = new CachingLocalityEvidencePort(
                delegate, Duration.ofMinutes(5), 32, clock, true);

        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<LocalityEvidencePort.NameEvidence>> results = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                results.add(pool.submit(() -> coalesced.fetchNames("Q777")));
            }
            assertThat(insideUpstream.await(3, TimeUnit.SECONDS)).isTrue();
            releaseUpstream.countDown();
            for (Future<LocalityEvidencePort.NameEvidence> f : results) {
                assertThat(f.get(5, TimeUnit.SECONDS).externalId()).isEqualTo("Q777");
            }
            // All 4 simultaneous cache misses coalesced onto 1 upstream delegate invocation
            assertThat(calls.get()).isEqualTo(1);
        }

        // Failure propagates without poisoning in-flight or cache maps
        assertThatThrownBy(() -> coalesced.fetchNames("Q999"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(coalesced.size()).isEqualTo(1);
    }
}
