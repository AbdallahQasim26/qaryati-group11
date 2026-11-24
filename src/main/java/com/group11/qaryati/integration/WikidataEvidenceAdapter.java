package com.group11.qaryati.integration;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.group11.qaryati.config.QaryatiProperties;

/**
 * Composite adapter assembling the resilient LocalityEvidencePort pipeline using the Decorator Pattern.
 * Pipeline order: CachingLocalityEvidencePort -> ThrottledLocalityEvidencePort -> HttpWikidataClient.
 *
 * @author AliFoq
 */
@Component
public class WikidataEvidenceAdapter implements LocalityEvidencePort {
    public static final int MAX_RESPONSE_BYTES = 262_144;
    public static final int MAX_CONCURRENT_REQUESTS = 4;
    public static final int MAX_RETRIES = 2;

    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final LocalityEvidencePort pipeline;

    @Autowired
    public WikidataEvidenceAdapter(QaryatiProperties properties) {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(properties.external().connectTimeoutSeconds()))
                        .followRedirects(HttpClient.Redirect.NEVER).build(),
                properties.external().wikidataUrl(),
                Duration.ofSeconds(properties.external().readTimeoutSeconds()),
                Clock.systemUTC(),
                Thread::sleep,
                properties
        );
    }

    public WikidataEvidenceAdapter() {
        this(new QaryatiProperties(null, null, null));
    }

    // Package-private fixture seam. Production callers cannot choose a host or arbitrary URL.
    WikidataEvidenceAdapter(HttpClient client, URI api, Duration timeout, Clock clock) {
        this(client, api, timeout, clock, Thread::sleep, new QaryatiProperties(null, null, null));
    }

    WikidataEvidenceAdapter(HttpClient client, URI api, Duration timeout, Clock clock, Sleeper sleeper) {
        this(client, api, timeout, clock, sleeper, new QaryatiProperties(null, null, null));
    }

    WikidataEvidenceAdapter(HttpClient client, URI api, Duration timeout, Clock clock, Sleeper sleeper, QaryatiProperties properties) {
        QaryatiProperties props = properties != null ? properties : new QaryatiProperties(null, null, null);
        HttpWikidataClient httpClient = new HttpWikidataClient(
                client,
                api,
                timeout,
                clock,
                sleeper != null ? sleeper::sleep : Thread::sleep,
                props.external().maxResponseBytes(),
                props.external().maxRetries(),
                props.external().initialBackoffMillis(),
                props.external().retryAfterCeilingSeconds()
        );

        ThrottledLocalityEvidencePort throttledPort = new ThrottledLocalityEvidencePort(
                httpClient,
                props.external().maxConcurrentRequests()
        );

        this.pipeline = new CachingLocalityEvidencePort(
                throttledPort,
                Duration.ofSeconds(props.external().cacheTtlSeconds()),
                props.external().maxCacheSize(),
                clock
        );
    }

    @Override
    public NameEvidence fetchNames(String externalId) {
        return pipeline.fetchNames(externalId);
    }
}
