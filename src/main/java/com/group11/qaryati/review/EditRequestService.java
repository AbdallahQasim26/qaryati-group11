package com.group11.qaryati.review;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.group11.qaryati.common.ListQuery;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.review.EditDtos.RequestItem;
import com.group11.qaryati.review.EditDtos.SubmitRequest;
import com.group11.qaryati.review.EditDtos.VillageDraft;
import com.group11.qaryati.review.strategy.FactPublicationStrategy;

/**
 * Service managing locality drafts, fact proposals, review decisions, and publication.
 * Refactored using Strategy Pattern for fact publication lifecycle by AliFoq.
 * @author AliFoq
 */
@Service
public class EditRequestService {
    private final JdbcTemplate jdbc;
    private final FactProposalService facts;
    private final EvidenceService evidence;
    private final jakarta.validation.Validator validator;
    private final com.group11.qaryati.quality.ConflictDetectionService conflicts;
    private final Map<String, FactPublicationStrategy> factStrategies;

    public EditRequestService(JdbcTemplate jdbc, FactProposalService facts, EvidenceService evidence,
            jakarta.validation.Validator validator, com.group11.qaryati.quality.ConflictDetectionService conflicts,
            List<FactPublicationStrategy> strategies) {
        this.jdbc = jdbc;
        this.facts = facts;
        this.evidence = evidence;
        this.validator = validator;
        this.conflicts = conflicts;
        this.factStrategies = strategies.stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                        s -> s.category().toUpperCase(Locale.ROOT),
                        java.util.function.Function.identity()
                ));
    }

    @Transactional
    @PreAuthorize("hasAnyRole('VISITOR','EDITOR','VERIFIER','ADMIN')")
    public Long submit(SubmitRequest body, ApiPrincipal editor) {
        String role=requireCurrentRole(editor, "VISITOR", "EDITOR", "VERIFIER", "ADMIN");
        validate(body);
        // Keep legacy editor/admin draft clients compatible. Community accounts
        // always provide evidence; submitting never grants publication authority.
        if (body.evidence()==null && !List.of("EDITOR","ADMIN").contains(role)) {
            throw EvidenceService.bad("Traceable evidence and a claim-specific note are required");
        }
        String type = body.changeType().trim().toUpperCase(Locale.ROOT);
        if (body.fact()!=null) return submitFact(body,editor,type);
        if (body.draft()==null || body.targetRecordId()!=null) {
            throw EvidenceService.bad("A village proposal requires draft and cannot target a fact record");
        }
        if (!type.equals("CREATE") && !type.equals("UPDATE")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Only CREATE and UPDATE are supported for now");
        }
        if (type.equals("CREATE") && (body.villageId() != null || body.baseHash() != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "CREATE cannot have villageId or baseHash");
        }
        if (type.equals("UPDATE") && body.villageId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "UPDATE requires villageId");
        }
        VillageDraft d = body.draft();
        if ((d.latitude() == null) != (d.longitude() == null)) {
            throw EvidenceService.bad("Latitude and longitude must be supplied together");
        }
        String baseHash = null;
        if (type.equals("UPDATE")) {
            var hashes = jdbc.queryForList(
                    "SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id = ? FOR UPDATE",
                    String.class, body.villageId());
            if (hashes.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Village not found");
            baseHash = hashes.get(0);
            if (body.baseHash() != null && !body.baseHash().equals(baseHash)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Village changed before the proposal was submitted");
            }
        }
        String governorate=d.governorate()==null?null:d.governorate().trim();
        String historicalDistrict=EvidenceService.clean(d.historicalDistrict());
        String historicalStatus=d.historicalStatus()==null?null:d.historicalStatus().trim().toUpperCase(Locale.ROOT);
        boolean isHistoricalLocality = (historicalDistrict!=null && !historicalDistrict.isEmpty()
                && historicalStatus!=null && List.of("HISTORICAL","DEPOPULATED","DESTROYED").contains(historicalStatus))
                || (type.equals("UPDATE") && historicalWithoutGovernorate(body.villageId()));
        if (governorate==null || governorate.isEmpty()) {
            if (!isHistoricalLocality) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Governorate is required for current localities and new proposals");
            }
            governorate=null;
        }
        String data=villageData(d,governorate);
        if (type.equals("CREATE")) {
            lockCreation(data);
            rejectPublishedCreation(data);
        } else if (matchesVillage(data,body.villageId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Proposal does not change the village");
        }
        String key=FactProposalService.sha256("VILLAGE|"+type+"|"+body.villageId()+"|"+data);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM edit_requests WHERE editor_id=? AND status='PENDING'
                  AND (submission_key=? OR (category='VILLAGE' AND change_type=?
                    AND village_id IS NOT DISTINCT FROM CAST(? AS BIGINT) AND %s=CAST(? AS JSONB))))
                """.formatted(PENDING_VILLAGE_DATA),Boolean.class,editor.id(),key,type,body.villageId(),data))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"An identical contribution is already pending");
        }
        Long source=body.evidence()==null?null:evidence.resolve(body.evidence());
        return jdbc.queryForObject("""
                INSERT INTO edit_requests(village_id, editor_id, change_type, base_hash, evidence_source_id, evidence_note, proposed_data, submission_key)
                VALUES (?, ?, ?, ?, ?, ?, CAST(? AS JSONB), ?)
                RETURNING id
                """, Long.class, body.villageId(), editor.id(), type, baseHash, source,
                body.evidence()==null?null:body.evidence().note().trim(),
                data,key);
    }

    /**
     * Serializes village draft data with normalized attributes including historical classification.
     * @author AliFoq
     */
    private String villageData(VillageDraft draft,String governorate) {
        // Use the published coordinate precision for fingerprints and creation locks,
        // including legacy requests whose JSON numbers have a different scale.
        return jdbc.queryForObject("""
                SELECT jsonb_build_object(
                    'nameAr', CAST(? AS TEXT), 'nameEn', CAST(? AS TEXT), 'governorate', CAST(? AS TEXT),
                    'latitude', CAST(? AS NUMERIC(9,6)), 'longitude', CAST(? AS NUMERIC(9,6)),
                    'locationDescription', CAST(? AS TEXT), 'nameOrigin', CAST(? AS TEXT),
                    'historicalDistrict', CAST(? AS TEXT), 'historicalStatus', CAST(? AS TEXT),
                    'localityType', CAST(? AS TEXT))::text
                """,String.class,draft.nameAr().trim(),EvidenceService.clean(draft.nameEn()),governorate,
                draft.latitude(),draft.longitude(),EvidenceService.clean(draft.locationDescription()),EvidenceService.clean(draft.nameOrigin()),
                EvidenceService.clean(draft.historicalDistrict()),EvidenceService.clean(draft.historicalStatus()),EvidenceService.clean(draft.localityType()));
    }

    private VillageDraft villageDraft(LockedRequest request) {
        return new VillageDraft(request.nameAr(),request.nameEn(),request.governorate(),
                request.latitude()==null?null:new java.math.BigDecimal(request.latitude()),
                request.longitude()==null?null:new java.math.BigDecimal(request.longitude()),
                request.locationDescription(),request.nameOrigin(),
                request.historicalDistrict(),request.historicalStatus(),request.localityType());
    }

    private void lockCreation(String data) {
        // There is no village row to lock yet. Only identical complete drafts share
        // this transaction lock; a name alone never identifies or merges a locality.
        jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?,71312))",data);
    }

    private boolean matchesVillage(String data,Long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id WHERE v.id=? AND "
                +VILLAGE_DATA+"=CAST(? AS JSONB))",Boolean.class,id,data));
    }

    private void rejectPublishedCreation(String data) {
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id WHERE "
                +VILLAGE_DATA+"=CAST(? AS JSONB))",Boolean.class,data))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"An identical village is already published; use its villageId");
        }
    }

    private static final String VILLAGE_DATA = """
            jsonb_build_object('nameAr',btrim(v.name_ar),'nameEn',nullif(btrim(v.name_en),''),'governorate',nullif(btrim(v.governorate),''),
                'latitude',v.latitude,'longitude',v.longitude,
                'locationDescription',nullif(btrim(v.location_description),''),'nameOrigin',nullif(btrim(v.name_origin),''),
                'historicalDistrict',nullif(btrim(m.historical_district),''),
                'historicalStatus',nullif(btrim(m.historical_status),''),
                'localityType',nullif(btrim(m.locality_type),''))
            """;

    private static final String PENDING_VILLAGE_DATA = """
            jsonb_build_object('nameAr',btrim(proposed_data->>'nameAr'),
                'nameEn',nullif(btrim(proposed_data->>'nameEn'),''),
                'governorate',nullif(btrim(proposed_data->>'governorate'),''),
                'latitude',CAST(proposed_data->>'latitude' AS NUMERIC(9,6)),
                'longitude',CAST(proposed_data->>'longitude' AS NUMERIC(9,6)),
                'locationDescription',nullif(btrim(proposed_data->>'locationDescription'),''),
                'nameOrigin',nullif(btrim(proposed_data->>'nameOrigin'),''),
                'historicalDistrict',nullif(btrim(proposed_data->>'historicalDistrict'),''),
                'historicalStatus',nullif(btrim(proposed_data->>'historicalStatus'),''),
                'localityType',nullif(btrim(proposed_data->>'localityType'),''))
            """;

    private Long submitFact(SubmitRequest body, ApiPrincipal editor, String type) {
        facts.lockVillage(body.villageId());
        Long source=evidence.resolve(body.evidence());
        var prepared=facts.prepare(body,source);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM edit_requests WHERE editor_id=? AND submission_key=? AND status='PENDING')",
                Boolean.class,editor.id(),prepared.key()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"An identical contribution is already pending");
        }
        Long id=jdbc.queryForObject("""
            INSERT INTO edit_requests(village_id,editor_id,change_type,base_hash,proposed_data,
                category,evidence_source_id,evidence_note,submission_key)
            VALUES (?,?,?,?,'{}'::jsonb,?,?,?,?) RETURNING id
            """,Long.class,body.villageId(),editor.id(),type,prepared.baseline(),prepared.category(),source,
                body.evidence().note().trim(),prepared.key());
        facts.store(id,body);
        return id;
    }

    private void validate(Object body) {
        var errors=validator.validate(body);
        if(!errors.isEmpty()) throw EvidenceService.bad("Invalid contribution: "+errors.iterator().next().getPropertyPath());
    }

    @PreAuthorize("isAuthenticated()")
    public List<RequestItem> mine(Long editorId, int page, int size) {
        requireCaller(editorId);
        validatePage(page, size);
        return jdbc.query(QUERY + " WHERE r.editor_id = ? ORDER BY r.id DESC LIMIT ? OFFSET ?",
                REQUEST_MAPPER, editorId, size, (long) page * size);
    }

    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public List<RequestItem> pending(int page, int size) {
        requireReadRole(caller(),"VERIFIER","ADMIN");
        validatePage(page, size);
        return jdbc.query(QUERY + " WHERE r.status = 'PENDING' ORDER BY r.id LIMIT ? OFFSET ?",
                REQUEST_MAPPER, size, (long) page * size);
    }

    private void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page or size (1-100)");
        }
    }

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    @PreAuthorize("hasRole('ADMIN')")
    public EditDtos.RequestPage adminSearch(String status,Long village,Long contributor,String q,String sort,int page,int size) {
        requireReadRole(caller(),"ADMIN"); validatePage(page,size);
        String order=ListQuery.orderBy(sort,Map.of("id","r.id","createdAt","r.created_at","status","r.status"),"r.id");
        var args=new java.util.ArrayList<Object>(); String where=" WHERE true";
        if(status!=null && !status.isBlank()) {
            status=status.trim().toUpperCase(Locale.ROOT);
            if(!List.of("PENDING","APPROVED","REJECTED").contains(status)) throw EvidenceService.bad("Invalid status");
            where+=" AND r.status=?";args.add(status);
        }
        if(village!=null) { if(village<1) throw EvidenceService.bad("Invalid village ID");where+=" AND r.village_id=?";args.add(village); }
        if(contributor!=null) { if(contributor<1) throw EvidenceService.bad("Invalid contributor ID");where+=" AND r.editor_id=?";args.add(contributor); }
        String search=ListQuery.search(q);
        String countFrom=" FROM edit_requests r";
        String villageJoin="";
        if (!search.isEmpty()) {
            villageJoin=" LEFT JOIN villages v ON v.id=r.village_id";
            countFrom+=" JOIN app_users u ON u.id=r.editor_id"+villageJoin;
            where+=" AND concat_ws(' ',u.display_name,v.name_ar,v.name_en,r.proposed_data->>'nameAr',r.proposed_data->>'nameEn') ILIKE ? ESCAPE '!'";
            args.add(ListQuery.like(search));
        }
        long total=jdbc.queryForObject("SELECT count(*)"+countFrom+where,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        var items=jdbc.query(QUERY+villageJoin+where+order+" LIMIT ? OFFSET ?",REQUEST_MAPPER,args.toArray());
        long pages=(total+size-1)/size;
        return new EditDtos.RequestPage(items,page,size,total,pages,page==0,(long)page+1>=pages);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    @PreAuthorize("isAuthenticated()")
    public EditDtos.RequestDetail detail(Long id, ApiPrincipal principal) {
        requireCaller(principal.id());
        var items = jdbc.query(QUERY + " WHERE r.id = ?", REQUEST_MAPPER, id);
        if (items.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Request not found");
        var item = items.get(0);
        if (!item.editorId().equals(principal.id())) requireReadRole(principal,"VERIFIER","ADMIN");
        var publication=jdbc.queryForList("SELECT category,record_id,source_id,before_data::text AS before_data,after_data::text AS after_data,published_at FROM contribution_publications WHERE request_id=?",id);
        if (!"VILLAGE".equals(item.category())) {
            Long target=facts.target(id,item.category());
            String baseline=jdbc.queryForObject("SELECT base_hash FROM edit_requests WHERE id=?",String.class,id);
            return new EditDtos.RequestDetail(item,null,null,"PENDING".equals(item.status()) && facts.stale(id,item.category(),item.villageId(),baseline),
                facts.proposed(id,item.category()),target,baseline,evidence.get(id),facts.current(item.category(),item.villageId(),target),
                publication.isEmpty()?null:publication.getFirst());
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
            null,null,jdbc.queryForObject("SELECT base_hash FROM edit_requests WHERE id=?",String.class,id),evidence.get(id),null,
            publication.isEmpty()?null:publication.getFirst());
    }

    @Transactional
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public RequestItem review(Long requestId, String decisionInput,
            String comment, ApiPrincipal reviewer) {
        return review(requestId,decisionInput,comment,reviewer,null);
    }

    @Transactional
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public RequestItem review(Long requestId, String decisionInput,
            String comment, ApiPrincipal reviewer, EditDtos.Evidence reviewEvidence) {
        requireCurrentRole(reviewer, "VERIFIER", "ADMIN");
        validate(new EditDtos.ReviewRequest(decisionInput,comment,reviewEvidence));
        String decision = decisionInput.trim().toUpperCase(Locale.ROOT);
        if (!decision.equals("APPROVED") && !decision.equals("REJECTED")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid decision");
        }
        if (decision.equals("REJECTED") && (comment == null || comment.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rejection requires a reason");
        }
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
                """, (rs, i) -> new LockedRequest(rs.getLong("id"),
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
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Request not found");
        }
        LockedRequest r = found.get(0);
        if (!r.status().equals("PENDING")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Request already reviewed");
        }
        if (r.editorId().equals(reviewer.id())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You cannot review your own request");
        }
        if (comment == null || comment.isBlank()) {
            throw EvidenceService.bad("Approval or rejection requires a reason");
        }
        comment=comment.trim();
        Long villageId = r.villageId();
        if (decision.equals("APPROVED")) {
            // Match submission's lock order: locality/creation identity, then source.
            // This also protects older pending requests that have no fingerprint.
            if ("VILLAGE".equals(r.category()) && r.type().equals("CREATE")) {
                VillageDraft draft=villageDraft(r);
                validate(draft);
                String data=villageData(draft,EvidenceService.clean(r.governorate()));
                lockCreation(data);
                rejectPublishedCreation(data);
            } else {
                facts.lockVillage(villageId);
            }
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
                FactPublicationStrategy strategy = factStrategies.get(r.category());
                if (strategy != null) {
                    var draft = strategy.getProposed(r.id());
                    publication = strategy.publish(r.id(), villageId, source, r.baseHash(), draft);
                } else {
                    publication = facts.publish(r.id(), r.category(), villageId, source, r.baseHash());
                }
            } else {
            VillageDraft draft=villageDraft(r);
            validate(draft);
            boolean historicalLocality = historicalWithoutGovernorate(villageId)
                    || (r.historicalDistrict() != null && !r.historicalDistrict().isBlank()
                        && r.historicalStatus() != null && List.of("HISTORICAL", "DEPOPULATED", "DESTROYED").contains(r.historicalStatus()));
            if ((r.governorate()==null || r.governorate().isBlank()) && !historicalLocality) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Missing governorate without a documented historical locality");
            }
            if (r.type().equals("UPDATE")) {
                // Different proposals can target the same village. Lock that row before
                // comparing its snapshot, so only one concurrent approval can publish.
                var hashes = jdbc.queryForList(
                        "SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id = ? FOR UPDATE",
                        String.class, villageId);
                String currentHash = hashes.isEmpty() ? null : hashes.get(0);
                if (currentHash == null || !currentHash.equals(r.baseHash())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Village changed after the request was submitted");
                }
            }
            String before=villageId==null?null:jdbc.queryForObject("SELECT to_jsonb(v)::text FROM villages v WHERE id=?",String.class,villageId);
            if (r.type().equals("UPDATE") && matchesVillage(villageData(draft,EvidenceService.clean(r.governorate())),villageId)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,"Proposal does not change the village");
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
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Village no longer exists");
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
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported type");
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
        }
        jdbc.update("UPDATE edit_requests SET status = ? WHERE id = ?", decision, r.id());
        jdbc.update("""
                INSERT INTO edit_reviews(request_id, reviewer_id, decision, comment)
                VALUES (?, ?, ?, ?)
                """, r.id(), reviewer.id(), decision, comment);
        return jdbc.query(QUERY + " WHERE r.id = ?", REQUEST_MAPPER, r.id()).get(0);
    }

    private boolean historicalWithoutGovernorate(Long villageId) {
        return villageId!=null && Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM villages v JOIN locality_metadata m ON m.village_id=v.id
              WHERE v.id=? AND v.governorate IS NULL AND m.historical_district IS NOT NULL
                AND m.historical_status IN ('HISTORICAL','DEPOPULATED','DESTROYED'))
            """,Boolean.class,villageId));
    }

    private void updateVillageNames(Long villageId, String arabicName, String englishName, Long source) {
        // Keep the old Arabic name as a former name when a change is approved.
        jdbc.update("""
                INSERT INTO village_names(village_id, name, language_code, name_kind, source_id)
                SELECT village_id, name, 'ar', 'FORMER', source_id
                FROM village_names
                WHERE village_id = ? AND language_code = 'ar'
                  AND name_kind = 'CURRENT' AND name <> ?
                ON CONFLICT DO NOTHING
                """, villageId, arabicName);
        jdbc.update("""
                DELETE FROM village_names
                WHERE village_id = ? AND language_code = 'ar' AND name_kind = 'CURRENT'
                  AND name <> ?
                """, villageId, arabicName);
        jdbc.update("""
                INSERT INTO village_names(village_id, name, language_code, name_kind, source_id)
                VALUES (?, ?, 'ar', 'CURRENT', ?) ON CONFLICT(village_id,name,language_code,name_kind)
                DO UPDATE SET source_id=COALESCE(village_names.source_id,EXCLUDED.source_id)
                """, villageId, arabicName, source);
        if (englishName != null && !englishName.isBlank()) {
            jdbc.update("""
                INSERT INTO village_names(village_id, name, language_code, name_kind, source_id)
                VALUES (?, ?, 'en', 'TRANSLITERATION', ?) ON CONFLICT(village_id,name,language_code,name_kind)
                DO UPDATE SET source_id=COALESCE(village_names.source_id,EXCLUDED.source_id)
                """, villageId, englishName.trim(), source);
        }
    }

    private String requireCurrentRole(ApiPrincipal principal, String... allowed) {
        requireCaller(principal.id());
        // Hold the role stable until this transaction finishes. Authentication may
        // have happened before a concurrent administrator revoked the permission.
        var roles = jdbc.queryForList("SELECT role FROM app_users WHERE id = ? AND active FOR SHARE",
                String.class, principal.id());
        if (roles.isEmpty() || !List.of(allowed).contains(roles.get(0))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
        }
        return roles.getFirst();
    }

    private ApiPrincipal caller() {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if (authentication==null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof ApiPrincipal principal)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Access denied");
        }
        return principal;
    }

    private void requireCaller(Long id) {
        if (!caller().id().equals(id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Access denied");
    }

    private void requireReadRole(ApiPrincipal principal,String... allowed) {
        var roles=jdbc.queryForList("SELECT role FROM app_users WHERE id=? AND active",String.class,principal.id());
        if (roles.isEmpty() || !List.of(allowed).contains(roles.getFirst())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Access denied");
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
                    rs.getObject("reviewer_id", Long.class), rs.getString("reviewer_name"),rs.getString("category"),rs.getObject("evidence_source_id",Long.class));
        }
    };
}
