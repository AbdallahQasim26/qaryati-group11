package com.group11.qaryati.config;

import java.net.URI;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Type-safe configuration properties for the Qaryati platform.
 * Centralizes search bounds, external integration policies, session/cookie parameters,
 * CORS policy, and rate-limiting defaults.
 * 
 * @author AliFoq
 */
@Validated
@ConfigurationProperties(prefix = "qaryati")
public record QaryatiProperties(
        @NotNull @Valid SearchProperties search,
        @NotNull @Valid ExternalProperties external,
        @NotNull @Valid AuthProperties auth,
        @NotNull @Valid CorsProperties cors,
        @NotNull @Valid RateLimitProperties rateLimit
) {
    @ConstructorBinding
    public QaryatiProperties {
        if (search == null) search = new SearchProperties(180, 50, 6);
        if (external == null) external = new ExternalProperties(
                URI.create("https://www.wikidata.org/w/api.php"), 2, 5, 4, 60, 256, 262_144, 2, 100L, 2L);
        if (auth == null) auth = new AuthProperties(12, "/api", "Strict");
        if (cors == null) cors = new CorsProperties(
                List.of("http://localhost:8081", "http://127.0.0.1:8081"),
                List.of("GET", "POST", "PATCH", "PUT", "DELETE", "OPTIONS"),
                true);
        if (rateLimit == null) rateLimit = new RateLimitProperties(false, 30, 180, 30);
    }

    public QaryatiProperties(SearchProperties search, ExternalProperties external, AuthProperties auth) {
        this(search, external, auth, null, null);
    }

    public static QaryatiProperties defaults() {
        return new QaryatiProperties(null, null, null, null, null);
    }

    public record SearchProperties(
            @Min(1) int maxNameLength,
            @Min(1) int maxPageSize,
            @Min(1) int defaultPageSize
    ) {
        public SearchProperties(
                @DefaultValue("180") int maxNameLength,
                @DefaultValue("50") int maxPageSize,
                @DefaultValue("6") int defaultPageSize
        ) {
            this.maxNameLength = maxNameLength > 0 ? maxNameLength : 180;
            this.maxPageSize = maxPageSize > 0 ? maxPageSize : 50;
            this.defaultPageSize = defaultPageSize > 0 ? defaultPageSize : 6;
        }
    }

    public record ExternalProperties(
            @NotNull URI wikidataUrl,
            @Min(1) int connectTimeoutSeconds,
            @Min(1) int readTimeoutSeconds,
            @Min(1) int maxConcurrentRequests,
            @Min(1) int cacheTtlSeconds,
            @Min(1) int maxCacheSize,
            @Min(1024) int maxResponseBytes,
            @Min(0) int maxRetries,
            @Min(1) long initialBackoffMillis,
            @Min(1) long retryAfterCeilingSeconds
    ) {
        public ExternalProperties(
                @DefaultValue("https://www.wikidata.org/w/api.php") URI wikidataUrl,
                @DefaultValue("2") int connectTimeoutSeconds,
                @DefaultValue("5") int readTimeoutSeconds,
                @DefaultValue("4") int maxConcurrentRequests,
                @DefaultValue("60") int cacheTtlSeconds,
                @DefaultValue("256") int maxCacheSize,
                @DefaultValue("262144") int maxResponseBytes,
                @DefaultValue("2") int maxRetries,
                @DefaultValue("100") long initialBackoffMillis,
                @DefaultValue("2") long retryAfterCeilingSeconds
        ) {
            this.wikidataUrl = wikidataUrl != null ? wikidataUrl : URI.create("https://www.wikidata.org/w/api.php");
            this.connectTimeoutSeconds = connectTimeoutSeconds > 0 ? connectTimeoutSeconds : 2;
            this.readTimeoutSeconds = readTimeoutSeconds > 0 ? readTimeoutSeconds : 5;
            this.maxConcurrentRequests = maxConcurrentRequests > 0 ? maxConcurrentRequests : 4;
            this.cacheTtlSeconds = cacheTtlSeconds > 0 ? cacheTtlSeconds : 60;
            this.maxCacheSize = maxCacheSize > 0 ? maxCacheSize : 256;
            this.maxResponseBytes = maxResponseBytes > 0 ? maxResponseBytes : 262_144;
            this.maxRetries = maxRetries >= 0 ? maxRetries : 2;
            this.initialBackoffMillis = initialBackoffMillis > 0 ? initialBackoffMillis : 100L;
            this.retryAfterCeilingSeconds = retryAfterCeilingSeconds > 0 ? retryAfterCeilingSeconds : 2L;
        }
    }

    public record AuthProperties(
            @Min(1) int sessionDurationHours,
            @NotBlank String cookiePath,
            @NotBlank String cookieSameSite
    ) {
        public AuthProperties(
                @DefaultValue("12") int sessionDurationHours,
                @DefaultValue("/api") String cookiePath,
                @DefaultValue("Strict") String cookieSameSite
        ) {
            this.sessionDurationHours = sessionDurationHours > 0 ? sessionDurationHours : 12;
            this.cookiePath = cookiePath != null && !cookiePath.isBlank() ? cookiePath : "/api";
            this.cookieSameSite = cookieSameSite != null && !cookieSameSite.isBlank() ? cookieSameSite : "Strict";
        }
    }

    public record CorsProperties(
            @NotEmpty List<String> allowedOrigins,
            @NotEmpty List<String> allowedMethods,
            boolean allowCredentials
    ) {
        public CorsProperties(
                @DefaultValue("http://localhost:8081,http://127.0.0.1:8081") List<String> allowedOrigins,
                @DefaultValue("GET,POST,PATCH,PUT,DELETE,OPTIONS") List<String> allowedMethods,
                @DefaultValue("true") boolean allowCredentials
        ) {
            this.allowedOrigins = (allowedOrigins == null || allowedOrigins.isEmpty())
                    ? List.of("http://localhost:8081", "http://127.0.0.1:8081")
                    : List.copyOf(allowedOrigins);
            this.allowedMethods = (allowedMethods == null || allowedMethods.isEmpty())
                    ? List.of("GET", "POST", "PATCH", "PUT", "DELETE", "OPTIONS")
                    : List.copyOf(allowedMethods);
            this.allowCredentials = allowCredentials;
        }
    }

    public record RateLimitProperties(
            boolean enabled,
            @Min(1) int authPerMinute,
            @Min(1) int searchPerMinute,
            @Min(1) int externalPerMinute
    ) {
        public RateLimitProperties(
                @DefaultValue("false") boolean enabled,
                @DefaultValue("30") int authPerMinute,
                @DefaultValue("180") int searchPerMinute,
                @DefaultValue("30") int externalPerMinute
        ) {
            this.enabled = enabled;
            this.authPerMinute = authPerMinute > 0 ? authPerMinute : 30;
            this.searchPerMinute = searchPerMinute > 0 ? searchPerMinute : 180;
            this.externalPerMinute = externalPerMinute > 0 ? externalPerMinute : 30;
        }
    }
}
