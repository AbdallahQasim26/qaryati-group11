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
<<<<<<< HEAD
import com.group11.qaryati.review.strategy.FactPublicationStrategy;
=======
import com.group11.qaryati.review.EditDtos.VillageDraft;
>>>>>>> refs/remotes/origin/main

/**
 * Coordinates contribution submission, review queues, and approval publication across
 * specialized access-guard, query-repository, village-identity, and fact-strategy collaborators.
 */
@Service
public class EditRequestService {

    private final JdbcTemplate jdbc;
    private final FactProposalService facts;
    private final EvidenceService evidence;
<<<<<<< HEAD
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
=======
    private final jakarta.validation.Validator validator;
    private final com.group11.qaryati.quality.ConflictDetectionService conflicts;

    public EditRequestService(JdbcTemplate jdbc, FactProposalService facts, EvidenceService evidence,
            jakarta.validation.Validator validator, com.group11.qaryati.quality.ConflictDetectionService conflicts) {
>>>>>>> refs/remotes/origin/main
        this.jdbc = jdbc;
        this.facts = facts;
        this.evidence = evidence;
        this.conflicts = conflicts;
<<<<<<< HEAD
        this.guard = guard;
        this.queries = queries;
        this.villageProposals = villageProposals;
        this.events = events;
        this.factStrategies = strategies.stream()
                .collect(Collectors.toUnmodifiableMap(
                        s -> s.category().toUpperCase(Locale.ROOT),
                        Function.identity()));
=======
>>>>>>> refs/remotes/origin/main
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
<<<<<<< HEAD

        LockedRequest request = queries.lockForReview(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        if (!"PENDING".equals(request.status())) {
=======
        List<LockedRequest> found = jdbc.query("""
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
                """, (rs, _) -> new LockedRequest(rs.getLong("id"),
                rs.getObject("village_id", Long.class), rs.getLong("editor_id"),
                rs.getString("change_type"), rs.getString("status"),
                rs.getString("base_hash"), rs.getString("name_ar"), rs.getString("name_en"),
                rs.getString("governorate"), rs.getString("latitude"),
                rs.getString("longitude"), rs.getString("location_description"),
                rs.getString("name_origin"),
                rs.getString("historical_district"), rs.getString("historical_status"),
                rs.getString("locality_type"),
                rs.getString("category"),rs.getObject("evidence_source_id",Long.class),
                rs.getString("evidence_note")), requestId);
        if (found.isEmpty()) {
            throw new ResourceNotFoundException("Request not found");
        }
        LockedRequest r = found.get(0);
        if (!r.status().equals("PENDING")) {
>>>>>>> refs/remotes/origin/main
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
<<<<<<< HEAD
=======
            if ("VILLAGE".equals(r.category()) && ((r.latitude()==null)!=(r.longitude()==null))) {
                throw EvidenceService.bad("Latitude and longitude must be supplied together");
            }
            Long source=r.sourceId();
            if (source==null) {
                source=evidence.resolve(reviewEvidence);
                jdbc.update("UPDATE edit_requests SET evidence_source_id=?,evidence_note=? WHERE id=?",source,reviewEvidence.note().trim(),r.id());
            } else {
                if(reviewEvidence!=null) throw EvidenceService.bad("Evidence already recorded; review the submitted source");
                evidence.resolve(new EditDtos.Evidence(source,null,null,null,null,r.evidenceNote()));
            }
            FactProposalService.Published publication;
            if (!"VILLAGE".equals(r.category())) {
                publication = facts.publish(r.id(), r.category(), villageId, source, r.baseHash());
            } else {
            VillageDraft draft=villageDraft(r);
            validate(draft);
            boolean historicalLocality = historicalWithoutGovernorate(villageId)
                    || (r.historicalDistrict() != null && !r.historicalDistrict().isBlank()
                        && r.historicalStatus() != null && List.of("HISTORICAL", "DEPOPULATED", "DESTROYED").contains(r.historicalStatus()));
            if ((r.governorate()==null || r.governorate().isBlank()) && !historicalLocality) {
                throw new ValidationException("Missing governorate without a documented historical locality");
            }
            if (r.type().equals("UPDATE")) {
                // Different proposals can target the same village. Lock that row before
                // comparing its snapshot, so only one concurrent approval can publish.
                var hashes = jdbc.queryForList(
                        "SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id = ? FOR UPDATE",
                        String.class, villageId);
                String currentHash = hashes.isEmpty() ? null : hashes.get(0);
                if (currentHash == null || !currentHash.equals(r.baseHash())) {
                    throw new ConflictException(
                            "Village changed after the request was submitted");
                }
            }
            String before=villageId==null?null:jdbc.queryForObject("SELECT to_jsonb(v)::text FROM villages v WHERE id=?",String.class,villageId);
            if (r.type().equals("UPDATE") && matchesVillage(villageData(draft,EvidenceService.clean(r.governorate())),villageId)) {
                throw new ConflictException("Proposal does not change the village");
            }
            if (r.type().equals("CREATE")) {
                villageId = jdbc.queryForObject("""
                    INSERT INTO villages(name_ar, name_en, governorate, latitude,
                                         longitude, location_description, name_origin)
                    VALUES (?, ?, ?, CAST(? AS NUMERIC), CAST(? AS NUMERIC), ?, ?)
                    RETURNING id
                    """, Long.class, r.nameAr(), r.nameEn(), r.governorate(),
                    r.latitude(), r.longitude(), r.locationDescription(), r.nameOrigin());
                jdbc.update("UPDATE edit_requests SET village_id = ? WHERE id = ?",
                        villageId, r.id());
                if (r.historicalDistrict() != null || r.historicalStatus() != null || r.localityType() != null) {
                    String status = r.historicalStatus() != null ? r.historicalStatus() : (r.historicalDistrict() != null ? "HISTORICAL" : "UNKNOWN");
                    jdbc.update("""
                        INSERT INTO locality_metadata(village_id, locality_type, historical_status, historical_district, verified_on, identity_source_id, classification_source_id)
                        VALUES (?, ?, ?, ?, CURRENT_DATE, ?, ?)
                        ON CONFLICT (village_id) DO UPDATE
                        SET locality_type = EXCLUDED.locality_type,
                            historical_status = EXCLUDED.historical_status,
                            historical_district = EXCLUDED.historical_district,
                            verified_on = EXCLUDED.verified_on,
                            classification_source_id = EXCLUDED.classification_source_id
                        """, villageId, r.localityType(), status, r.historicalDistrict(), source, source);
                }
            } else if (r.type().equals("UPDATE")) {
                int updated = jdbc.update("""
                    UPDATE villages
                    SET name_ar = ?, name_en = ?, governorate = ?,
                        latitude = CAST(? AS NUMERIC), longitude = CAST(? AS NUMERIC),
                        location_description = ?, name_origin = ?
                    WHERE id = ?
                    """, r.nameAr(), r.nameEn(), r.governorate(),
                    r.latitude(), r.longitude(), r.locationDescription(),
                    r.nameOrigin(), villageId);
                if (updated != 1) {
                    throw new ConflictException("Village no longer exists");
                }
                if (r.historicalDistrict() != null || r.historicalStatus() != null || r.localityType() != null) {
                    String status = r.historicalStatus() != null ? r.historicalStatus() : (r.historicalDistrict() != null ? "HISTORICAL" : "UNKNOWN");
                    jdbc.update("""
                        INSERT INTO locality_metadata(village_id, locality_type, historical_status, historical_district, verified_on, identity_source_id, classification_source_id)
                        VALUES (?, ?, ?, ?, CURRENT_DATE, ?, ?)
                        ON CONFLICT (village_id) DO UPDATE
                        SET locality_type = COALESCE(EXCLUDED.locality_type, locality_metadata.locality_type),
                            historical_status = CASE WHEN EXCLUDED.historical_status != 'UNKNOWN' THEN EXCLUDED.historical_status ELSE locality_metadata.historical_status END,
                            historical_district = COALESCE(EXCLUDED.historical_district, locality_metadata.historical_district),
                            verified_on = EXCLUDED.verified_on,
                            classification_source_id = EXCLUDED.classification_source_id
                        """, villageId, r.localityType(), status, r.historicalDistrict(), source, source);
                }
            } else {
                throw new ValidationException("Unsupported type");
            }
            updateVillageNames(villageId, r.nameAr(), r.nameEn(), source);
            publication=new FactProposalService.Published(villageId,before,
                jdbc.queryForObject("SELECT to_jsonb(v)::text FROM villages v WHERE id=?",String.class,villageId));
            }
            jdbc.update("""
                INSERT INTO village_sources(village_id,source_id,reference_note) VALUES (?,?,?)
                ON CONFLICT(village_id,source_id) DO NOTHING
                """,villageId,source,"Published by contribution #"+r.id());
            jdbc.update("""
                INSERT INTO contribution_publications(request_id,village_id,category,record_id,source_id,before_data,after_data)
                VALUES (?,?,?,?,?,CAST(? AS JSONB),CAST(? AS JSONB))
                """,r.id(),villageId,r.category(),publication.recordId(),source,publication.before(),publication.after());
            // Flags any disagreement this publication creates, for a person to review. Writes flags only.
            conflicts.detectAfterPublication(villageId);
>>>>>>> refs/remotes/origin/main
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
<<<<<<< HEAD
=======

    private void requireCaller(Long id) {
        if (!caller().id().equals(id)) throw new ForbiddenOperationException("Access denied");
    }

    private void requireReadRole(ApiPrincipal principal,String... allowed) {
        var roles=jdbc.queryForList("SELECT role FROM app_users WHERE id=? AND active",String.class,principal.id());
        if (roles.isEmpty() || !List.of(allowed).contains(roles.getFirst())) {
            throw new ForbiddenOperationException("Access denied");
        }
    }

    private record LockedRequest(Long id, Long villageId, Long editorId,
            String type, String status, String baseHash, String nameAr, String nameEn,
            String governorate, String latitude, String longitude,
            String locationDescription, String nameOrigin,
            String historicalDistrict, String historicalStatus, String localityType,
            String category, Long sourceId, String evidenceNote) { }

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

    private static final RowMapper<VillageDraft> DRAFT_MAPPER = (rs, _) -> new VillageDraft(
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
                    rs.getObject("reviewer_id", Long.class), rs.getString("reviewer_name"),rs.getString("category"),rs.getObject("evidence_source_id",Long.class));
        }
    };
>>>>>>> refs/remotes/origin/main
}
