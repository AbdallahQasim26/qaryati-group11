package com.group11.qaryati.review;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.ForbiddenOperationException;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.locality.LocalityPublishedEvent;
import com.group11.qaryati.quality.ConflictDetectionService;
import com.group11.qaryati.review.ContributionQueryRepository.LockedRequest;
import com.group11.qaryati.review.EditDtos.RequestItem;
import com.group11.qaryati.review.EditDtos.SubmitRequest;
import com.group11.qaryati.review.strategy.FactPublicationStrategy;

/**
 * Coordinates contribution submission, review queues, and approval publication across
 * specialized access-guard, query-repository, village-identity, and fact-strategy collaborators.
 */
@Service
public class EditRequestService {

    private final JdbcTemplate jdbc;
    private final FactProposalService facts;
    private final EvidenceService evidence;
    private final ConflictDetectionService conflicts;
    private final ContributionAccessGuard guard;
    private final ContributionQueryRepository queries;
    private final VillageIdentityProposalHandler villageProposals;
    private final Map<String, FactPublicationStrategy> factStrategies;
    private final ApplicationEventPublisher events;

    public EditRequestService(
            JdbcTemplate jdbc,
            FactProposalService facts,
            EvidenceService evidence,
            ConflictDetectionService conflicts,
            ContributionAccessGuard guard,
            ContributionQueryRepository queries,
            VillageIdentityProposalHandler villageProposals,
            List<FactPublicationStrategy> strategies,
            ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.facts = facts;
        this.evidence = evidence;
        this.conflicts = conflicts;
        this.guard = guard;
        this.queries = queries;
        this.villageProposals = villageProposals;
        this.events = events;
        this.factStrategies = strategies.stream()
                .collect(Collectors.toUnmodifiableMap(
                        s -> s.category().toUpperCase(Locale.ROOT),
                        Function.identity()));
    }

    @Transactional
    @PreAuthorize("hasAnyRole('VISITOR','EDITOR','VERIFIER','ADMIN')")
    public Long submit(SubmitRequest body, ApiPrincipal editor) {
        String role = guard.requireCurrentRole(editor, "VISITOR", "EDITOR", "VERIFIER", "ADMIN");
        guard.validate(body);
        // Community accounts always supply evidence; submission never grants publication authority.
        if (body.evidence() == null && !List.of("EDITOR", "ADMIN").contains(role)) {
            throw EvidenceService.bad("Traceable evidence and a claim-specific note are required");
        }
        String type = body.changeType().trim().toUpperCase(Locale.ROOT);
        if (body.fact() != null) {
            return submitFact(body, editor, type);
        }
        return villageProposals.submit(body, editor, type);
    }

    @PreAuthorize("isAuthenticated()")
    public List<RequestItem> mine(Long editorId, int page, int size) {
        guard.requireCaller(editorId);
        return queries.findMine(editorId, page, size);
    }

    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public List<RequestItem> pending(int page, int size) {
        guard.requireReadRole(guard.caller(), "VERIFIER", "ADMIN");
        return queries.findPending(page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @PreAuthorize("hasRole('ADMIN')")
    public EditDtos.RequestPage adminSearch(String status, Long village, Long contributor,
            String q, String sort, int page, int size) {
        guard.requireReadRole(guard.caller(), "ADMIN");
        return queries.adminSearch(status, village, contributor, q, sort, page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @PreAuthorize("isAuthenticated()")
    public EditDtos.RequestDetail detail(Long id, ApiPrincipal principal) {
        guard.requireCaller(principal.id());
        return queries.detail(id, principal, guard);
    }

    @Transactional
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public RequestItem review(Long requestId, String decisionInput, String comment, ApiPrincipal reviewer) {
        return review(requestId, decisionInput, comment, reviewer, null);
    }

    @Transactional
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public RequestItem review(Long requestId, String decisionInput, String comment,
            ApiPrincipal reviewer, EditDtos.Evidence reviewEvidence) {
        guard.requireCurrentRole(reviewer, "VERIFIER", "ADMIN");
        guard.validate(new EditDtos.ReviewRequest(decisionInput, comment, reviewEvidence));
        String decision = decisionInput.trim().toUpperCase(Locale.ROOT);
        if (!"APPROVED".equals(decision) && !"REJECTED".equals(decision)) {
            throw new ValidationException("Invalid decision");
        }
        if ("REJECTED".equals(decision) && (comment == null || comment.isBlank())) {
            throw new ValidationException("Rejection requires a reason");
        }

        LockedRequest request = queries.lockForReview(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        if (!"PENDING".equals(request.status())) {
            throw new ConflictException("Request already reviewed");
        }
        if (request.editorId().equals(reviewer.id())) {
            throw new ForbiddenOperationException("You cannot review your own request");
        }
        if (comment == null || comment.isBlank()) {
            throw EvidenceService.bad("Approval or rejection requires a reason");
        }

        if ("APPROVED".equals(decision)) {
            approveAndPublish(request, reviewEvidence);
        }

        queries.finalizeReview(request.id(), decision, reviewer.id(), comment.trim());
        return queries.findById(request.id());
    }

    private Long submitFact(SubmitRequest body, ApiPrincipal editor, String type) {
        facts.lockVillage(body.villageId());
        Long source = evidence.resolve(body.evidence());
        var prepared = facts.prepare(body, source);
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM edit_requests WHERE editor_id=? AND submission_key=? AND status='PENDING')",
                Boolean.class, editor.id(), prepared.key()))) {
            throw new ConflictException("An identical contribution is already pending");
        }
        Long id = jdbc.queryForObject("""
                INSERT INTO edit_requests(village_id,editor_id,change_type,base_hash,proposed_data,
                    category,evidence_source_id,evidence_note,submission_key)
                VALUES (?,?,?,?,'{}'::jsonb,?,?,?,?) RETURNING id
                """, Long.class, body.villageId(), editor.id(), type, prepared.baseline(),
                prepared.category(), source, body.evidence().note().trim(), prepared.key());
        facts.store(id, body);
        return id;
    }

    private void approveAndPublish(LockedRequest request, EditDtos.Evidence reviewEvidence) {
        Long villageId = request.villageId();
        if ("VILLAGE".equals(request.category()) && "CREATE".equals(request.type())) {
            villageProposals.prepareCreationLock(request);
        } else {
            facts.lockVillage(villageId);
        }

        Long source = resolveReviewSource(request, reviewEvidence);
        FactProposalService.Published publication;
        if ("VILLAGE".equals(request.category())) {
            var publishedVillage = villageProposals.publish(request, source);
            villageId = publishedVillage.villageId();
            publication = publishedVillage.published();
        } else {
            FactPublicationStrategy strategy = factStrategies.get(request.category());
            if (strategy != null) {
                var draft = strategy.getProposed(request.id());
                publication = strategy.publish(request.id(), villageId, source, request.baseHash(), draft);
            } else {
                publication = facts.publish(request.id(), request.category(), villageId, source, request.baseHash());
            }
        }

        queries.recordPublicationAndReview(request.id(), villageId, request.category(),
                publication.recordId(), source, publication.before(), publication.after());
        conflicts.detectAfterPublication(villageId);
        if (events != null) {
            events.publishEvent(new LocalityPublishedEvent(villageId));
        }
    }

    private Long resolveReviewSource(LockedRequest request, EditDtos.Evidence reviewEvidence) {
        if (request.sourceId() == null) {
            Long source = evidence.resolve(reviewEvidence);
            queries.attachEvidence(request.id(), source, reviewEvidence.note().trim());
            return source;
        }
        if (reviewEvidence != null) {
            throw EvidenceService.bad("Evidence already recorded; review the submitted source");
        }
        evidence.resolve(new EditDtos.Evidence(request.sourceId(), null, null, null, null, request.evidenceNote()));
        return request.sourceId();
    }
}
