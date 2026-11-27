package com.group11.qaryati.config;

import com.group11.qaryati.locality.LocalityPublishedEvent;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Evicts read caches strictly after publication commits so readers never repopulate stale snapshots.
 */
@Component
public class LocalityCacheEvictionListener {

    private final CacheManager cacheManager;

    public LocalityCacheEvictionListener(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onLocalityPublished(LocalityPublishedEvent event) {
        clear(CacheConfig.STATISTICS_OVERVIEW);
        clear(CacheConfig.MAP_DEFAULT);
        clear(CacheConfig.VILLAGES_LIST);

        Cache profiles = cacheManager.getCache(CacheConfig.VILLAGE_PROFILES);
        if (profiles != null) {
            if (event.villageId() != null) {
                profiles.evict(event.villageId());
            } else {
                profiles.clear();
            }
        }
    }

    private void clear(String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.clear();
        }
    }
}
