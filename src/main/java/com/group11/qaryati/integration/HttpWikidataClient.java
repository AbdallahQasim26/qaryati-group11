package com.group11.qaryati.integration;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.group11.qaryati.common.exception.BaseDomainException;
import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.ExternalServiceException;
import com.group11.qaryati.common.exception.ForbiddenOperationException;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.config.QaryatiProperties;

/**
 * Core HTTP client for the Wikidata Action API.
 * Responsible solely for HTTP transport, resilient retry/backoff, response capping, and JSON mapping.
 * Concurrency throttling and caching are decoupled into decorators.
 *
 * @author AliFoq
 */
public class HttpWikidataClient implements LocalityEvidencePort {

    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final HttpClient client;
    private final URI api;
    private final Duration timeout;
    private final Clock clock;
    private final Sleeper sleeper;
    private final int maxResponseBytes;
    private final int maxRetries;
    private final long initialBackoffMillis;
    private final long retryAfterCeilingSeconds;
    private final JsonMapper json = JsonMapper.builder().build();

    public HttpWikidataClient(QaryatiProperties properties) {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(properties.external().connectTimeoutSeconds()))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build(),
                properties.external().wikidataUrl(),
                Duration.ofSeconds(properties.external().readTimeoutSeconds()),
                Clock.systemUTC(),
                Thread::sleep,
                properties.external().maxResponseBytes(),
                properties.external().maxRetries(),
                properties.external().initialBackoffMillis(),
                properties.external().retryAfterCeilingSeconds()
        );
    }

    public HttpWikidataClient(
            HttpClient client,
            URI api,
            Duration timeout,
            Clock clock,
            Sleeper sleeper,
            int maxResponseBytes,
            int maxRetries,
            long initialBackoffMillis,
            long retryAfterCeilingSeconds) {
        this.client = client;
        this.api = api;
        this.timeout = timeout;
        this.clock = clock;
        this.sleeper = sleeper != null ? sleeper : Thread::sleep;
        this.maxResponseBytes = maxResponseBytes;
        this.maxRetries = maxRetries;
        this.initialBackoffMillis = initialBackoffMillis;
        this.retryAfterCeilingSeconds = retryAfterCeilingSeconds;
    }

    @Override
    public NameEvidence fetchNames(String externalId) {
        if (externalId == null || !externalId.matches("Q[1-9][0-9]{0,18}")) {
            throw failure(HttpStatus.BAD_REQUEST, "Invalid Wikidata entity identifier");
        }
        return executeFetchWithRetries(externalId);
    }

    private NameEvidence executeFetchWithRetries(String externalId) {
        URI uri = URI.create(api + (api.toString().contains("?") ? "&" : "?")
                + "action=wbgetentities&ids=" + externalId
                + "&props=labels%7Caliases%7Cinfo&languages=ar%7Cen&format=json&maxlag=5");

        var request = HttpRequest.newBuilder(uri).timeout(timeout)
                .header("Accept", "application/json")
                .header("User-Agent", "Qaryati-locality-evidence/1.0 (academic; https://github.com/AbdallahQasim26/qaryati-group11)")
                .GET().build();

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            CompletableFuture<HttpResponse<byte[]>> pending = client.sendAsync(request,
                    ignored -> new LimitedBodySubscriber(maxResponseBytes));
            HttpResponse<byte[]> response;
            try {
                // The deadline includes the complete response body, not just receipt of its headers.
                response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException timeoutFailure) {
                pending.cancel(true);
                throw failure(HttpStatus.GATEWAY_TIMEOUT, "External evidence source timed out");
            } catch (InterruptedException interrupted) {
                pending.cancel(true);
                Thread.currentThread().interrupt();
                throw failure(HttpStatus.SERVICE_UNAVAILABLE, "External evidence request interrupted");
            } catch (ExecutionException transportFailure) {
                Throwable cause = transportFailure.getCause();
                while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
                if (cause instanceof java.net.http.HttpTimeoutException) {
                    throw failure(HttpStatus.GATEWAY_TIMEOUT, "External evidence source timed out");
                }
                if (cause instanceof IllegalStateException && "External response exceeded cap".equals(cause.getMessage())) {
                    throw failure(HttpStatus.BAD_GATEWAY, "External evidence source unavailable or response too large");
                }
                if (cause instanceof IOException && attempt < maxRetries) {
                    long delay = calculateBackoff(attempt, null);
                    pause(delay);
                    continue;
                }
                throw failure(HttpStatus.BAD_GATEWAY, "External evidence source unavailable or response too large");
            }

            int status = response.statusCode();
            // Upstream 429 and client errors: fail immediately without retry
            if (status == 429) {
                throw failure(HttpStatus.SERVICE_UNAVAILABLE, "External evidence source rate limited; retry later");
            }
            if (status == 404) {
                throw failure(HttpStatus.NOT_FOUND, "External evidence entity not found");
            }
            if (status >= 400 && status < 500) {
                throw failure(HttpStatus.BAD_GATEWAY, "External evidence source returned an unsuccessful response");
            }

            // Transient upstream errors (503 / 504): retry with bounded exponential backoff and jitter
            if (status == 503 || status == 504) {
                if (attempt < maxRetries) {
                    String retryAfterHeader = response.headers().firstValue("Retry-After").orElse(null);
                    long delay = calculateBackoff(attempt, retryAfterHeader);
                    if (delay >= 0) {
                        pause(delay);
                        continue;
                    }
                }
                if (status == 504) {
                    throw failure(HttpStatus.GATEWAY_TIMEOUT, "External evidence source timed out");
                }
                throw failure(HttpStatus.BAD_GATEWAY, "External evidence source returned an unsuccessful response");
            }

            if (status != 200) {
                throw failure(HttpStatus.BAD_GATEWAY, "External evidence source returned an unsuccessful response");
            }

            String mediaType = response.headers().firstValue("Content-Type").orElse("").split(";", 2)[0].trim();
            if (!"application/json".equalsIgnoreCase(mediaType)) {
                throw failure(HttpStatus.BAD_GATEWAY, "External evidence source returned an unexpected content type");
            }
            return map(externalId, response.body());
        }

        throw failure(HttpStatus.BAD_GATEWAY, "External evidence source unavailable");
    }

    private void pause(long millis) {
        try {
            sleeper.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure(HttpStatus.SERVICE_UNAVAILABLE, "External evidence request interrupted");
        }
    }

    private long calculateBackoff(int attempt, String retryAfter) {
        if (retryAfter != null && !retryAfter.isBlank()) {
            try {
                long seconds = Long.parseLong(retryAfter.trim());
                if (seconds > 0) {
                    if (seconds <= retryAfterCeilingSeconds) {
                        return seconds * 1000L;
                    }
                    return -1L; // Exceeds acceptable ceiling; fail immediately without retry
                }
            } catch (NumberFormatException ignored) {
                // Non-integer format; fallback to standard exponential backoff
            }
        }
        long base = initialBackoffMillis * (1L << attempt);
        long jitter = ThreadLocalRandom.current().nextLong(10, 31);
        return base + jitter;
    }

    private NameEvidence map(String externalId, byte[] body) {
        try {
            JsonNode root = json.readTree(body);
            if (root == null || !root.isObject()) throw invalid();
            if (root.has("error")) {
                String code = root.path("error").path("code").asString("");
                if (Set.of("maxlag", "ratelimited", "readonly").contains(code)) {
                    throw failure(HttpStatus.SERVICE_UNAVAILABLE, "External evidence source temporarily unavailable; retry later");
                }
                throw invalid();
            }
            JsonNode entity = root.path("entities").path(externalId);
            if (entity.isObject() && entity.has("missing")) {
                throw failure(HttpStatus.NOT_FOUND, "External evidence entity not found");
            }
            if (!entity.isObject() || !externalId.equals(entity.path("id").asString(""))
                    || !entity.path("lastrevid").isIntegralNumber()
                    || !entity.path("lastrevid").canConvertToLong()
                    || entity.path("lastrevid").asLong(0) <= 0) throw invalid();
            long revision = entity.path("lastrevid").asLong();
            var candidates = new ArrayList<NameCandidate>();
            var seen = new HashSet<String>();
            JsonNode labels = entity.path("labels");
            JsonNode aliases = entity.path("aliases");
            if ((!labels.isMissingNode() && !labels.isObject())
                    || (!aliases.isMissingNode() && !aliases.isObject())) throw invalid();
            for (String language : List.of("ar", "en")) {
                JsonNode label = labels.path(language);
                if (!label.isMissingNode()) add(candidates, seen, label, language, "LABEL");
                JsonNode list = aliases.path(language);
                if (!list.isMissingNode()) {
                    if (!list.isArray() || list.size() > 100) throw invalid();
                    for (JsonNode alias : list) add(candidates, seen, alias, language, "ALIAS");
                }
            }
            String sourceUrl = "https://www.wikidata.org/w/index.php?title=" + externalId + "&oldid=" + revision;
            return new NameEvidence("WIKIDATA", externalId, revision, clock.instant(),
                    new EvidenceSource("Wikidata " + externalId + " revision " + revision,
                            "Wikidata contributors", sourceUrl, LocalDate.now(clock), "CC0"),
                    List.copyOf(candidates));
        } catch (ResponseStatusException known) {
            throw known;
        } catch (RuntimeException malformed) {
            throw invalid();
        }
    }

    private static void add(List<NameCandidate> candidates, Set<String> seen,
            JsonNode item, String language, String origin) {
        if (!item.isObject() || !language.equals(item.path("language").asString(""))
                || !item.path("value").isString()) throw invalid();
        String value = item.path("value").asString().trim();
        if (value.isEmpty() || value.length() > 180 || value.chars().anyMatch(Character::isISOControl)) throw invalid();
        if (seen.add(language + "|" + value)) candidates.add(new NameCandidate(value, language, origin));
    }

    private static BaseDomainException invalid() {
        return failure(HttpStatus.BAD_GATEWAY, "External evidence source returned an unexpected payload");
    }

    private static BaseDomainException failure(HttpStatus status, String message) {
        if (status == HttpStatus.BAD_REQUEST) return new ValidationException(message);
        if (status == HttpStatus.NOT_FOUND) return new ResourceNotFoundException(message);
        if (status == HttpStatus.CONFLICT) return new ConflictException(message);
        if (status == HttpStatus.FORBIDDEN) return new ForbiddenOperationException(message);
        return new ExternalServiceException(status, message);
    }

    public static final class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final int limit;
        private Flow.Subscription subscription;

        public LimitedBodySubscriber(int limit) { this.limit = limit; }

        @Override public CompletionStage<byte[]> getBody() { return result; }

        @Override public void onSubscribe(Flow.Subscription value) {
            subscription = value;
            value.request(Long.MAX_VALUE);
        }

        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > limit - bytes.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new IllegalStateException("External response exceeded cap"));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
        }

        @Override public void onError(Throwable error) { result.completeExceptionally(error); }
        @Override public void onComplete() { result.complete(bytes.toByteArray()); }
    }
}
