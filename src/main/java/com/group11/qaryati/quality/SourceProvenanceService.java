package com.group11.qaryati.quality;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.group11.qaryati.quality.QualityDtos.*;

/**
 * Structured classification of sources and a provenance report derived from what is recorded.
 * Neither ever edits a source or a fact; a report only names what is missing.
 */
@Service
@PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
public class SourceProvenanceService {
    static final Set<String> ISSUES = Set.of("UNCLASSIFIED", "NOT_TRACEABLE", "INVALID_URL", "INSECURE_URL",
            "NO_RETRIEVAL_DATE", "NO_PUBLISHER");

    // Every place a source can be cited. All identifiers are server-owned constants.
    private static final Map<String, String> USAGE = new LinkedHashMap<>();
    static {
        USAGE.put("localityLinks", "village_sources");
        USAGE.put("population", "village_population");
        USAGE.put("history", "village_history_events");
        USAGE.put("landmarks", "village_landmarks");
        USAGE.put("names", "village_names");
        USAGE.put("agriculture", "village_agriculture");
        USAGE.put("facilities", "village_facilities");
        USAGE.put("culturalHeritage", "village_cultural_heritage");
        USAGE.put("photos", "village_photos");
        USAGE.put("locations", "village_location_sources");
        USAGE.put("contributionEvidence", "edit_requests");
    }

    /** One row per source with its issues. The URL rules mirror EvidenceService for new evidence. */
    static final String REPORT = """
        WITH report AS (
          SELECT s.id, s.title, s.publisher, s.url, s.published_year, c.source_type, c.provenance_level,
            array_remove(ARRAY[
              CASE WHEN c.source_id IS NULL THEN 'UNCLASSIFIED' END,
              CASE WHEN nullif(btrim(s.url),'') IS NULL
                     AND (nullif(btrim(s.publisher),'') IS NULL OR s.published_year IS NULL) THEN 'NOT_TRACEABLE' END,
              CASE WHEN nullif(btrim(s.url),'') IS NOT NULL AND s.url !~* '^https?://[^/@[:space:]]+' THEN 'INVALID_URL' END,
              CASE WHEN s.url ~* '^http://' THEN 'INSECURE_URL' END,
              CASE WHEN nullif(btrim(s.url),'') IS NOT NULL AND m.source_id IS NULL THEN 'NO_RETRIEVAL_DATE' END,
              CASE WHEN nullif(btrim(s.publisher),'') IS NULL THEN 'NO_PUBLISHER' END
            ], NULL) AS issues
          FROM sources s
          LEFT JOIN source_classifications c ON c.source_id = s.id
          LEFT JOIN source_metadata m ON m.source_id = s.id
        )
        """;

    private final JdbcTemplate jdbc;
    private final QualityAccess access;

    public SourceProvenanceService(JdbcTemplate jdbc, QualityAccess access) { this.jdbc = jdbc; this.access = access; }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<SourceSummary> sources(String issue, int page, int size) {
        access.requireReviewer();
        QualityAccess.validatePage(page, size);
        issue = QualityAccess.option(issue, ISSUES, "issue");
        String where = issue.isEmpty() ? " WHERE true" : " WHERE ? = ANY(issues)";
        List<Object> args = new ArrayList<>();
        if (!issue.isEmpty()) args.add(issue);
        long total = jdbc.queryForObject(REPORT + " SELECT count(*) FROM report" + where, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        var rows = jdbc.query(REPORT + " SELECT report.*, (" + usageSum() + ") AS usage FROM report" + where
                + " ORDER BY id LIMIT ? OFFSET ?", (rs, _) -> new SourceSummary(rs.getLong("id"), rs.getString("title"),
                rs.getString("publisher"), rs.getString("url"), rs.getObject("published_year", Integer.class),
                rs.getString("source_type"), rs.getString("provenance_level"), issues(rs.getArray("issues")),
                rs.getLong("usage")), args.toArray());
        return Page.of(rows, page, size, total);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SourceProvenance source(Long id) {
        access.requireReviewer();
        return load(id);
    }

    @Transactional
    public SourceProvenance classify(Long id, ClassificationRequest body) {
        var reviewer = access.requireCurrentReviewer();
        if (jdbc.queryForList("SELECT id FROM sources WHERE id=? FOR SHARE", Long.class, id).isEmpty())
            throw QualityAccess.notFound("Source not found");
        var current = jdbc.queryForList("SELECT source_type,provenance_level,note,version FROM source_classifications WHERE source_id=? FOR UPDATE", id);
        String note = clean(body.note()), reason = body.reason().trim();
        if (current.isEmpty()) {
            if (body.expectedVersion() != null) throw QualityAccess.conflict("Source has no classification yet; omit expectedVersion");
            jdbc.update("INSERT INTO source_classifications(source_id,source_type,provenance_level,note,classified_by) VALUES (?,?,?,?,?)",
                    id, body.sourceType(), body.provenanceLevel(), note, reviewer.id());
            change(id, reviewer.id(), null, null, body, reason);
        } else {
            var row = current.getFirst();
            long version = ((Number) row.get("version")).longValue();
            // A reclassification must name the version it replaces, so two reviewers cannot overwrite each other unseen.
            if (body.expectedVersion() == null || body.expectedVersion() != version)
                throw QualityAccess.conflict("Classification changed; reload it and use its current version");
            if (body.sourceType().equals(row.get("source_type")) && body.provenanceLevel().equals(row.get("provenance_level"))
                    && Objects.equals(note, row.get("note")))
                throw QualityAccess.conflict("Classification is unchanged");
            jdbc.update("""
                UPDATE source_classifications SET source_type=?, provenance_level=?, note=?, classified_by=?,
                  classified_at=CURRENT_TIMESTAMP, version=version+1 WHERE source_id=?
                """, body.sourceType(), body.provenanceLevel(), note, reviewer.id(), id);
            change(id, reviewer.id(), (String) row.get("source_type"), (String) row.get("provenance_level"), body, reason);
        }
        return load(id);
    }

    private void change(Long source, Long reviewer, String previousType, String previousLevel, ClassificationRequest body, String reason) {
        jdbc.update("""
            INSERT INTO source_classification_changes(source_id,changed_by,previous_type,previous_level,new_type,new_level,reason)
            VALUES (?,?,?,?,?,?,?)
            """, source, reviewer, previousType, previousLevel, body.sourceType(), body.provenanceLevel(), reason);
    }

    private SourceProvenance load(Long id) {
        var rows = jdbc.queryForList(REPORT + """
            SELECT report.*, m.retrieved_on, m.license, c.note, c.classified_at, c.version, c.classified_by, u.display_name
            FROM report LEFT JOIN source_metadata m ON m.source_id=report.id
            LEFT JOIN source_classifications c ON c.source_id=report.id
            LEFT JOIN app_users u ON u.id=c.classified_by WHERE report.id=?
            """, id);
        if (rows.isEmpty()) throw QualityAccess.notFound("Source not found");
        var row = rows.getFirst();
        Classification classification = row.get("source_type") == null ? null : new Classification(
                (String) row.get("source_type"), (String) row.get("provenance_level"), (String) row.get("note"),
                new Person(((Number) row.get("classified_by")).longValue(), (String) row.get("display_name")),
                time(row.get("classified_at")), ((Number) row.get("version")).longValue());
        Map<String, Long> usage = new LinkedHashMap<>();
        String usageSql = "SELECT " + String.join(", ", USAGE.entrySet().stream()
                .map(entry -> "(SELECT count(*) FROM " + entry.getValue() + " WHERE "
                        + column(entry.getValue()) + "=?) AS \"" + entry.getKey() + "\"")
                .toList());
        Object[] usageArgs = new Object[USAGE.size()];
        Arrays.fill(usageArgs, id);
        Map<String, Object> usageRow = jdbc.queryForMap(usageSql, usageArgs);
        for (String key : USAGE.keySet()) {
            usage.put(key, ((Number) usageRow.get(key)).longValue());
        }
        var history = jdbc.query("""
            SELECT h.*, u.display_name FROM source_classification_changes h JOIN app_users u ON u.id=h.changed_by
            WHERE h.source_id=? ORDER BY h.id DESC
            """, CHANGE_MAPPER, id);
        java.sql.Date retrieved = (java.sql.Date) row.get("retrieved_on");
        return new SourceProvenance(id, (String) row.get("title"), (String) row.get("publisher"), (String) row.get("url"),
                (Integer) row.get("published_year"), retrieved == null ? null : retrieved.toLocalDate(),
                (String) row.get("license"), classification, issues(row.get("issues")), usage, history);
    }

    private static String usageSum() {
        return String.join(" + ", USAGE.values().stream()
                .map(table -> "(SELECT count(*) FROM " + table + " u WHERE u." + column(table) + "=report.id)").toList());
    }
    private static String column(String table) { return table.equals("edit_requests") ? "evidence_source_id" : "source_id"; }

    static List<String> issues(Object array) {
        try {
            Object value = array instanceof java.sql.Array sql ? sql.getArray() : array;
            return value == null ? List.of() : Arrays.stream((Object[]) value).map(String::valueOf).toList();
        } catch (java.sql.SQLException ex) { throw new IllegalStateException(ex); }
    }
    static OffsetDateTime time(Object value) {
        return value == null ? null : value instanceof OffsetDateTime time ? time
                : ((java.sql.Timestamp) value).toInstant().atOffset(java.time.ZoneOffset.UTC);
    }
    private static String clean(String value) { return com.group11.qaryati.common.InputSanitizer.trimToNull(value); }

    private static final RowMapper<ClassificationChange> CHANGE_MAPPER = (rs, _) -> new ClassificationChange(rs.getLong("id"),
            rs.getString("previous_type"), rs.getString("previous_level"), rs.getString("new_type"), rs.getString("new_level"),
            rs.getString("reason"), new Person(rs.getLong("changed_by"), rs.getString("display_name")),
            rs.getObject("changed_at", OffsetDateTime.class));
}
