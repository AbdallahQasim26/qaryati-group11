package com.group11.qaryati.config;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.support.SimpleValueWrapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Configures bounded TTL in-memory caches for read-heavy endpoints while bypassing
 * caching inside uncommitted read-write transactions (such as rollback tests).
 */
@Configuration
@EnableCaching
@EnableScheduling
public class CacheConfig {

    public static final String STATISTICS_OVERVIEW = "statisticsOverview";
    public static final String VILLAGE_PROFILES = "villageProfiles";
    public static final String MAP_DEFAULT = "mapDefault";
    public static final String VILLAGES_LIST = "villagesList";

    @Bean
    public BoundedTtlCacheManager cacheManager(
            @Value("${qaryati.cache.ttl-seconds:60}") long ttlSeconds,
            @Value("${qaryati.cache.max-entries:512}") int maxEntries) {
        return new BoundedTtlCacheManager(
                List.of(STATISTICS_OVERVIEW, VILLAGE_PROFILES, MAP_DEFAULT, VILLAGES_LIST),
                Duration.ofSeconds(Math.max(1L, ttlSeconds)),
                Math.max(16, maxEntries));
    }

    @Bean
    public CacheGuard cacheGuard(@Value("${qaryati.cache.enabled:true}") boolean enabled) {
        return new CacheGuard(enabled);
    }

    /** Prevents dirty uncommitted read-write transactions from reading or populating shared cache entries. */
    public static final class CacheGuard {
        private final boolean enabled;

        public CacheGuard(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean shouldCache() {
            if (!enabled) {
                return false;
            }
            return !TransactionSynchronizationManager.isActualTransactionActive()
                    || TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        }
    }

    public static final class BoundedTtlCacheManager implements CacheManager {
        private final List<String> names;
        private final Duration ttl;
        private final int maxEntries;
        private volatile Map<String, Cache> caches;

        BoundedTtlCacheManager(Collection<String> names, Duration ttl, int maxEntries) {
            this.names = List.copyOf(names);
            this.ttl = ttl;
            this.maxEntries = maxEntries;
            resetAfterImport();
        }

        void resetAfterImport() {
            Map<String, Cache> replacements = new java.util.HashMap<>();
            for (String name : names) {
                replacements.put(name, new BoundedTtlCache(name, ttl, maxEntries));
            }
            // A read already in progress can only fill its old, detached cache.
            caches = Map.copyOf(replacements);
        }

        @Override
        public Cache getCache(String name) {
            return caches.get(name);
        }

        @Override
        public Collection<String> getCacheNames() {
            return List.copyOf(caches.keySet());
        }
    }

    static final class BoundedTtlCache implements Cache {
        private static final Object NULL_HOLDER = new Object();

        private record Entry(Object value, Instant expiresAt) {
            boolean isExpired(Instant now) {
                return !now.isBefore(expiresAt);
            }
        }

        private final String name;
        private final Duration ttl;
        private final int maxEntries;
        private final ConcurrentHashMap<Object, Entry> store = new ConcurrentHashMap<>();

        BoundedTtlCache(String name, Duration ttl, int maxEntries) {
            this.name = name;
            this.ttl = ttl;
            this.maxEntries = maxEntries;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public Object getNativeCache() {
            return store;
        }

        @Override
        public ValueWrapper get(Object key) {
            Instant now = Instant.now();
            Entry entry = store.get(key);
            if (entry == null) {
                return null;
            }
            if (entry.isExpired(now)) {
                store.remove(key, entry);
                return null;
            }
            Object unwrapped = entry.value() == NULL_HOLDER ? null : entry.value();
            return new SimpleValueWrapper(unwrapped);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T get(Object key, Class<T> type) {
            ValueWrapper wrapper = get(key);
            if (wrapper == null) {
                return null;
            }
            Object value = wrapper.get();
            if (type != null && value != null && !type.isInstance(value)) {
                throw new IllegalStateException("Cached value is not of type " + type.getName());
            }
            return (T) value;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T get(Object key, Callable<T> valueLoader) {
            ValueWrapper existing = get(key);
            if (existing != null) {
                return (T) existing.get();
            }
            try {
                T computed = valueLoader.call();
                put(key, computed);
                return computed;
            } catch (Exception ex) {
                throw new ValueRetrievalException(key, valueLoader, ex);
            }
        }

        @Override
        public void put(Object key, Object value) {
            Instant now = Instant.now();
            pruneIfFull(key, now);
            store.put(key, new Entry(value == null ? NULL_HOLDER : value, now.plus(ttl)));
        }

        @Override
        public ValueWrapper putIfAbsent(Object key, Object value) {
            Instant now = Instant.now();
            Entry candidate = new Entry(value == null ? NULL_HOLDER : value, now.plus(ttl));
            while (true) {
                Entry current = store.get(key);
                if (current != null) {
                    if (!current.isExpired(now)) {
                        Object unwrapped = current.value() == NULL_HOLDER ? null : current.value();
                        return new SimpleValueWrapper(unwrapped);
                    }
                    store.remove(key, current);
                }
                pruneIfFull(key, now);
                if (store.putIfAbsent(key, candidate) == null) {
                    return null;
                }
            }
        }

        @Override
        public void evict(Object key) {
            store.remove(key);
        }

        @Override
        public boolean evictIfPresent(Object key) {
            return store.remove(key) != null;
        }

        @Override
        public void clear() {
            store.clear();
        }

        @Override
        public boolean invalidate() {
            boolean hadEntries = !store.isEmpty();
            store.clear();
            return hadEntries;
        }

        private void pruneIfFull(Object incomingKey, Instant now) {
            if (store.size() < maxEntries || store.containsKey(incomingKey)) {
                return;
            }
            Iterator<Map.Entry<Object, Entry>> it = store.entrySet().iterator();
            while (it.hasNext() && store.size() >= maxEntries) {
                if (it.next().getValue().isExpired(now)) {
                    it.remove();
                }
            }
            if (store.size() >= maxEntries) {
                store.clear();
            }
        }
    }
}
