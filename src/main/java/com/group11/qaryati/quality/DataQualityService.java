package com.group11.qaryati.quality;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.group11.qaryati.quality.QualityDtos.*;

/**
 * Read-only data quality reports for reviewers. Every row is derived from published data at
 * query time; nothing is estimated, filled in or changed. The definitions of an incomplete
 * locality match the Admin dashboard's, so both report the same localities.
 */
@Service
@PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class DataQualityService {
    // Population and history require a source in the schema, so they can never appear here.
    static final Set<String> MISSING_CATEGORIES = Set.of("LOCALITY", "LOCATION", "ALTERNATIVE_NAME", "LANDMARK", "AGRICULTURE", "FACILITY");
    static final Set<String> FIELDS = Set.of("NAME_EN", "COORDINATES", "LOCATION_DESCRIPTION", "NAME_ORIGIN", "LOCALITY_TYPE",
            "HISTORICAL_STATUS", "REGION", "POPULATION", "HISTORY");

    private static final String MISSING = """
        WITH missing AS (
          SELECT 'LOCALITY' AS category, v.id AS village_id, v.id AS record_id, v.name_ar AS label FROM villages v
            WHERE NOT EXISTS (SELECT 1 FROM village_sources s WHERE s.village_id = v.id)
          UNION ALL
          -- Coordinates count as cited only while a citation holds exactly the published pair, as on the map.
          SELECT 'LOCATION', v.id, v.id, v.name_ar FROM villages v
            WHERE v.latitude IS NOT NULL AND v.longitude IS NOT NULL AND NOT EXISTS (SELECT 1 FROM village_location_sources l
              WHERE l.village_id = v.id AND l.latitude = v.latitude AND l.longitude = v.longitude)
          UNION ALL SELECT 'ALTERNATIVE_NAME', n.village_id, n.id, n.name FROM village_names n WHERE n.source_id IS NULL
          UNION ALL SELECT 'LANDMARK', l.village_id, l.id, l.name FROM village_landmarks l WHERE l.source_id IS NULL
          UNION ALL SELECT 'AGRICULTURE', a.village_id, a.id, a.item_name FROM village_agriculture a WHERE a.source_id IS NULL
          UNION ALL SELECT 'FACILITY', f.village_id, f.id, f.facility_name FROM village_facilities f WHERE f.source_id IS NULL
        )
        """;

    private static final String INCOMPLETE = """
        WITH incomplete AS (
          SELECT v.id, v.name_ar, v.name_en, array_remove(ARRAY[
            CASE WHEN nullif(btrim(v.name_en), '') IS NULL THEN 'NAME_EN' END,
            CASE WHEN v.latitude IS NULL OR v.longitude IS NULL THEN 'COORDINATES' END,
            CASE WHEN nullif(btrim(v.location_description), '') IS NULL THEN 'LOCATION_DESCRIPTION' END,
            CASE WHEN nullif(btrim(v.name_origin), '') IS NULL THEN 'NAME_ORIGIN' END,
            CASE WHEN m.village_id IS NULL OR m.locality_type IS NULL OR m.locality_type = 'OTHER' THEN 'LOCALITY_TYPE' END,
            CASE WHEN m.village_id IS NULL OR m.historical_status = 'UNKNOWN' THEN 'HISTORICAL_STATUS' END,
            CASE WHEN nullif(btrim(v.governorate), '') IS NULL AND nullif(btrim(m.historical_district), '') IS NULL THEN 'REGION' END,
            CASE WHEN NOT EXISTS (SELECT 1 FROM village_population p WHERE p.village_id = v.id) THEN 'POPULATION' END,
            CASE WHEN NOT EXISTS (SELECT 1 FROM village_history_events h WHERE h.village_id = v.id) THEN 'HISTORY' END
          ], NULL) AS missing
          FROM villages v LEFT JOIN locality_metadata m ON m.village_id = v.id
        )
        """;

    private final JdbcTemplate jdbc;
    private final QualityAccess access;

    public DataQualityService(JdbcTemplate jdbc, QualityAccess access) { this.jdbc = jdbc; this.access = access; }

    public Page<MissingSource> missingSources(String category, Long village, int page, int size) {
        access.requireReviewer();
        QualityAccess.validatePage(page, size);
        category = QualityAccess.option(category, MISSING_CATEGORIES, "category");
        if (village != null && village < 1) throw QualityAccess.bad("Invalid village ID");
        List<Object> args = new ArrayList<>();
        String where = " WHERE true";
        if (!category.isEmpty()) { where += " AND m.category=?"; args.add(category); }
        if (village != null) { where += " AND m.village_id=?"; args.add(village); }
        long total = jdbc.queryForObject(MISSING + " SELECT count(*) FROM missing m" + where, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        var rows = jdbc.query(MISSING + " SELECT m.*, v.name_ar AS village_name FROM missing m JOIN villages v ON v.id = m.village_id"
                + where + " ORDER BY m.village_id, m.category, m.record_id LIMIT ? OFFSET ?",
                (rs, _) -> new MissingSource(rs.getString("category"), rs.getLong("village_id"), rs.getString("village_name"),
                        rs.getLong("record_id"), rs.getString("label")), args.toArray());
        return Page.of(rows, page, size, total);
    }

    public Page<IncompleteLocality> incomplete(String field, int page, int size) {
        access.requireReviewer();
        QualityAccess.validatePage(page, size);
        field = QualityAccess.option(field, FIELDS, "missing field");
        List<Object> args = new ArrayList<>();
        String where = " WHERE cardinality(missing) > 0";
        if (!field.isEmpty()) { where += " AND ? = ANY(missing)"; args.add(field); }
        long total = jdbc.queryForObject(INCOMPLETE + " SELECT count(*) FROM incomplete" + where, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        var rows = jdbc.query(INCOMPLETE + " SELECT * FROM incomplete" + where + " ORDER BY id LIMIT ? OFFSET ?",
                (rs, _) -> new IncompleteLocality(rs.getLong("id"), rs.getString("name_ar"), rs.getString("name_en"),
                        SourceProvenanceService.issues(rs.getArray("missing"))), args.toArray());
        return Page.of(rows, page, size, total);
    }

    public Summary summary() {
        access.requireReviewer();
        Map<String, Long> missing = new LinkedHashMap<>();
        for (String category : List.of("LOCATION", "ALTERNATIVE_NAME", "LANDMARK", "AGRICULTURE", "FACILITY")) missing.put(category, 0L);
        jdbc.query(MISSING + " SELECT category, count(*) AS total FROM missing WHERE category <> 'LOCALITY' GROUP BY category",
                rs -> { missing.put(rs.getString("category"), rs.getLong("total")); });
        var totals = jdbc.queryForMap(INCOMPLETE + ", " + MISSING.substring(MISSING.indexOf("missing AS")) + ", "
                + SourceProvenanceService.REPORT.substring(SourceProvenanceService.REPORT.indexOf("report AS")) + """
            SELECT (SELECT count(*) FROM villages) AS localities,
              (SELECT count(*) FROM incomplete WHERE cardinality(missing) > 0) AS incomplete,
              (SELECT count(*) FROM missing WHERE category = 'LOCALITY') AS unlinked,
              (SELECT count(*) FROM report) AS sources,
              (SELECT count(*) FROM report WHERE 'UNCLASSIFIED' = ANY(issues)) AS unclassified,
              (SELECT count(*) FROM report WHERE cardinality(issues) > 0) AS with_issues,
              (SELECT count(*) FROM fact_conflict_flags WHERE status = 'OPEN') AS open_conflicts,
              (SELECT count(*) FROM fact_conflict_flags WHERE status = 'CORRECTION_REQUESTED') AS correction_requested
            """);
        return new Summary(number(totals, "localities"), number(totals, "incomplete"), number(totals, "unlinked"), missing,
                number(totals, "sources"), number(totals, "unclassified"), number(totals, "with_issues"),
                number(totals, "open_conflicts"), number(totals, "correction_requested"));
    }

    private static long number(Map<String, Object> values, String key) { return ((Number) values.get(key)).longValue(); }
}
