package com.group11.qaryati.review.strategy;

import java.util.List;
import org.springframework.jdbc.core.RowMapper;
import com.group11.qaryati.review.EditDtos.FactDraft;
import com.group11.qaryati.review.FactProposalService.Published;

/**
 * Write and publication strategy for typed Palestinian locality fact contributions (OCP/ISP),
 * extending {@link FactInspector} with validation, conflict checking, staging, and publication.
 *
 * @author AliFoq
 */
public interface FactPublicationStrategy extends FactInspector {

    String targetTable();

    String proposalTable();

    List<String> proposalColumns();

    List<String> conflictColumns();

    List<Object> extractValues(FactDraft draft);

    RowMapper<FactDraft> rowMapper();

    void validateDraft(FactDraft draft);

    void protectPreconditions(Long villageId, Long targetId, FactDraft draft);

    void checkConflicts(Long villageId, Long targetId, FactDraft draft, Long sourceId);

    boolean sameValues(FactDraft draft, Long sourceId, java.util.Map<String, Object> current);

    Published publish(Long requestId, Long villageId, Long sourceId, String baseHash, FactDraft draft);

    void storeProposal(Long requestId, Long targetId, FactDraft draft);

    String computeHash(Long villageId, Long targetId);

    String snapshot(Long villageId, Long targetId);
}
