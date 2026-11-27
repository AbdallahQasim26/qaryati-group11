package com.group11.qaryati.quality;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import com.group11.qaryati.quality.QualityDtos.*;
import com.group11.qaryati.review.EditDtos;
import com.group11.qaryati.review.FactProposalService;

/**
 * Finds published facts that disagree with each other and flags them for a person to review.
 * Uses per-village advisory locking and village-scoped CTE branches so concurrent approvals
 * across distinct localities never serialize behind a global lock or scan unrelated rows.
 */
@Service
public class ConflictDetectionService {
    static final Set<String> STATUSES = Set.of("OPEN", "DISMISSED", "CORRECTION_REQUESTED", "OBSOLETE");
    static final Set<String> CATEGORIES = Set.of("POPULATION", "HISTORY", "LANDMARK");
    private static final String UNRESOLVED = "('OPEN','CORRECTION_REQUESTED')";
    private static final String LIVE = "('OPEN','DISMISSED','CORRECTION_REQUESTED')";

    @FunctionalInterface
    private interface ProposalConflictFinder {
        List<ConflictingRecord> find(Long villageId, EditDtos.FactDraft draft, Long targetId);
    }

    private static final String FLAG_QUERY = """
        SELECT f.*, f.details::text AS details_text, v.name_ar, u.display_name AS reviewer_name
        FROM fact_conflict_flags f JOIN villages v ON v.id=f.village_id
        LEFT JOIN app_users u ON u.id=f.reviewed_by
        """;

    private final JdbcTemplate jdbc;
    private final QualityAccess access;
    private final FactProposalService facts;
    private final JsonMapper json;
    private final Map<String, ProposalConflictFinder> proposalFinders;

    public ConflictDetectionService(JdbcTemplate jdbc, QualityAccess access, FactProposalService facts) {
        this(jdbc, access, facts, JsonMapper.builder().build());
    }

    @Autowired
    public ConflictDetectionService(JdbcTemplate jdbc, QualityAccess access, FactProposalService facts, JsonMapper json) {
        this.jdbc = jdbc;
        this.access = access;
        this.facts = facts;
        this.json = json != null ? json : JsonMapper.builder().build();
        this.proposalFinders = Map.of(
                "POPULATION", this::findPopulationConflicts,
                "HISTORY", this::findHistoryConflicts,
                "LANDMARK", this::findLandmarkConflicts);
    }

    @Transactional
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public ScanResult scan(Long village) {
        access.requireCurrentReviewer();
        if (village != null && jdbc.queryForList("SELECT id FROM villages WHERE id=?", Long.class, village).isEmpty())
            throw QualityAccess.notFound("Village not found");
        return detect(village);
    }

    /**
     * Called inside the review transaction after an approval publishes, so a newly published
     * disagreement is flagged at once. It writes flags only and never blocks or alters the approval.
     */
    @Transactional
    public ScanResult detectAfterPublication(Long village) {
        return detect(village);
    }

    private ScanResult detect(Long village) {
        if (village != null) {
            jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended('qaryati-conflict-scan:' || ?, 0))",
                    village.toString());
        } else {
            jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended('qaryati-conflict-scan', 0))");
        }

        boolean scoped = village != null;
        String whereVillage = scoped ? " WHERE village_id = ? " : "";
        String andVillage = scoped ? " AND village_id = ? " : "";
        String andFlagVillage = scoped ? " AND f.village_id = ? " : "";
        Object[] args = scoped ? new Object[]{village, village, village, village} : new Object[0];

        String writableScanSql = """
                WITH found AS (
                  SELECT village_id, 'POPULATION' AS category, 'POPULATION_VALUE_DISAGREEMENT' AS conflict_type,
                    array_agg(id ORDER BY id) AS record_ids,
                    jsonb_build_object('referenceYear', reference_year, 'records', jsonb_agg(jsonb_build_object(
                      'recordId', id, 'populationCount', population_count, 'observationType', observation_type,
                      'sourceId', source_id) ORDER BY id)) AS details
                  FROM village_population
                """ + whereVillage + """
                  GROUP BY village_id, reference_year
                  HAVING count(DISTINCT population_count) > 1
                  UNION ALL
                  SELECT village_id, 'HISTORY', 'HISTORY_DATE_DISAGREEMENT', array_agg(id ORDER BY id),
                    jsonb_build_object('title', min(title), 'records', jsonb_agg(jsonb_build_object(
                      'recordId', id, 'eventYear', event_year, 'title', title, 'sourceId', source_id) ORDER BY id))
                  FROM village_history_events
                  WHERE event_year IS NOT NULL
                """ + andVillage + """
                  GROUP BY village_id, qaryati_normalize(title) HAVING count(DISTINCT event_year) > 1
                  UNION ALL
                  SELECT village_id, 'LANDMARK', 'LANDMARK_CATEGORY_DISAGREEMENT', array_agg(id ORDER BY id),
                    jsonb_build_object('name', min(name), 'records', jsonb_agg(jsonb_build_object(
                      'recordId', id, 'category', category, 'name', name, 'sourceId', source_id) ORDER BY id))
                  FROM village_landmarks
                """ + whereVillage + """
                  GROUP BY village_id, qaryati_normalize(name)
                  HAVING count(DISTINCT lower(btrim(category))) > 1
                ), detected AS (
                  SELECT found.*, encode(sha256(convert_to(conflict_type || ':' || village_id || ':' || details::text, 'UTF8')), 'hex') AS fingerprint
                  FROM found
                ), upserted AS (
                  INSERT INTO fact_conflict_flags(village_id, category, conflict_type, record_ids, details, fingerprint)
                  SELECT village_id, category, conflict_type, record_ids, details, fingerprint FROM detected
                  ON CONFLICT (fingerprint) WHERE status IN\s""" + LIVE + """
                  DO UPDATE SET last_detected_at = CURRENT_TIMESTAMP
                  RETURNING (xmax = 0) AS inserted
                ), obsoleted AS (
                  UPDATE fact_conflict_flags f SET status = 'OBSOLETE', obsolete_at = CURRENT_TIMESTAMP
                  WHERE f.status IN\s""" + UNRESOLVED + andFlagVillage + """
                    AND NOT EXISTS (SELECT 1 FROM detected d WHERE d.fingerprint = f.fingerprint)
                  RETURNING f.id
                )
                SELECT
                  (SELECT count(*) FROM detected) AS detected_count,
                  (SELECT count(*) FROM upserted WHERE inserted) AS created_count,
                  (SELECT count(*) FROM obsoleted) AS obsolete_count
                """;

        long[] counts = jdbc.queryForObject(writableScanSql, (rs, i) -> new long[]{
                rs.getLong("detected_count"),
                rs.getLong("created_count"),
                rs.getLong("obsolete_count")
        }, args);

        long open = jdbc.queryForObject("SELECT count(*) FROM fact_conflict_flags WHERE status='OPEN'", Long.class);
        return new ScanResult(counts[0], counts[1], (int) counts[2], open);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public Page<ConflictFlag> list(String status, String category, Long village, int page, int size) {
        access.requireReviewer();
        QualityAccess.validatePage(page, size);
        status = QualityAccess.option(status, Set.of("OPEN", "DISMISSED", "CORRECTION_REQUESTED", "OBSOLETE", "UNRESOLVED", "ALL"), "status");
        category = QualityAccess.option(category, CATEGORIES, "category");
        if (village != null && village < 1) throw QualityAccess.bad("Invalid village ID");
        List<Object> args = new ArrayList<>();
        String where = " WHERE true";
        // Unresolved is the default: what still needs a person.
        if (status.isEmpty() || status.equals("UNRESOLVED")) where += " AND f.status IN " + UNRESOLVED;
        else if (!status.equals("ALL")) { where += " AND f.status=?"; args.add(status); }
        if (!category.isEmpty()) { where += " AND f.category=?"; args.add(category); }
        if (village != null) { where += " AND f.village_id=?"; args.add(village); }
        long total = jdbc.queryForObject("SELECT count(*) FROM fact_conflict_flags f" + where, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        return Page.of(jdbc.query(FLAG_QUERY + where + " ORDER BY f.id LIMIT ? OFFSET ?", flagMapper(), args.toArray()), page, size, total);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public ConflictFlag get(Long id) {
        access.requireReviewer();
        var rows = jdbc.query(FLAG_QUERY + " WHERE f.id=?", flagMapper(), id);
        if (rows.isEmpty()) throw QualityAccess.notFound("Conflict flag not found");
        return rows.getFirst();
    }

    /** A person's decision about an open flag. Decisions are final and change no published fact. */
    @Transactional
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public ConflictFlag review(Long id, ConflictReview body) {
        var reviewer = access.requireCurrentReviewer();
        var flags = jdbc.queryForList("SELECT status,village_id,category,record_ids FROM fact_conflict_flags WHERE id=? FOR UPDATE", id);
        if (flags.isEmpty()) throw QualityAccess.notFound("Conflict flag not found");
        var flag = flags.getFirst();
        if (!"OPEN".equals(flag.get("status"))) throw QualityAccess.conflict("Only an open conflict can be reviewed");
        Long linked = body.linkedRequestId();
        if (linked != null) {
            if (!"CORRECTION_REQUESTED".equals(body.decision())) throw QualityAccess.bad("Only CORRECTION_REQUESTED can link a request");
            List<Long> records = recordIds(flag.get("record_ids"));
            var request = jdbc.queryForList("SELECT village_id, category, change_type FROM edit_requests WHERE id=?", linked);
            if (request.isEmpty()) throw QualityAccess.notFound("Linked request not found");
            var row = request.getFirst();
            boolean sameFact = flag.get("village_id").equals(row.get("village_id")) && flag.get("category").equals(row.get("category"))
                    && "CORRECT_FACT".equals(row.get("change_type"));
            Long target = sameFact ? facts.target(linked, (String) row.get("category")) : null;
            if (!sameFact || target == null || !records.contains(target))
                throw QualityAccess.bad("Linked request must be a CORRECT_FACT for one of the conflicting records");
        }
        jdbc.update("""
            UPDATE fact_conflict_flags SET status=?, reviewed_by=?, reviewed_at=CURRENT_TIMESTAMP, review_note=?, linked_request_id=?
            WHERE id=?
            """, body.decision(), reviewer.id(), body.note().trim(), linked, id);
        return jdbc.query(FLAG_QUERY + " WHERE f.id=?", flagMapper(), id).getFirst();
    }

    /**
     * What a pending proposal would disagree with if approved. Read-only: approval stays a
     * reviewer's decision under the existing rules.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public ProposalConflicts forRequest(Long requestId) {
        access.requireReviewer();
        var requests = jdbc.queryForList("SELECT village_id,category,status FROM edit_requests WHERE id=?", requestId);
        if (requests.isEmpty()) throw QualityAccess.notFound("Request not found");
        var request = requests.getFirst();
        String category = (String) request.get("category");
        Long village = (Long) request.get("village_id");
        ProposalConflictFinder finder = proposalFinders.get(category);
        if (finder == null) {
            return new ProposalConflicts(requestId, category, (String) request.get("status"), null, List.of(), List.of());
        }
        Long target = facts.target(requestId, category);
<<<<<<< HEAD
        EditDtos.FactDraft proposed = facts.proposed(requestId, category);
        List<ConflictingRecord> records = finder.find(village, proposed, target);
=======
        var proposed = facts.proposed(requestId, category);
        List<ConflictingRecord> records = switch (proposed) {
            case EditDtos.PopulationDraft p -> jdbc.query("""
                SELECT id, population_count, reference_year, observation_type, source_id FROM village_population
                WHERE village_id=? AND reference_year=? AND population_count<>? AND id IS DISTINCT FROM CAST(? AS BIGINT) ORDER BY id
                """, (rs, _) -> new ConflictingRecord(rs.getLong("id"), Map.of("populationCount", rs.getLong("population_count"),
                    "referenceYear", rs.getInt("reference_year"), "observationType", rs.getString("observation_type")),
                    rs.getObject("source_id", Long.class)), village, p.referenceYear(), p.populationCount(), target);
            case EditDtos.HistoryDraft h when h.eventYear() != null -> jdbc.query("""
                SELECT id, event_year, title, source_id FROM village_history_events
                WHERE village_id=? AND qaryati_normalize(title)=qaryati_normalize(?) AND event_year IS NOT NULL
                  AND event_year<>? AND id IS DISTINCT FROM CAST(? AS BIGINT) ORDER BY id
                """, (rs, _) -> new ConflictingRecord(rs.getLong("id"), Map.of("eventYear", rs.getInt("event_year"),
                    "title", rs.getString("title")), rs.getObject("source_id", Long.class)), village, h.title(), h.eventYear(), target);
            case EditDtos.LandmarkDraft l -> jdbc.query("""
                SELECT id, name, category, source_id FROM village_landmarks
                WHERE village_id=? AND qaryati_normalize(name)=qaryati_normalize(?)
                  AND lower(btrim(category))<>lower(btrim(?)) AND id IS DISTINCT FROM CAST(? AS BIGINT) ORDER BY id
                """, (rs, _) -> new ConflictingRecord(rs.getLong("id"), Map.of("name", rs.getString("name"),
                    "category", rs.getString("category")), rs.getObject("source_id", Long.class)), village, l.name(), l.landmarkCategory(), target);
            default -> List.of();
        };
>>>>>>> refs/remotes/origin/main
        var flags = jdbc.query(FLAG_QUERY + " WHERE f.village_id=? AND f.category=? AND f.status IN " + UNRESOLVED
                + " AND (CAST(? AS BIGINT) IS NULL OR CAST(? AS BIGINT) = ANY(f.record_ids)) ORDER BY f.id",
                flagMapper(), village, category, target, target);
        return new ProposalConflicts(requestId, category, (String) request.get("status"), target, records, flags);
    }

    private List<ConflictingRecord> findPopulationConflicts(Long village, EditDtos.FactDraft draft, Long target) {
        EditDtos.PopulationDraft p = (EditDtos.PopulationDraft) draft;
        return jdbc.query("""
                SELECT id, population_count, reference_year, observation_type, source_id FROM village_population
                WHERE village_id=? AND reference_year=? AND population_count<>? AND id IS DISTINCT FROM CAST(? AS BIGINT) ORDER BY id
                """, (rs, i) -> new ConflictingRecord(rs.getLong("id"), Map.of("populationCount", rs.getLong("population_count"),
                        "referenceYear", rs.getInt("reference_year"), "observationType", rs.getString("observation_type")),
                rs.getObject("source_id", Long.class)), village, p.referenceYear(), p.populationCount(), target);
    }

    private List<ConflictingRecord> findHistoryConflicts(Long village, EditDtos.FactDraft draft, Long target) {
        EditDtos.HistoryDraft h = (EditDtos.HistoryDraft) draft;
        if (h.eventYear() == null) {
            return List.of();
        }
        return jdbc.query("""
                SELECT id, event_year, title, source_id FROM village_history_events
                WHERE village_id=? AND qaryati_normalize(title)=qaryati_normalize(?) AND event_year IS NOT NULL
                  AND event_year<>? AND id IS DISTINCT FROM CAST(? AS BIGINT) ORDER BY id
                """, (rs, i) -> new ConflictingRecord(rs.getLong("id"), Map.of("eventYear", rs.getInt("event_year"),
                        "title", rs.getString("title")), rs.getObject("source_id", Long.class)),
                village, h.title(), h.eventYear(), target);
    }

    private List<ConflictingRecord> findLandmarkConflicts(Long village, EditDtos.FactDraft draft, Long target) {
        EditDtos.LandmarkDraft l = (EditDtos.LandmarkDraft) draft;
        return jdbc.query("""
                SELECT id, name, category, source_id FROM village_landmarks
                WHERE village_id=? AND qaryati_normalize(name)=qaryati_normalize(?)
                  AND lower(btrim(category))<>lower(btrim(?)) AND id IS DISTINCT FROM CAST(? AS BIGINT) ORDER BY id
                """, (rs, i) -> new ConflictingRecord(rs.getLong("id"), Map.of("name", rs.getString("name"),
                        "category", rs.getString("category")), rs.getObject("source_id", Long.class)),
                village, l.name(), l.landmarkCategory(), target);
    }

    private RowMapper<ConflictFlag> flagMapper() {
        return (rs, _) -> {
            Long reviewer = rs.getObject("reviewed_by", Long.class);
            return new ConflictFlag(rs.getLong("id"), rs.getLong("village_id"), rs.getString("name_ar"), rs.getString("category"),
                    rs.getString("conflict_type"), recordIds(rs.getArray("record_ids")), json.readTree(rs.getString("details_text")),
                    rs.getString("status"), rs.getObject("detected_at", OffsetDateTime.class), rs.getObject("last_detected_at", OffsetDateTime.class),
                    reviewer == null ? null : new Person(reviewer, rs.getString("reviewer_name")),
                    rs.getObject("reviewed_at", OffsetDateTime.class), rs.getString("review_note"),
                    rs.getObject("linked_request_id", Long.class), rs.getObject("obsolete_at", OffsetDateTime.class));
        };
    }

    static List<Long> recordIds(Object array) {
        try {
            Object value = array instanceof java.sql.Array sql ? sql.getArray() : array;
            return value == null ? List.of() : Arrays.stream((Object[]) value).map(v -> ((Number) v).longValue()).toList();
        } catch (java.sql.SQLException ex) { throw new IllegalStateException(ex); }
    }
}
