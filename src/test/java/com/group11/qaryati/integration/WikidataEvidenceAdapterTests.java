package com.group11.qaryati.integration;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.*;

/**
 * Unit and resilience fixture tests for {@link WikidataEvidenceAdapter}.
 * Verifies retry backoff, jitter, Retry-After header adherence, and fast failure.
 *
 * @author AliFoq
 */
class WikidataEvidenceAdapterTests {
    private static final String SUCCESS = """
            {"success":1,"entities":{"Q5252508":{"id":"Q5252508","lastrevid":123456,
              "labels":{"ar":{"language":"ar","value":"دير استيا"},"en":{"language":"en","value":"Deir Istiya"}},
              "aliases":{"en":[{"language":"en","value":"Deir Istiya"},{"language":"en","value":"Dayr Istiya"}],
                         "ar":[{"language":"ar","value":"دير إستيا"}]}}}}
            """;
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-04T12:00:00Z"), ZoneOffset.UTC);
    private HttpServer server;
    private ExecutorService executor;
    private URI endpoint;
    private volatile String payload = SUCCESS;
    private volatile int responseStatus = 200;
    private volatile String contentType = "application/json; charset=UTF-8";
    private volatile int bodyDelayMillis;
    private volatile String query;
    private volatile String userAgent;
    private volatile java.util.concurrent.CountDownLatch bodyGate;
    private volatile IntFunction<Integer> statusSupplier;
    private volatile String retryAfterHeader;
    private volatile WikidataEvidenceAdapter.Sleeper sleeper = millis -> {};
    private final AtomicInteger calls = new AtomicInteger();

    @BeforeEach void startFixture() throws Exception {
        statusSupplier = null;
        retryAfterHeader = null;
        sleeper = millis -> {};
        calls.set(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task, "wikidata-fixture");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/api", exchange -> {
            int callNum = calls.incrementAndGet();
            query = exchange.getRequestURI().getRawQuery();
            userAgent = exchange.getRequestHeaders().getFirst("User-Agent");
            exchange.getResponseHeaders().set("Content-Type", contentType);
            if (retryAfterHeader != null) {
                exchange.getResponseHeaders().set("Retry-After", retryAfterHeader);
            }
            int status = statusSupplier != null ? statusSupplier.apply(callNum) : responseStatus;
            if (status == 302) exchange.getResponseHeaders().set("Location", endpoint.toString());
            exchange.sendResponseHeaders(status, 0); // Also exercises chunked body limits.
            try {
                if (bodyDelayMillis > 0) Thread.sleep(bodyDelayMillis);
                if (bodyGate != null) bodyGate.await(5, java.util.concurrent.TimeUnit.SECONDS);
                exchange.getResponseBody().write(payload.getBytes(StandardCharsets.UTF_8));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (IOException clientCancelled) {
                // Expected when timeout/size protection closes the client subscription.
            } finally { exchange.close(); }
        });
        endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api");
        server.start();
    }

    @AfterEach void stopFixture() {
        server.stop(0);
        executor.shutdownNow();
    }

    private WikidataEvidenceAdapter adapter(Duration timeout) {
        return new WikidataEvidenceAdapter(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1))
                .followRedirects(HttpClient.Redirect.NEVER).build(), endpoint, timeout, clock, sleeper);
    }
    private WikidataEvidenceAdapter adapter() { return adapter(Duration.ofSeconds(3)); }
    private void failsWith(int expected) {
        assertThatThrownBy(() -> adapter().fetchNames("Q5252508"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(expected));
    }

    @Test void mapsArabicEnglishCandidatesAndRevisionProvenanceAndDeduplicates() {
        var evidence = adapter().fetchNames("Q5252508");
        assertThat(evidence.provider()).isEqualTo("WIKIDATA");
        assertThat(evidence.externalId()).isEqualTo("Q5252508");
        assertThat(evidence.revision()).isEqualTo(123456);
        assertThat(evidence.fetchedAt()).isEqualTo(clock.instant());
        assertThat(evidence.source().url()).isEqualTo("https://www.wikidata.org/w/index.php?title=Q5252508&oldid=123456");
        assertThat(evidence.source().retrievedOn().toString()).isEqualTo("2026-11-04");
        assertThat(evidence.source().license()).isEqualTo("CC0");
        assertThat(evidence.names()).extracting(candidate -> candidate.name())
                .containsExactly("دير استيا", "دير إستيا", "Deir Istiya", "Dayr Istiya");
        assertThat(query).contains("ids=Q5252508", "languages=ar%7Cen", "maxlag=5");
        assertThat(userAgent).contains("Qaryati-locality-evidence/1.0");
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void invalidIdentifiersCannotChooseAnotherHostOrInjectParameters() {
        for (String id : new String[]{"https://127.0.0.1", "Q1&ids=Q2", "Q0", "Q-1", "Q"}) {
            assertThatThrownBy(() -> adapter().fetchNames(id)).isInstanceOfSatisfying(ResponseStatusException.class,
                    error -> assertThat(error.getStatusCode().value()).isEqualTo(400));
        }
        assertThat(calls.get()).isZero();
    }
    @Test void missingEntityReturns404() {
        payload = "{\"entities\":{\"Q5252508\":{\"id\":\"Q5252508\",\"missing\":\"\"}}}";
        failsWith(404);
    }
    @Test void upstream404Returns404() { responseStatus = 404; failsWith(404); }
    @Test void rateLimitReturns503WithoutAutomaticRetry() {
        responseStatus = 429;
        failsWith(503);
        assertThat(calls.get()).isEqualTo(1);
    }
    @Test void maxlagErrorEvenInHttp200Returns503() {
        payload = "{\"error\":{\"code\":\"maxlag\",\"info\":\"private upstream diagnostic\"}}";
        failsWith(503);
    }
    @Test void upstreamServerFailureReturns502() { responseStatus = 503; failsWith(502); }
    @Test void unexpectedContentTypeReturns502() { contentType = "text/html"; failsWith(502); }
    @Test void malformedJsonReturns502WithoutLeakingBody() {
        payload = "sensitive upstream server traceback";
        assertThatThrownBy(() -> adapter().fetchNames("Q5252508"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode().value()).isEqualTo(502);
                    assertThat(error.getReason()).doesNotContain("sensitive", "traceback");
                });
    }
    @Test void wrongEntityOrMissingRevisionCannotBecomeEvidence() {
        payload = SUCCESS.replace("\"id\":\"Q5252508\"", "\"id\":\"Q42\"");
        failsWith(502);
        payload = SUCCESS.replace("\"lastrevid\":123456,", "");
        failsWith(502);
    }
    @Test void malformedAliasLanguageFailsClosed() {
        payload = SUCCESS.replace("\"language\":\"en\",\"value\":\"Dayr Istiya\"",
                "\"language\":\"fr\",\"value\":\"Dayr Istiya\"");
        failsWith(502);
    }
    @Test void oversizedChunkedResponseIsCancelled() {
        payload = "x".repeat(WikidataEvidenceAdapter.MAX_RESPONSE_BYTES + 1);
        failsWith(502);
    }
    @Test void redirectsAreNotFollowed() {
        responseStatus = 302;
        failsWith(502);
        assertThat(calls.get()).isEqualTo(1);
    }
    @Test void deadlineCoversSlowBodyAfterHeaders() {
        bodyDelayMillis = 1500;
        long started = System.nanoTime();
        assertThatThrownBy(() -> adapter(Duration.ofMillis(200)).fetchNames("Q5252508"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(504));
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(1));
    }
    @Test void absentOptionalNamesAreAnEmptyCandidateSet() {
        payload = "{\"entities\":{\"Q5252508\":{\"id\":\"Q5252508\",\"lastrevid\":123456}}}";
        assertThat(adapter().fetchNames("Q5252508").names()).isEmpty();
    }

    @Test void invalidJsonMediaTypeAndOverflowedRevisionFailClosed() {
        contentType="application/json-unsafe";failsWith(502);
        contentType="application/json";payload=SUCCESS.replace("123456","18446744073709675072");failsWith(502);
    }

    @Test void successfulEvidenceIsCachedBrieflyWithOriginalProvenance() {
        var now=new java.util.concurrent.atomic.AtomicReference<>(clock.instant());
        Clock mutable=new Clock() {
            @Override public java.time.ZoneId getZone(){return ZoneOffset.UTC;}
            @Override public Clock withZone(java.time.ZoneId zone){return this;}
            @Override public Instant instant(){return now.get();}
        };
        var adapter=new WikidataEvidenceAdapter(HttpClient.newHttpClient(),endpoint,Duration.ofSeconds(3),mutable,sleeper);
        var first=adapter.fetchNames("Q5252508");now.set(now.get().plusSeconds(30));
        assertThat(adapter.fetchNames("Q5252508")).isEqualTo(first);
        assertThat(calls.get()).isEqualTo(1);
        now.set(now.get().plusSeconds(31));
        assertThat(adapter.fetchNames("Q5252508").fetchedAt()).isEqualTo(now.get());
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test void failureDoesNotPoisonCacheOrKeepConcurrencySlot() {
        var adapter=adapter();responseStatus=503;
        assertThatThrownBy(()->adapter.fetchNames("Q5252508")).isInstanceOf(ResponseStatusException.class);
        responseStatus=200;
        assertThat(adapter.fetchNames("Q5252508").names()).isNotEmpty();
        assertThat(calls.get()).isEqualTo(4); // 3 attempts for first failure (1 initial + 2 retries), then 1 success
    }

    @Test void concurrentUpstreamRequestsAreBoundedAndExcessCallsFailWithoutNetworkIo() throws Exception {
        bodyGate=new java.util.concurrent.CountDownLatch(1);var adapter=adapter();
        try(var pool=Executors.newFixedThreadPool(WikidataEvidenceAdapter.MAX_CONCURRENT_REQUESTS)) {
            try {
            var requests=new java.util.ArrayList<java.util.concurrent.Future<LocalityEvidencePort.NameEvidence>>();
            for(int i=0;i<WikidataEvidenceAdapter.MAX_CONCURRENT_REQUESTS;i++)requests.add(pool.submit(()->adapter.fetchNames("Q5252508")));
            long end=System.nanoTime()+Duration.ofSeconds(2).toNanos();
            while(calls.get()<WikidataEvidenceAdapter.MAX_CONCURRENT_REQUESTS && System.nanoTime()<end)Thread.sleep(10);
            assertThat(calls.get()).isEqualTo(WikidataEvidenceAdapter.MAX_CONCURRENT_REQUESTS);
            assertThatThrownBy(()->adapter.fetchNames("Q5252508")).isInstanceOfSatisfying(ResponseStatusException.class,
                error->assertThat(error.getStatusCode().value()).isEqualTo(503));
            bodyGate.countDown();
            for(var request:requests)assertThat(request.get(4,java.util.concurrent.TimeUnit.SECONDS).externalId()).isEqualTo("Q5252508");
            assertThat(calls.get()).isEqualTo(WikidataEvidenceAdapter.MAX_CONCURRENT_REQUESTS);
            } finally {bodyGate.countDown();}
        }
    }

    @Test void successfulRecoveryOnSecondAttemptAfterTransient503() {
        statusSupplier = call -> call == 1 ? 503 : 200;
        var evidence = adapter().fetchNames("Q5252508");
        assertThat(evidence.names()).isNotEmpty();
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test void immediateFailureWithoutRetryOn404() {
        responseStatus = 404;
        failsWith(404);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void exhaustionOfRetriesOnContinuous503CallsExactlyThreeTimes() {
        responseStatus = 503;
        failsWith(502);
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test void exhaustionOfRetriesOn504ThrowsGatewayTimeout() {
        responseStatus = 504;
        failsWith(504);
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test void respectsRetryAfterHeaderWithinCeiling() {
        statusSupplier = call -> call == 1 ? 503 : 200;
        retryAfterHeader = "1";
        List<Long> delays = Collections.synchronizedList(new ArrayList<>());
        sleeper = delays::add;
        var evidence = adapter().fetchNames("Q5252508");
        assertThat(evidence.names()).isNotEmpty();
        assertThat(calls.get()).isEqualTo(2);
        assertThat(delays).contains(1000L);
    }

    @Test void exceedingRetryAfterCeilingFailsImmediatelyWithoutRetry() {
        responseStatus = 503;
        retryAfterHeader = "5";
        failsWith(502);
        assertThat(calls.get()).isEqualTo(1);
    }
}
