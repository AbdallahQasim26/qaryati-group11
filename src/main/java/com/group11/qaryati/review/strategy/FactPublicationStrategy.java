package com.group11.qaryati.review.strategy;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.RowMapper;
import com.group11.qaryati.review.EditDtos.FactDraft;
import com.group11.qaryati.review.FactProposalService.Published;
import com.group11.qaryati.review.FactProposalService.PublishedFact;

/**
 * Strategy interface defining the publication, validation, and conflict detection lifecycle
 * for typed Palestinian locality fact contributions.
 * Implements the Strategy Pattern adhering to the Open/Closed Principle (OCP)
 * and Single Responsibility Principle (SRP).
 * 
 * @author AliFoq
 */
public interface FactPublicationStrategy {

    /**
     * Unique category identifier (e.g. POPULATION, HISTORY, LANDMARK, ALTERNATIVE_NAME, AGRICULTURE, FACILITY).
     */
    String category();

    /**
     * Class of FactDraft handled by this strategy.
     */
    Class<? extends FactDraft> draftType();

    /**
     * Name of the target relational table storing published facts.
     */
    String targetTable();

    /**
     * Name of the staging table storing submitted fact proposals.
     */
    String proposalTable();

    /**
     * List of columns mapped between proposal and published fact tables.
     */
    List<String> proposalColumns();

    /**
     * Subset of columns participating in duplicate and conflict detection.
     */
    List<String> conflictColumns();

    /**
     * Extracts values from the concrete draft corresponding to {@link #proposalColumns()}.
     */
    List<Object> extractValues(FactDraft draft);

    /**
     * Maps a database row from the target or proposal table into the concrete FactDraft.
     */
    RowMapper<FactDraft> rowMapper();

    /**
     * Validates domain constraints on the draft (e.g. future years, projection flags).
     */
    void validateDraft(FactDraft draft);

    /**
     * Enforces domain preconditions and identity protections (e.g. preventing canonical name collisions).
     */
    void protectPreconditions(Long villageId, Long targetId, FactDraft draft);

    /**
     * Checks whether an identical or conflicting fact already exists for this locality and source.
     */
    void checkConflicts(Long villageId, Long targetId, FactDraft draft, Long sourceId);

    /**
     * Checks whether the draft values match the current published fact values.
     */
    boolean sameValues(FactDraft draft, Long sourceId, Map<String, Object> current);

    /**
     * Publishes (inserts new or updates existing) fact into the target relational table.
     */
    Published publish(Long requestId, Long villageId, Long sourceId, String baseHash, FactDraft draft);

    /**
     * Staging insertion into the proposal table for this fact.
     */
    void storeProposal(Long requestId, Long targetId, FactDraft draft);

    /**
     * Retrieves the proposed draft from the proposal table for the given request ID.
     */
    FactDraft getProposed(Long requestId);

    /**
     * Retrieves the target record ID from the proposal table, or null if ADD_FACT.
     */
    Long getTargetRecordId(Long requestId);

    /**
     * Inspects a published fact row and computes its MD5 baseline hash.
     */
    PublishedFact inspect(Long villageId, Long recordId);

    /**
     * Fetches current published fact attributes as a map.
     */
    Map<String, Object> getCurrent(Long villageId, Long targetId);

    /**
     * Verifies whether the published fact has changed since the baseline hash was captured.
     */
    boolean isStale(Long requestId, Long villageId, String baseline);

    /**
     * Computes the current MD5 hash of the published record.
     */
    String computeHash(Long villageId, Long targetId);

    /**
     * Captures a JSON snapshot of the published record.
     */
    String snapshot(Long villageId, Long targetId);
}
