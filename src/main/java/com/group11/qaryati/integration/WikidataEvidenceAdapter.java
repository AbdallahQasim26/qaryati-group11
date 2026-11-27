package com.group11.qaryati.integration;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import com.group11.qaryati.config.QaryatiProperties;

/**
 * Adapter facade delegating to the {@link ExternalIntegrationConfig}-assembled {@link LocalityEvidencePort}
 * pipeline. Kept for backward-compatible unit fixture tests; production Spring beans wire directly via
 * {@link ExternalIntegrationConfig#localityEvidencePort(QaryatiProperties)}.
 */
public class WikidataEvidenceAdapter implements LocalityEvidencePort {
    public static final int MAX_RESPONSE_BYTES = QaryatiProperties.defaults().external().maxResponseBytes();
    public static final int MAX_CONCURRENT_REQUESTS = QaryatiProperties.defaults().external().maxConcurrentRequests();
    public static final int MAX_RETRIES = QaryatiProperties.defaults().external().maxRetries();

    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final LocalityEvidencePort pipeline;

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
        this(QaryatiProperties.defaults());
    }

    // Package-private fixture seam. Production callers cannot choose a host or arbitrary URL.
    WikidataEvidenceAdapter(HttpClient client, URI api, Duration timeout, Clock clock) {
        this(client, api, timeout, clock, Thread::sleep, QaryatiProperties.defaults());
    }

    WikidataEvidenceAdapter(HttpClient client, URI api, Duration timeout, Clock clock, Sleeper sleeper) {
        this(client, api, timeout, clock, sleeper, QaryatiProperties.defaults());
    }

    WikidataEvidenceAdapter(HttpClient client, URI api, Duration timeout, Clock clock, Sleeper sleeper, QaryatiProperties properties) {
        this.pipeline = ExternalIntegrationConfig.buildPipeline(
                client, api, timeout, clock, sleeper, properties, false);
    }

    @Override
    public NameEvidence fetchNames(String externalId) {
        return pipeline.fetchNames(externalId);
    }
}
