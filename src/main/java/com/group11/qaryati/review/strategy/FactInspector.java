package com.group11.qaryati.review.strategy;

import java.util.Map;
import com.group11.qaryati.review.EditDtos.FactDraft;
import com.group11.qaryati.review.FactProposalService.PublishedFact;

/**
 * Segregated read-only inspection contract for typed locality fact proposals and baselines (ISP).
 */
public interface FactInspector {

    /** Unique category identifier (e.g. POPULATION, HISTORY, LANDMARK, ALTERNATIVE_NAME, AGRICULTURE, FACILITY). */
    String category();

    /** Concrete {@link FactDraft} subtype handled by this category. */
    Class<? extends FactDraft> draftType();

    /** Retrieves the proposed draft from the staging table for the given request ID. */
    FactDraft getProposed(Long requestId);

    /** Retrieves the target record ID from the staging table, or {@code null} for ADD_FACT. */
    Long getTargetRecordId(Long requestId);

    /** Inspects a published fact row and computes its MD5 baseline hash. */
    PublishedFact inspect(Long villageId, Long recordId);

    /** Fetches current published fact attributes as a map. */
    Map<String, Object> getCurrent(Long villageId, Long targetId);

    /** Verifies whether the published fact has changed since {@code baseline} was captured. */
    boolean isStale(Long requestId, Long villageId, String baseline);
}
