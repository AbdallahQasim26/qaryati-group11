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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.*;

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
    private final AtomicInteger calls = new AtomicInteger();

    @BeforeEach void startFixture() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task, "wikidata-fixture");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/api", exchange -> {
            calls.incrementAndGet();
            query = exchange.getRequestURI().getRawQuery();
            userAgent = exchange.getRequestHeaders().getFirst("User-Agent");
            exchange.getResponseHeaders().set("Content-Type", contentType);
            if (responseStatus == 302) exchange.getResponseHeaders().set("Location", endpoint.toString());
            exchange.sendResponseHeaders(responseStatus, 0); // Also exercises chunked body limits.
            try {
                if (bodyDelayMillis > 0) Thread.sleep(bodyDelayMillis);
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
                .followRedirects(HttpClient.Redirect.NEVER).build(), endpoint, timeout, clock);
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
        assertThat(evidence.names()).extracting(LocalityEvidencePort.NameCandidate::name)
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
}
