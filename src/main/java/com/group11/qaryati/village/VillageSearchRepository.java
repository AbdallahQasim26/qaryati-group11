package com.group11.qaryati.village;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Resolves matching locality IDs across canonical Arabic, English, and alias names
 * using a 3-way UNION so PostgreSQL can apply B-tree (EXACT/PREFIX) or pg_trgm GIN (CONTAINS)
 * index scans cleanly instead of an OR + IN subquery scan.
 */
@Repository
public class VillageSearchRepository {

    private final JdbcTemplate jdbc;

    public VillageSearchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Long> findCandidateVillageIds(String term, String matchMode) {
        if ("EXACT".equals(matchMode)) {
            String normalized = NameSearch.normalize(term);
            if (!term.isEmpty() && normalized.isEmpty()) {
                normalized = "\uFFFF";
            }
            return jdbc.queryForList("""
                    SELECT id FROM villages WHERE qaryati_search_normalize(name_ar) = ?
                    UNION
                    SELECT id FROM villages WHERE qaryati_search_normalize(name_en) = ?
                    UNION
                    SELECT village_id FROM village_names WHERE qaryati_search_normalize(name) = ?
                    """, Long.class, normalized, normalized, normalized);
        }

        String pattern = NameSearch.pattern(term, matchMode);
        return jdbc.queryForList("""
                SELECT id FROM villages WHERE qaryati_search_normalize(name_ar) LIKE ? ESCAPE '!'
                UNION
                SELECT id FROM villages WHERE qaryati_search_normalize(name_en) LIKE ? ESCAPE '!'
                UNION
                SELECT village_id FROM village_names WHERE qaryati_search_normalize(name) LIKE ? ESCAPE '!'
                """, Long.class, pattern, pattern, pattern);
    }
}
