package com.group11.qaryati.quality;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.group11.qaryati.quality.QualityDtos.*;

/**
 * Read-only history of approved changes to a locality, assembled from the review workflow's own
 * records: the request, its review, the publication snapshot and the evidence. Nothing is written.
 */
@Service
@PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
public class LocalityVersionService {
    static final Set<String> CATEGORIES = Set.of("VILLAGE", "POPULATION", "HISTORY", "LANDMARK", "ALTERNATIVE_NAME", "AGRICULTURE", "FACILITY");

    // The version number counts every approval of the same record, before any filter is applied.
    private static final String VERSIONS = """
        WITH approved AS (
          SELECT r.id AS request_id, r.category, r.change_type, coalesce(p.village_id, r.village_id) AS village_id,
            p.record_id, r.created_at AS submitted_at, rv.reviewed_at, p.published_at,
            r.editor_id, eu.display_name AS editor_name, rv.reviewer_id, ru.display_name AS reviewer_name,
            rv.comment, r.evidence_note, s.id AS source_id, s.title, s.publisher, s.url, s.published_year,
            c.source_type, c.provenance_level, p.before_data::text AS before_text, p.after_data::text AS after_text,
            CASE WHEN p.record_id IS NULL THEN NULL ELSE
              row_number() OVER (PARTITION BY r.category, p.record_id ORDER BY rv.reviewed_at, r.id) END AS version
          FROM edit_requests r
          JOIN edit_reviews rv ON rv.request_id = r.id AND rv.decision = 'APPROVED'
          JOIN app_users eu ON eu.id = r.editor_id
          JOIN app_users ru ON ru.id = rv.reviewer_id
          LEFT JOIN contribution_publications p ON p.request_id = r.id
          LEFT JOIN sources s ON s.id = coalesce(p.source_id, r.evidence_source_id)
          LEFT JOIN source_classifications c ON c.source_id = s.id
          WHERE coalesce(p.village_id, r.village_id) = ?
        )
        """;

    private final JdbcTemplate jdbc;
    private final QualityAccess access;
    private final JsonMapper json;

    public LocalityVersionService(JdbcTemplate jdbc, QualityAccess access) {
        this(jdbc, access, JsonMapper.builder().build());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public LocalityVersionService(JdbcTemplate jdbc, QualityAccess access, JsonMapper json) {
        this.jdbc = jdbc;
        this.access = access;
        this.json = json != null ? json : JsonMapper.builder().build();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<Version> versions(Long village, String category, Long record, int page, int size) {
        access.requireReviewer();
        QualityAccess.validatePage(page, size);
        category = QualityAccess.option(category, CATEGORIES, "category");
        if (record != null && (record < 1 || category.isEmpty())) throw QualityAccess.bad("recordId needs a category and a positive ID");
        if (jdbc.queryForList("SELECT id FROM villages WHERE id=?", Long.class, village).isEmpty())
            throw QualityAccess.notFound("Village not found");
        List<Object> args = new ArrayList<>(List.of(village));
        String where = " WHERE true";
        if (!category.isEmpty()) { where += " AND category=?"; args.add(category); }
        if (record != null) { where += " AND record_id=?"; args.add(record); }
        long total = jdbc.queryForObject(VERSIONS + " SELECT count(*) FROM approved" + where, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        var rows = jdbc.query(VERSIONS + " SELECT * FROM approved" + where + " ORDER BY reviewed_at DESC, request_id DESC LIMIT ? OFFSET ?",
                (rs, _) -> {
                    String after = rs.getString("after_text");
                    Long source = rs.getObject("source_id", Long.class);
                    return new Version(rs.getLong("request_id"), rs.getString("category"), rs.getString("change_type"),
                            rs.getObject("record_id", Long.class), rs.getObject("version", Long.class),
                            new Person(rs.getLong("editor_id"), rs.getString("editor_name")),
                            new Person(rs.getLong("reviewer_id"), rs.getString("reviewer_name")),
                            rs.getObject("submitted_at", OffsetDateTime.class),
                            SourceProvenanceService.time(rs.getTimestamp("reviewed_at")),
                            rs.getObject("published_at", OffsetDateTime.class), rs.getString("comment"),
                            source == null ? null : new Evidence(source, rs.getString("title"), rs.getString("publisher"),
                                    rs.getString("url"), rs.getObject("published_year", Integer.class), rs.getString("source_type"),
                                    rs.getString("provenance_level"), rs.getString("evidence_note")),
                            // Approvals from before snapshots existed are listed without inventing one.
                            after != null, tree(rs.getString("before_text")), tree(after));
                }, args.toArray());
        return Page.of(rows, page, size, total);
    }

    private JsonNode tree(String text) { return text == null ? null : json.readTree(text); }
}
