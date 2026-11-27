package com.group11.qaryati.review.strategy;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.review.EditDtos.FactDraft;
import com.group11.qaryati.review.EvidenceService;
import com.group11.qaryati.review.FactProposalService.Published;
import com.group11.qaryati.review.FactProposalService.PublishedFact;

/**
 * Abstract base class providing common database operations, duplicate detection,
 * and concurrency safeguards for fact publication strategies.
 * 
 * @author AliFoq
 */
public abstract class AbstractFactPublicationStrategy implements FactPublicationStrategy {

    protected final JdbcTemplate jdbc;

    protected AbstractFactPublicationStrategy(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void validateDraft(FactDraft draft) {
        // Default no-op. Subclasses override if specific domain rules apply.
    }

    @Override
    public void protectPreconditions(Long villageId, Long targetId, FactDraft draft) {
        // Default no-op. Subclasses override (e.g. canonical name collision prevention).
    }

    /**
     * Returns the set of conflict column names that require text normalization (via qaryati_normalize).
     */
    protected Set<String> normalizedColumns() {
        return Set.of();
    }

    @Override
    public void checkConflicts(Long villageId, Long targetId, FactDraft draft, Long sourceId) {
        var values = extractValues(draft);
        List<Object> args = new ArrayList<>();
        args.add(villageId);
        List<String> clauses = new ArrayList<>();
        Set<String> normalized = normalizedColumns();

        for (String column : conflictColumns()) {
            Object value = column.equals("source_id") ? sourceId : values.get(proposalColumns().indexOf(column));
            if (normalized.contains(column)) {
                clauses.add("qaryati_normalize(" + column + ")=qaryati_normalize(?)");
            } else {
                clauses.add(column + " IS NOT DISTINCT FROM ?");
            }
            args.add(value);
        }
        if (targetId != null) {
            clauses.add("id<>?");
            args.add(targetId);
        }

        var existing = jdbc.queryForList(
                "SELECT id, source_id, " + String.join(", ", proposalColumns()) + " FROM " + targetTable()
                        + " WHERE village_id=? AND " + String.join(" AND ", clauses),
                args.toArray());

        if (!existing.isEmpty()) {
            boolean same = sameValues(draft, sourceId, existing.getFirst());
            throw new ConflictException(
                    same ? "Fact is already published"
                         : "Conflicting fact exists for this source and observation; propose a correction");
        }
    }

    @Override
    public boolean sameValues(FactDraft draft, Long sourceId, Map<String, Object> current) {
        if (current == null) return false;
        var values = extractValues(draft);
        for (int i = 0; i < proposalColumns().size(); i++) {
            if (!Objects.equals(values.get(i), current.get(proposalColumns().get(i)))) {
                return false;
            }
        }
        return Objects.equals(sourceId, current.get("source_id"));
    }

    @Override
    public Published publish(Long requestId, Long villageId, Long sourceId, String baseHash, FactDraft draft) {
        validateDraft(draft);
        Long target = getTargetRecordId(requestId);
        String before = null;
        if (target != null) {
            if (!Objects.equals(baseHash, computeHash(villageId, target))) {
                throw new ConflictException("Published fact changed after submission");
            }
            before = snapshot(villageId, target);
        }

        protectPreconditions(villageId, target, draft);
        checkConflicts(villageId, target, draft, sourceId);

        List<Object> values = new ArrayList<>(extractValues(draft));
        values.add(sourceId);
        Long record;

        if (target == null) {
            values.add(villageId);
            record = jdbc.queryForObject(
                    "INSERT INTO " + targetTable() + "(" + String.join(",", proposalColumns()) + ",source_id,village_id) VALUES ("
                            + placeholders(values.size()) + ") RETURNING id",
                    Long.class, values.toArray());
        } else {
            String set = String.join(",", proposalColumns().stream().map(c -> c + "=?").toList()) + ",source_id=?";
            values.add(target);
            values.add(villageId);
            int changed = jdbc.update("UPDATE " + targetTable() + " SET " + set + " WHERE id=? AND village_id=?", values.toArray());
            if (changed != 1) {
                throw new ConflictException("Published fact no longer exists");
            }
            record = target;
        }

        return new Published(record, before, snapshot(villageId, record));
    }

    @Override
    public void storeProposal(Long requestId, Long targetId, FactDraft draft) {
        List<Object> values = new ArrayList<>();
        values.add(requestId);
        values.add(targetId);
        values.addAll(extractValues(draft));
        jdbc.update("INSERT INTO " + proposalTable() + "(request_id,target_id," + String.join(",", proposalColumns()) + ") VALUES ("
                + placeholders(values.size()) + ")", values.toArray());
    }

    @Override
    public FactDraft getProposed(Long requestId) {
        return jdbc.queryForObject(
                "SELECT " + String.join(", ", proposalColumns()) + " FROM " + proposalTable() + " WHERE request_id=?",
                rowMapper(), requestId);
    }

    @Override
    public Long getTargetRecordId(Long requestId) {
        return jdbc.queryForObject("SELECT target_id FROM " + proposalTable() + " WHERE request_id=?", Long.class, requestId);
    }

    @Override
    public PublishedFact inspect(Long villageId, Long recordId) {
        String cols = String.join(", ", proposalColumns().stream().map(c -> "t." + c).toList());
        var rows = jdbc.query(
                "SELECT t.id, t.village_id, t.source_id, " + cols + ", md5(to_jsonb(t)::text) AS baseline FROM "
                        + targetTable() + " t WHERE t.village_id=? AND t.id=?",
                (rs, rowNum) -> new PublishedFact(villageId, category(), recordId, rs.getObject("source_id", Long.class),
                        rowMapper().mapRow(rs, rowNum), rs.getString("baseline")),
                villageId, recordId);
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("Published fact not found in target village");
        }
        return rows.getFirst();
    }

    @Override
    public Map<String, Object> getCurrent(Long villageId, Long targetId) {
        if (targetId == null) return null;
        String cols = String.join(", ", proposalColumns());
        var rows = jdbc.queryForList(
                "SELECT id, village_id, source_id, " + cols + " FROM " + targetTable() + " WHERE id=? AND village_id=?",
                targetId, villageId);
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("Published fact not found in target village");
        }
        return rows.getFirst();
    }

    @Override
    public boolean isStale(Long requestId, Long villageId, String baseline) {
        Long target = getTargetRecordId(requestId);
        if (target == null) return false;
        var hashes = jdbc.queryForList(
                "SELECT md5(to_jsonb(t)::text) FROM " + targetTable() + " t WHERE id=? AND village_id=?",
                String.class, target, villageId);
        return hashes.isEmpty() || !Objects.equals(baseline, hashes.getFirst());
    }

    @Override
    public String computeHash(Long villageId, Long targetId) {
        var hashes = jdbc.queryForList(
                "SELECT md5(to_jsonb(t)::text) FROM " + targetTable() + " t WHERE id=? AND village_id=? FOR UPDATE",
                String.class, targetId, villageId);
        if (hashes.isEmpty()) {
            throw new ResourceNotFoundException("Published fact not found in target village");
        }
        return hashes.getFirst();
    }

    @Override
    public String snapshot(Long villageId, Long targetId) {
        var rows = jdbc.queryForList(
                "SELECT to_jsonb(t)::text FROM " + targetTable() + " t WHERE id=? AND village_id=?",
                String.class, targetId, villageId);
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("Published fact not found in target village");
        }
        return rows.getFirst();
    }

    protected static String placeholders(int n) {
        return String.join(",", Collections.nCopies(n, "?"));
    }

    protected static String clean(String s) {
        return EvidenceService.clean(s);
    }
}
