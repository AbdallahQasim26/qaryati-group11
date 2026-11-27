package com.group11.qaryati.integration;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.group11.qaryati.config.QaryatiProperties;

/**
 * Assembles the resilient {@link LocalityEvidencePort} decorator pipeline from externalized
 * {@link QaryatiProperties} without scattering hardcoded thresholds across adapters (DIP).
 */
@Configuration
public class ExternalIntegrationConfig {

    @Bean
    public LocalityEvidencePort localityEvidencePort(QaryatiProperties properties) {
        return buildPipeline(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(properties.external().connectTimeoutSeconds()))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build(),
                properties.external().wikidataUrl(),
                Duration.ofSeconds(properties.external().readTimeoutSeconds()),
                Clock.systemUTC(),
                Thread::sleep,
                properties,
                true);
    }

    public static LocalityEvidencePort buildPipeline(
            HttpClient client,
            URI api,
            Duration timeout,
            Clock clock,
            WikidataEvidenceAdapter.Sleeper sleeper,
            QaryatiProperties properties,
            boolean coalesceInFlight) {
        QaryatiProperties props = properties != null ? properties : QaryatiProperties.defaults();
        HttpWikidataClient httpClient = new HttpWikidataClient(
                client,
                api,
                timeout,
                clock,
                sleeper != null ? sleeper::sleep : Thread::sleep,
                props.external().maxResponseBytes(),
                props.external().maxRetries(),
                props.external().initialBackoffMillis(),
                props.external().retryAfterCeilingSeconds());

        ThrottledLocalityEvidencePort throttledPort = new ThrottledLocalityEvidencePort(
                httpClient,
                props.external().maxConcurrentRequests());

        return new CachingLocalityEvidencePort(
                throttledPort,
                Duration.ofSeconds(props.external().cacheTtlSeconds()),
                props.external().maxCacheSize(),
                clock,
                coalesceInFlight);
    }
}
