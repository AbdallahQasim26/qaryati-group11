package com.group11.qaryati.integration;

import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Decorator adding lock-free reads, bounded TTL/LRU capacity eviction, and optional
 * singleflight in-flight request coalescing to prevent cache stampedes.
 *
 * @author AliFoq
 */
public class CachingLocalityEvidencePort implements LocalityEvidencePort {

    private record CacheEntry(NameEvidence evidence, long lastAccessSeq) {
    }

    private final LocalityEvidencePort delegate;
    private final Duration cacheTtl;
    private final int maxCacheSize;
    private final Clock clock;
    private final boolean coalesceInFlight;
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CompletableFuture<NameEvidence>> inFlight = new ConcurrentHashMap<>();
    private final AtomicLong accessSequence = new AtomicLong();

    public CachingLocalityEvidencePort(
            LocalityEvidencePort delegate,
            Duration cacheTtl,
            int maxCacheSize,
            Clock clock) {
        this(delegate, cacheTtl, maxCacheSize, clock, false);
    }

    public CachingLocalityEvidencePort(
            LocalityEvidencePort delegate,
            Duration cacheTtl,
            int maxCacheSize,
            Clock clock,
            boolean coalesceInFlight) {
        this.delegate = Objects.requireNonNull(delegate, "Delegate LocalityEvidencePort must not be null");
        this.cacheTtl = Objects.requireNonNull(cacheTtl, "cacheTtl must not be null");
        if (maxCacheSize <= 0) {
            throw new IllegalArgumentException("maxCacheSize must be positive, got " + maxCacheSize);
        }
        this.maxCacheSize = maxCacheSize;
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.coalesceInFlight = coalesceInFlight;
    }

    @Override
    public NameEvidence fetchNames(String externalId) {
        CacheEntry cached = cache.get(externalId);
        if (cached != null) {
            Duration age = Duration.between(cached.evidence().fetchedAt(), clock.instant());
            if (!age.isNegative() && age.compareTo(cacheTtl) < 0) {
                cache.put(externalId, new CacheEntry(cached.evidence(), accessSequence.incrementAndGet()));
                return cached.evidence();
            }
            cache.remove(externalId, cached);
        }

        if (!coalesceInFlight) {
            return fetchAndStore(externalId);
        }

        CompletableFuture<NameEvidence> ownedFuture = new CompletableFuture<>();
        CompletableFuture<NameEvidence> existing = inFlight.putIfAbsent(externalId, ownedFuture);
        if (existing != null) {
            return awaitCoalesced(existing);
        }

        try {
            NameEvidence result = fetchAndStore(externalId);
            ownedFuture.complete(result);
            return result;
        } catch (Throwable failure) {
            ownedFuture.completeExceptionally(failure);
            throw failure;
        } finally {
            inFlight.remove(externalId, ownedFuture);
        }
    }

    private NameEvidence fetchAndStore(String externalId) {
        NameEvidence result = delegate.fetchNames(externalId);
        if (result != null) {
            cache.put(externalId, new CacheEntry(result, accessSequence.incrementAndGet()));
            evictIfNeeded();
        }
        return result;
    }

    private static NameEvidence awaitCoalesced(CompletableFuture<NameEvidence> future) {
        try {
            return future.join();
        } catch (CompletionException ce) {
            Throwable cause = ce.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("External lookup failed", cause);
        }
    }

    private void evictIfNeeded() {
        while (cache.size() > maxCacheSize) {
            Map.Entry<String, CacheEntry> oldest = cache.entrySet().stream()
                    .min(Comparator.comparingLong(e -> e.getValue().lastAccessSeq()))
                    .orElse(null);
            if (oldest == null) {
                break;
            }
            cache.remove(oldest.getKey(), oldest.getValue());
        }
    }

    public int size() {
        return cache.size();
    }

    public void clear() {
        cache.clear();
        inFlight.clear();
    }
}
