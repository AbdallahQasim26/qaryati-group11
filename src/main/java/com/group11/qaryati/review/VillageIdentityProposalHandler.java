package com.group11.qaryati.review;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.review.ContributionQueryRepository.LockedRequest;
import com.group11.qaryati.review.EditDtos.SubmitRequest;
import com.group11.qaryati.review.EditDtos.VillageDraft;

/**
 * Handles locality identity proposals (CREATE and UPDATE on {@code villages} and {@code locality_metadata}).
 */
@Component
public class VillageIdentityProposalHandler {

    public record PublicationResult(Long villageId, FactProposalService.Published published) {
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

    private final JdbcTemplate jdbc;
    private final EvidenceService evidence;
    private final ContributionAccessGuard guard;

    public VillageIdentityProposalHandler(JdbcTemplate jdbc, EvidenceService evidence, ContributionAccessGuard guard) {
        this.jdbc = jdbc;
        this.evidence = evidence;
        this.guard = guard;
    }

    public Long submit(SubmitRequest body, ApiPrincipal editor, String type) {
        if (body.draft() == null || body.targetRecordId() != null) {
            throw EvidenceService.bad("A village proposal requires draft and cannot target a fact record");
        }
        if (!type.equals("CREATE") && !type.equals("UPDATE")) {
            throw new ValidationException("Only CREATE and UPDATE are supported for now");
        }
        if (type.equals("CREATE") && (body.villageId() != null || body.baseHash() != null)) {
            throw new ValidationException("CREATE cannot have villageId or baseHash");
        }
        if (type.equals("UPDATE") && body.villageId() == null) {
            throw new ValidationException("UPDATE requires villageId");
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
            if (hashes.isEmpty()) throw new ResourceNotFoundException("Village not found");
            baseHash = hashes.get(0);
            if (body.baseHash() != null && !body.baseHash().equals(baseHash)) {
                throw new ConflictException("Village changed before the proposal was submitted");
            }
        }

        String governorate = d.governorate() == null ? null : d.governorate().trim();
        String historicalDistrict = EvidenceService.clean(d.historicalDistrict());
        String historicalStatus = d.historicalStatus() == null ? null : d.historicalStatus().trim().toUpperCase(java.util.Locale.ROOT);
        boolean isHistoricalLocality = (historicalDistrict != null && !historicalDistrict.isEmpty()
                && historicalStatus != null && List.of("HISTORICAL", "DEPOPULATED", "DESTROYED").contains(historicalStatus))
                || (type.equals("UPDATE") && historicalWithoutGovernorate(body.villageId()));
        if (governorate == null || governorate.isEmpty()) {
            if (!isHistoricalLocality) {
                throw new ValidationException("Governorate is required for current localities and new proposals");
            }
            governorate = null;
        }

        String data = villageData(d, governorate);
        if (type.equals("CREATE")) {
            lockCreation(data);
            rejectPublishedCreation(data);
        } else if (matchesVillage(data, body.villageId())) {
            throw new ConflictException("Proposal does not change the village");
        }

        String key = FactProposalService.sha256("VILLAGE|" + type + "|" + body.villageId() + "|" + data);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM edit_requests WHERE editor_id=? AND status='PENDING'
                  AND (submission_key=? OR (category='VILLAGE' AND change_type=?
                    AND village_id IS NOT DISTINCT FROM CAST(? AS BIGINT) AND %s=CAST(? AS JSONB))))
                """.formatted(PENDING_VILLAGE_DATA), Boolean.class, editor.id(), key, type, body.villageId(), data))) {
            throw new ConflictException("An identical contribution is already pending");
        }

        Long source = body.evidence() == null ? null : evidence.resolve(body.evidence());
        return jdbc.queryForObject("""
                INSERT INTO edit_requests(village_id, editor_id, change_type, base_hash, evidence_source_id, evidence_note, proposed_data, submission_key)
                VALUES (?, ?, ?, ?, ?, ?, CAST(? AS JSONB), ?)
                RETURNING id
                """, Long.class, body.villageId(), editor.id(), type, baseHash, source,
                body.evidence() == null ? null : body.evidence().note().trim(), data, key);
    }

    public void prepareCreationLock(LockedRequest r) {
        VillageDraft draft = villageDraft(r);
        guard.validate(draft);
        String data = villageData(draft, EvidenceService.clean(r.governorate()));
        lockCreation(data);
        rejectPublishedCreation(data);
    }

    public PublicationResult publish(LockedRequest r, Long source) {
        if ((r.latitude() == null) != (r.longitude() == null)) {
            throw EvidenceService.bad("Latitude and longitude must be supplied together");
        }
        VillageDraft draft = villageDraft(r);
        guard.validate(draft);
        Long villageId = r.villageId();
        boolean historicalLocality = historicalWithoutGovernorate(villageId)
                || (r.historicalDistrict() != null && !r.historicalDistrict().isBlank()
                    && r.historicalStatus() != null
                    && List.of("HISTORICAL", "DEPOPULATED", "DESTROYED").contains(r.historicalStatus()));
        if ((r.governorate() == null || r.governorate().isBlank()) && !historicalLocality) {
            throw new ValidationException("Missing governorate without a documented historical locality");
        }

        if ("UPDATE".equals(r.type())) {
            var hashes = jdbc.queryForList(
                    "SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id = ? FOR UPDATE",
                    String.class, villageId);
            String currentHash = hashes.isEmpty() ? null : hashes.get(0);
            if (currentHash == null || !currentHash.equals(r.baseHash())) {
                throw new ConflictException("Village changed after the request was submitted");
            }
        }

        String before = villageId == null ? null
                : jdbc.queryForObject("SELECT to_jsonb(v)::text FROM villages v WHERE id=?", String.class, villageId);
        if ("UPDATE".equals(r.type()) && matchesVillage(villageData(draft, EvidenceService.clean(r.governorate())), villageId)) {
            throw new ConflictException("Proposal does not change the village");
        }

        if ("CREATE".equals(r.type())) {
            villageId = insertNewVillage(r, source);
        } else if ("UPDATE".equals(r.type())) {
            updateExistingVillage(r, villageId, source);
        } else {
            throw new ValidationException("Unsupported type");
        }

        updateVillageNames(villageId, r.nameAr(), r.nameEn(), source);
        String after = jdbc.queryForObject("SELECT to_jsonb(v)::text FROM villages v WHERE id=?", String.class, villageId);
        return new PublicationResult(villageId, new FactProposalService.Published(villageId, before, after));
    }

    private Long insertNewVillage(LockedRequest r, Long source) {
        Long villageId = jdbc.queryForObject("""
                INSERT INTO villages(name_ar, name_en, governorate, latitude,
                                     longitude, location_description, name_origin)
                VALUES (?, ?, ?, CAST(? AS NUMERIC), CAST(? AS NUMERIC), ?, ?)
                RETURNING id
                """, Long.class, r.nameAr(), r.nameEn(), r.governorate(),
                r.latitude(), r.longitude(), r.locationDescription(), r.nameOrigin());
        jdbc.update("UPDATE edit_requests SET village_id = ? WHERE id = ?", villageId, r.id());
        upsertLocalityMetadata(villageId, r, source);
        return villageId;
    }

    private void updateExistingVillage(LockedRequest r, Long villageId, Long source) {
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
            throw new ResourceNotFoundException("Village not found");
        }
        upsertLocalityMetadata(villageId, r, source);
    }

    private void upsertLocalityMetadata(Long villageId, LockedRequest r, Long source) {
        if (r.historicalDistrict() == null && r.historicalStatus() == null && r.localityType() == null) {
            return;
        }
        String status = r.historicalStatus() != null ? r.historicalStatus()
                : (r.historicalDistrict() != null ? "HISTORICAL" : "UNKNOWN");
        if ("CREATE".equals(r.type())) {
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
        } else {
            jdbc.update("""
                    INSERT INTO locality_metadata(village_id, locality_type, historical_status, historical_district, verified_on, identity_source_id, classification_source_id)
                    VALUES (?, ?, ?, ?, CURRENT_DATE, ?, ?)
                    ON CONFLICT (village_id) DO UPDATE
                    SET locality_type = COALESCE(EXCLUDED.locality_type, locality_metadata.locality_type),
                        historical_status = CASE WHEN EXCLUDED.historical_status = 'UNKNOWN' AND locality_metadata.historical_status IS NOT NULL
                                            THEN locality_metadata.historical_status ELSE EXCLUDED.historical_status END,
                        historical_district = COALESCE(EXCLUDED.historical_district, locality_metadata.historical_district),
                        verified_on = EXCLUDED.verified_on,
                        classification_source_id = EXCLUDED.classification_source_id
                    """, villageId, r.localityType(), status, r.historicalDistrict(), source, source);
        }
    }

    private String villageData(VillageDraft draft, String governorate) {
        return jdbc.queryForObject("""
                SELECT jsonb_build_object(
                    'nameAr', CAST(? AS TEXT), 'nameEn', CAST(? AS TEXT), 'governorate', CAST(? AS TEXT),
                    'latitude', CAST(? AS NUMERIC(9,6)), 'longitude', CAST(? AS NUMERIC(9,6)),
                    'locationDescription', CAST(? AS TEXT), 'nameOrigin', CAST(? AS TEXT),
                    'historicalDistrict', CAST(? AS TEXT), 'historicalStatus', CAST(? AS TEXT),
                    'localityType', CAST(? AS TEXT))::text
                """, String.class, draft.nameAr().trim(), EvidenceService.clean(draft.nameEn()), governorate,
                draft.latitude(), draft.longitude(), EvidenceService.clean(draft.locationDescription()),
                EvidenceService.clean(draft.nameOrigin()), EvidenceService.clean(draft.historicalDistrict()),
                EvidenceService.clean(draft.historicalStatus()), EvidenceService.clean(draft.localityType()));
    }

    private static VillageDraft villageDraft(LockedRequest request) {
        return new VillageDraft(request.nameAr(), request.nameEn(), request.governorate(),
                request.latitude() == null ? null : new BigDecimal(request.latitude()),
                request.longitude() == null ? null : new BigDecimal(request.longitude()),
                request.locationDescription(), request.nameOrigin(),
                request.historicalDistrict(), request.historicalStatus(), request.localityType());
    }

    private void lockCreation(String data) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?,71312))", data);
    }

    private boolean matchesVillage(String data, Long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id WHERE v.id=? AND "
                        + VILLAGE_DATA + "=CAST(? AS JSONB))", Boolean.class, id, data));
    }

    private void rejectPublishedCreation(String data) {
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id WHERE "
                        + VILLAGE_DATA + "=CAST(? AS JSONB))", Boolean.class, data))) {
            throw new ConflictException("An identical village is already published; use its villageId");
        }
    }

    private boolean historicalWithoutGovernorate(Long villageId) {
        return villageId != null && Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM villages v JOIN locality_metadata m ON m.village_id=v.id
                  WHERE v.id=? AND v.governorate IS NULL AND m.historical_district IS NOT NULL
                    AND m.historical_status IN ('HISTORICAL','DEPOPULATED','DESTROYED'))
                """, Boolean.class, villageId));
    }

    private void updateVillageNames(Long villageId, String arabicName, String englishName, Long source) {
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
}
