package com.group11.qaryati.review;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.common.ListQuery;
import com.group11.qaryati.common.PageValidation;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.review.EditDtos.RequestItem;
import com.group11.qaryati.review.EditDtos.VillageDraft;

/**
 * SQL query and persistence helper for contribution queues, review locks, and publication tracking.
 */
@Component
public class ContributionQueryRepository {

    public record LockedRequest(Long id, Long villageId, Long editorId,
            String type, String status, String baseHash, String nameAr, String nameEn,
            String governorate, String latitude, String longitude,
            String locationDescription, String nameOrigin,
            String historicalDistrict, String historicalStatus, String localityType,
            String category, Long sourceId, String evidenceNote) {
    }

    private static final String QUERY = """
            SELECT r.id, r.village_id, r.editor_id, u.display_name AS editor_name,
                   r.change_type, r.status, r.created_at,
                   r.proposed_data ->> 'nameAr' AS proposed_name,
                   rv.decision, rv.comment, rv.reviewed_at, rv.reviewer_id,
                   reviewer.display_name AS reviewer_name, r.category, r.evidence_source_id
            FROM edit_requests r
            JOIN app_users u ON u.id = r.editor_id
            LEFT JOIN edit_reviews rv ON rv.request_id = r.id
            LEFT JOIN app_users reviewer ON reviewer.id = rv.reviewer_id
            """;

    private static final RowMapper<VillageDraft> DRAFT_MAPPER = (rs, i) -> new VillageDraft(
            rs.getString("name_ar"), rs.getString("name_en"), rs.getString("governorate"),
            rs.getBigDecimal("latitude"), rs.getBigDecimal("longitude"),
            rs.getString("location_description"), rs.getString("name_origin"),
            rs.getString("historical_district"), rs.getString("historical_status"),
            rs.getString("locality_type"));

    private static final RowMapper<RequestItem> REQUEST_MAPPER = new RowMapper<>() {
        @Override
        public RequestItem mapRow(ResultSet rs, int rowNum) throws SQLException {
            java.sql.Timestamp reviewed = rs.getTimestamp("reviewed_at");
            return new RequestItem(rs.getLong("id"), rs.getObject("village_id", Long.class),
                    rs.getLong("editor_id"), rs.getString("editor_name"),
                    rs.getString("change_type"), rs.getString("status"),
                    rs.getString("proposed_name"),
                    rs.getObject("created_at", java.time.OffsetDateTime.class),
                    rs.getString("decision"), rs.getString("comment"),
                    reviewed == null ? null : reviewed.toInstant().atOffset(java.time.ZoneOffset.UTC),
                    rs.getObject("reviewer_id", Long.class), rs.getString("reviewer_name"),
                    rs.getString("category"), rs.getObject("evidence_source_id", Long.class));
        }
    };

    private final JdbcTemplate jdbc;
    private final FactProposalService facts;
    private final EvidenceService evidence;

    public ContributionQueryRepository(JdbcTemplate jdbc, FactProposalService facts, EvidenceService evidence) {
        this.jdbc = jdbc;
        this.facts = facts;
        this.evidence = evidence;
    }

    public List<RequestItem> findMine(Long editorId, int page, int size) {
        PageValidation.validatePage(page, size);
        return jdbc.query(QUERY + " WHERE r.editor_id = ? ORDER BY r.id DESC LIMIT ? OFFSET ?",
                REQUEST_MAPPER, editorId, size, (long) page * size);
    }

    public List<RequestItem> findPending(int page, int size) {
        PageValidation.validatePage(page, size);
        return jdbc.query(QUERY + " WHERE r.status = 'PENDING' ORDER BY r.id LIMIT ? OFFSET ?",
                REQUEST_MAPPER, size, (long) page * size);
    }

    public EditDtos.RequestPage adminSearch(String status, Long village, Long contributor, String q,
            String sort, int page, int size) {
        PageValidation.validatePage(page, size);
        String order = ListQuery.orderBy(sort, Map.of("id", "r.id", "createdAt", "r.created_at", "status", "r.status"), "r.id");
        var args = new java.util.ArrayList<Object>();
        String where = " WHERE true";
        if (status != null && !status.isBlank()) {
            status = status.trim().toUpperCase(Locale.ROOT);
            if (!List.of("PENDING", "APPROVED", "REJECTED").contains(status)) {
                throw EvidenceService.bad("Invalid status");
            }
            where += " AND r.status=?";
            args.add(status);
        }
        if (village != null) {
            if (village < 1) throw EvidenceService.bad("Invalid village ID");
            where += " AND r.village_id=?";
            args.add(village);
        }
        if (contributor != null) {
            if (contributor < 1) throw EvidenceService.bad("Invalid contributor ID");
            where += " AND r.editor_id=?";
            args.add(contributor);
        }
        String search = ListQuery.search(q);
        String countFrom = " FROM edit_requests r";
        String villageJoin = "";
        if (!search.isEmpty()) {
            villageJoin = " LEFT JOIN villages v ON v.id=r.village_id";
            countFrom += " JOIN app_users u ON u.id=r.editor_id" + villageJoin;
            where += " AND concat_ws(' ',u.display_name,v.name_ar,v.name_en,r.proposed_data->>'nameAr',r.proposed_data->>'nameEn') ILIKE ? ESCAPE '!'";
            args.add(ListQuery.like(search));
        }
        long total = jdbc.queryForObject("SELECT count(*)" + countFrom + where, Long.class, args.toArray());
        args.add(size);
        args.add((long) page * size);
        var items = jdbc.query(QUERY + villageJoin + where + order + " LIMIT ? OFFSET ?", REQUEST_MAPPER, args.toArray());
        long pages = (total + size - 1) / size;
        return new EditDtos.RequestPage(items, page, size, total, pages, page == 0, (long) page + 1 >= pages);
    }

    public EditDtos.RequestDetail detail(Long id, ApiPrincipal principal, ContributionAccessGuard guard) {
        var items = jdbc.query(QUERY + " WHERE r.id = ?", REQUEST_MAPPER, id);
        if (items.isEmpty()) throw new ResourceNotFoundException("Request not found");
        var item = items.get(0);
        if (!item.editorId().equals(principal.id())) guard.requireReadRole(principal, "VERIFIER", "ADMIN");
        var publication = jdbc.queryForList(
                "SELECT category,record_id,source_id,before_data::text AS before_data,after_data::text AS after_data,published_at FROM contribution_publications WHERE request_id=?",
                id);
        if (!"VILLAGE".equals(item.category())) {
            Long target = facts.target(id, item.category());
            String baseline = jdbc.queryForObject("SELECT base_hash FROM edit_requests WHERE id=?", String.class, id);
            return new EditDtos.RequestDetail(item, null, null,
                    "PENDING".equals(item.status()) && facts.stale(id, item.category(), item.villageId(), baseline),
                    facts.proposed(id, item.category()), target, baseline, evidence.get(id),
                    facts.current(item.category(), item.villageId(), target),
                    publication.isEmpty() ? null : publication.getFirst());
        }
        VillageDraft proposed = jdbc.queryForObject("""
                SELECT proposed_data ->> 'nameAr' AS name_ar, proposed_data ->> 'nameEn' AS name_en,
                    proposed_data ->> 'governorate' AS governorate,
                    CAST(proposed_data ->> 'latitude' AS NUMERIC) AS latitude,
                    CAST(proposed_data ->> 'longitude' AS NUMERIC) AS longitude,
                    proposed_data ->> 'locationDescription' AS location_description,
                    proposed_data ->> 'nameOrigin' AS name_origin,
                    proposed_data ->> 'historicalDistrict' AS historical_district,
                    proposed_data ->> 'historicalStatus' AS historical_status,
                    proposed_data ->> 'localityType' AS locality_type
                FROM edit_requests WHERE id = ?
                """, DRAFT_MAPPER, id);
        var current = item.villageId() == null ? List.<VillageDraft>of() : jdbc.query("""
                SELECT v.name_ar, v.name_en, v.governorate, v.latitude, v.longitude,
                       v.location_description, v.name_origin,
                       m.historical_district, m.historical_status, m.locality_type
                FROM villages v
                LEFT JOIN locality_metadata m ON m.village_id = v.id
                WHERE v.id = ?
                """, DRAFT_MAPPER, item.villageId());
        boolean conflict = false;
        if ("UPDATE".equals(item.changeType()) && "PENDING".equals(item.status())) {
            conflict = current.isEmpty() || Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT r.base_hash IS DISTINCT FROM md5(to_jsonb(v)::text)
                    FROM edit_requests r JOIN villages v ON v.id = r.village_id WHERE r.id = ?
                    """, Boolean.class, id));
        }
        return new EditDtos.RequestDetail(item, proposed, current.isEmpty() ? null : current.get(0), conflict,
                null, null, jdbc.queryForObject("SELECT base_hash FROM edit_requests WHERE id=?", String.class, id),
                evidence.get(id), null, publication.isEmpty() ? null : publication.getFirst());
    }

    public Optional<LockedRequest> lockForReview(Long requestId) {
        return jdbc.query("""
                SELECT id, village_id, editor_id, change_type, status, base_hash, category, evidence_source_id, evidence_note,
                       proposed_data ->> 'nameAr' AS name_ar,
                       proposed_data ->> 'nameEn' AS name_en,
                       proposed_data ->> 'governorate' AS governorate,
                       proposed_data ->> 'latitude' AS latitude,
                       proposed_data ->> 'longitude' AS longitude,
                       proposed_data ->> 'locationDescription' AS location_description,
                       proposed_data ->> 'nameOrigin' AS name_origin,
                       proposed_data ->> 'historicalDistrict' AS historical_district,
                       proposed_data ->> 'historicalStatus' AS historical_status,
                       proposed_data ->> 'localityType' AS locality_type
                FROM edit_requests WHERE id = ? FOR UPDATE
                """, (rs, i) -> new LockedRequest(rs.getLong("id"),
                rs.getObject("village_id", Long.class), rs.getLong("editor_id"),
                rs.getString("change_type"), rs.getString("status"),
                rs.getString("base_hash"), rs.getString("name_ar"), rs.getString("name_en"),
                rs.getString("governorate"), rs.getString("latitude"),
                rs.getString("longitude"), rs.getString("location_description"),
                rs.getString("name_origin"),
                rs.getString("historical_district"), rs.getString("historical_status"),
                rs.getString("locality_type"),
                rs.getString("category"), rs.getObject("evidence_source_id", Long.class),
                rs.getString("evidence_note")), requestId).stream().findFirst();
    }

    public RequestItem findById(Long requestId) {
        return jdbc.query(QUERY + " WHERE r.id = ?", REQUEST_MAPPER, requestId).getFirst();
    }

    public void attachEvidence(Long requestId, Long sourceId, String evidenceNote) {
        jdbc.update("UPDATE edit_requests SET evidence_source_id=?,evidence_note=? WHERE id=?",
                sourceId, evidenceNote, requestId);
    }

    public void recordPublicationAndReview(Long requestId, Long villageId, String category, Long recordId,
            Long sourceId, String beforeData, String afterData) {
        jdbc.update("""
                INSERT INTO village_sources(village_id,source_id,reference_note) VALUES (?,?,?)
                ON CONFLICT(village_id,source_id) DO NOTHING
                """, villageId, sourceId, "Published by contribution #" + requestId);
        jdbc.update("""
                INSERT INTO contribution_publications(request_id,village_id,category,record_id,source_id,before_data,after_data)
                VALUES (?,?,?,?,?,CAST(? AS JSONB),CAST(? AS JSONB))
                """, requestId, villageId, category, recordId, sourceId, beforeData, afterData);
    }

    public void finalizeReview(Long requestId, String decision, Long reviewerId, String comment) {
        jdbc.update("UPDATE edit_requests SET status = ? WHERE id = ?", decision, requestId);
        jdbc.update("""
                INSERT INTO edit_reviews(request_id, reviewer_id, decision, comment)
                VALUES (?, ?, ?, ?)
                """, requestId, reviewerId, decision, comment);
    }
}
