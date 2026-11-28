package com.group11.qaryati.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Observes committed CLI imports in the same catalog without sharing a JVM or exposing a flush endpoint. */
@Component
@ConditionalOnProperty(name = "qaryati.cache.enabled", havingValue = "true", matchIfMissing = true)
public class ExternalImportCacheRefresh {
    private static final Logger LOG = LoggerFactory.getLogger(ExternalImportCacheRefresh.class);

    private record Cursor(long localityImport, long publicImport) { }

    private final JdbcTemplate jdbc;
    private final CacheConfig.BoundedTtlCacheManager caches;
    private Cursor previous;
    private boolean failed;

    public ExternalImportCacheRefresh(JdbcTemplate jdbc, CacheConfig.BoundedTtlCacheManager caches) {
        this.jdbc = jdbc;
        this.caches = caches;
    }

    @Scheduled(fixedDelayString = "${qaryati.cache.import-refresh-millis:2000}")
    void refresh() {
        try {
            Cursor committed = jdbc.queryForObject("""
                    SELECT coalesce((SELECT max(id) FROM locality_import_runs), 0),
                           coalesce((SELECT max(id) FROM shared_data_runs WHERE direction='IMPORT'), 0)
                    """, (rs, ignored) -> new Cursor(rs.getLong(1), rs.getLong(2)));
            if (!committed.equals(previous)) {
                caches.resetAfterImport();
                previous = committed;
            }
            failed = false;
        } catch (DataAccessException ex) {
            if (!failed) LOG.warn("Unable to check committed import revisions. Public caches continue to expire by TTL.");
            failed = true;
        }
    }
}
