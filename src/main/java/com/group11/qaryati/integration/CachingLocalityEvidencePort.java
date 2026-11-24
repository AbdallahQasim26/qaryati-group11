package com.group11.qaryati.integration;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Decorator adding in-memory TTL caching and LRU capacity bounds to a {@link LocalityEvidencePort}.
 * Reduces upstream request volume and latency for repeated lookups.
 *
 * @author AliFoq
 */
public class CachingLocalityEvidencePort implements LocalityEvidencePort {

    private final LocalityEvidencePort delegate;
    private final Duration cacheTtl;
    private final int maxCacheSize;
    private final Clock clock;
    private final Map<String, NameEvidence> cache;

    public CachingLocalityEvidencePort(
            LocalityEvidencePort delegate,
            Duration cacheTtl,
            int maxCacheSize,
            Clock clock) {
        this.delegate = Objects.requireNonNull(delegate, "Delegate LocalityEvidencePort must not be null");
        this.cacheTtl = Objects.requireNonNull(cacheTtl, "cacheTtl must not be null");
        if (maxCacheSize <= 0) {
            throw new IllegalArgumentException("maxCacheSize must be positive, got " + maxCacheSize);
        }
        this.maxCacheSize = maxCacheSize;
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.cache = new LinkedHashMap<>(16, 0.75f, true);
    }

    @Override
    public NameEvidence fetchNames(String externalId) {
        synchronized (cache) {
            NameEvidence cached = cache.get(externalId);
            if (cached != null) {
                Duration age = Duration.between(cached.fetchedAt(), clock.instant());
                if (!age.isNegative() && age.compareTo(cacheTtl) < 0) {
                    return cached;
                }
                cache.remove(externalId);
            }
        }

        NameEvidence result = delegate.fetchNames(externalId);

        if (result != null) {
            synchronized (cache) {
                cache.put(externalId, result);
                if (cache.size() > maxCacheSize) {
                    cache.remove(cache.keySet().iterator().next());
                }
            }
        }

        return result;
    }

    public int size() {
        synchronized (cache) {
            return cache.size();
        }
    }

    public void clear() {
        synchronized (cache) {
            cache.clear();
        }
    }
}
