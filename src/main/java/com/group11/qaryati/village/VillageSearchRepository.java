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

    // The service falls back to an in-database predicate when the deduplicated set exceeds its budget.
    public List<Long> findCandidateVillageIds(String term, String matchMode, int limit) {
        String normalized = NameSearch.normalize(term);
        if (!term.isEmpty() && normalized.isEmpty()) {
            return List.of();
        }
        if ("EXACT".equals(matchMode)) {
            return jdbc.queryForList("""
                    SELECT id FROM villages WHERE qaryati_search_normalize(name_ar) = ?
                    UNION
                    SELECT id FROM villages WHERE qaryati_search_normalize(name_en) = ?
                    UNION
                    SELECT village_id FROM village_names WHERE qaryati_search_normalize(name) = ?
                    LIMIT ?
                    """, Long.class, normalized, normalized, normalized, limit);
        }

        if ("PREFIX".equals(matchMode)) {
            // Keep ESCAPE '!' for prefix searches so PostgreSQL preserves custom text_pattern_ops B-tree plans.
            String prefixPattern = NameSearch.pattern(term, "PREFIX");
            return jdbc.queryForList("""
                    SELECT id FROM villages WHERE qaryati_search_normalize(name_ar) LIKE ? ESCAPE '!'
                    UNION
                    SELECT id FROM villages WHERE qaryati_search_normalize(name_en) LIKE ? ESCAPE '!'
                    UNION
                    SELECT village_id FROM village_names WHERE qaryati_search_normalize(name) LIKE ? ESCAPE '!'
                    LIMIT ?
                    """, Long.class, prefixPattern, prefixPattern, prefixPattern, limit);
        }

        // Default backslash escaping preserves literal wildcards while keeping native PostgreSQL ~~
        // operator matching so pg_trgm GIN indexes can accelerate selective CONTAINS lookups.
        String escaped = normalized.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        String pattern = switch (matchMode) {
            case "CONTAINS" -> "%" + escaped + "%";
            default -> NameSearch.pattern(term, matchMode);
        };
        return jdbc.queryForList("""
                SELECT id FROM villages WHERE qaryati_search_normalize(name_ar) LIKE ?
                UNION
                SELECT id FROM villages WHERE qaryati_search_normalize(name_en) LIKE ?
                UNION
                SELECT village_id FROM village_names WHERE qaryati_search_normalize(name) LIKE ?
                LIMIT ?
                """, Long.class, pattern, pattern, pattern, limit);
    }
}
