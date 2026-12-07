package com.group11.qaryati.village.details;

import com.group11.qaryati.auth.ApiPrincipal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ManagedPhotoService {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int PAGE_SIZE = 24;
    private static final long STORAGE_BUDGET = 192L * 1024 * 1024;
    private static final String REGION = "qaryati_geographic_region(v.governorate,m.geographic_region,v.id)";
    private static final String ENTRY = """
            SELECT p.*,v.name_ar,v.name_en,m.historical_status,
                   qaryati_geographic_region(v.governorate,m.geographic_region,v.id) AS region
            FROM locality_photo_submissions p JOIN villages v ON v.id=p.village_id
            LEFT JOIN locality_metadata m ON m.village_id=v.id
            """;
    record Entry(UUID id, long villageId, String nameAr, String nameEn, String region, String historicalStatus,
                 long contributorId, UUID supersedes, Long legacySupersedes, String status, PhotoSubmissionInput metadata,
                 boolean geographicVerified, boolean coverEligible, int displayOrder, OffsetDateTime createdAt) {}
    record Event(String action, String reason, OffsetDateTime occurredAt) {}
    record View(UUID id, long villageId, String nameAr, String nameEn, String region, String historicalStatus,
                UUID supersedes, Long legacySupersedes, String status, PhotoSubmissionInput metadata, boolean geographicVerified,
                boolean coverEligible, int displayOrder, OffsetDateTime createdAt, boolean canReview, List<Event> history) {}
    record Delivery(String assetKey, byte[] jpeg) {}
    record Legacy(long id, long villageId, String title, String assetKey, boolean archived,
                  boolean coverDisabled, int displayOrder) {}

    private static final RowMapper<Entry> READ_ENTRY = (row, _) -> new Entry(
            row.getObject("id", UUID.class), row.getLong("village_id"), row.getString("name_ar"), row.getString("name_en"),
            row.getString("region"), row.getString("historical_status"), row.getLong("contributor_id"),
            row.getObject("supersedes", UUID.class), row.getObject("legacy_supersedes", Long.class), row.getString("status"),
            JSON.readValue(row.getString("metadata"), PhotoSubmissionInput.class), row.getBoolean("geographic_verified"),
            row.getBoolean("cover_eligible"), row.getInt("display_order"), row.getObject("created_at", OffsetDateTime.class));

    private final JdbcTemplate jdbc;
    public ManagedPhotoService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public UUID submit(ApiPrincipal actor, long village, PhotoSubmissionInput input, PhotoImage.Asset asset,
                       UUID correction, UUID retry, Long legacyCorrection) {
        input.validate();
        jdbc.execute("SELECT pg_advisory_xact_lock(71512325)");
        long legacyVillage=legacyCorrection==null ? village : legacyVillage(legacyCorrection);
        lockVillages(village, legacyVillage);
        if (count("""
            SELECT count(*) FROM locality_photo_submissions
            WHERE contributor_id=? AND created_at > now()-interval '1 day'
            """, actor.id()) >= 5
                || count("SELECT count(*) FROM locality_photo_submissions WHERE contributor_id=? AND status='PENDING'", actor.id()) >= 3
                || count("SELECT count(*) FROM locality_photo_submissions WHERE contributor_id=?", actor.id()) >= 40)
            throw failure(HttpStatus.TOO_MANY_REQUESTS, "Photograph submission quota reached");
        String key;
        UUID supersedes = correction;
        if (retry != null) {
            Entry old = find(retry);
            if (old.contributorId() != actor.id() || !old.status().equals("REJECTED") || old.villageId() != village) throw missing();
            key = keyOf(retry);
            supersedes = old.supersedes();
            legacyCorrection = old.legacySupersedes();
        } else if (correction != null) {
            Entry old = find(correction);
            if (!old.status().equals("APPROVED")) throw missing();
            if (old.villageId() != village && !"ADMIN".equals(actor.role()))
                throw failure(HttpStatus.FORBIDDEN, "Only an administrator may propose moving a photograph");
            key = keyOf(correction);
        } else if (legacyCorrection != null) {
            if (legacyVillage != village && !"ADMIN".equals(actor.role()))
                throw failure(HttpStatus.FORBIDDEN, "Only an administrator may propose moving a photograph");
            final long legacyId = legacyCorrection;
            Legacy original = legacy(legacyVillage).stream()
                    .filter(item -> item.id()==legacyId && !item.archived()).findFirst().orElseThrow(ManagedPhotoService::missing);
            key=original.assetKey();
            store(PhotoImage.packaged(key));
        } else {
            if (asset == null) throw failure(HttpStatus.BAD_REQUEST, "A photograph is required");
            key = asset.key();
            if (exists("SELECT EXISTS(SELECT 1 FROM village_photos WHERE asset_key=?)", key)
                    || exists("""
                    SELECT EXISTS(SELECT 1 FROM locality_photo_submissions
                        WHERE asset_key=? AND status IN ('APPROVED','PENDING','ARCHIVED'))
                    """, key)) throw conflict("This photograph is already in the catalog or review queue");
            store(asset);
        }
        if (supersedes == null && exists("""
                SELECT EXISTS(SELECT 1 FROM locality_photo_submissions WHERE asset_key=? AND status IN ('APPROVED','PENDING','ARCHIVED'))
                """, key)) throw conflict("This photograph is already in the catalog or review queue");
        if (supersedes != null && exists("""
                SELECT EXISTS(SELECT 1 FROM locality_photo_submissions WHERE supersedes=? AND status='PENDING')
                """, supersedes)) throw conflict("A correction is already waiting for review");
        if (legacyCorrection != null && exists("""
                SELECT EXISTS(SELECT 1 FROM locality_photo_submissions WHERE legacy_supersedes=? AND status='PENDING')
                """,legacyCorrection)) throw conflict("A correction is already waiting for review");
        UUID id = jdbc.queryForObject("""
                INSERT INTO locality_photo_submissions (village_id,asset_key,contributor_id,supersedes,legacy_supersedes,metadata)
                VALUES (?,?,?,?,?,?::jsonb) RETURNING id
                """, UUID.class, village, key, actor.id(), supersedes, legacyCorrection, JSON.writeValueAsString(input));
        event(id, null, actor, "SUBMITTED", null);
        return id;
    }

    private void store(PhotoImage.Asset asset) {
        if (exists("SELECT EXISTS(SELECT 1 FROM locality_photo_assets WHERE asset_key=?)",asset.key())) return;
        if (count("SELECT coalesce(sum(byte_count),0) FROM locality_photo_assets") + asset.full().length
                + asset.thumbnail().length > STORAGE_BUDGET)
            throw failure(HttpStatus.INSUFFICIENT_STORAGE, "Photograph storage allowance reached");
        jdbc.update("INSERT INTO locality_photo_assets(asset_key,full_jpeg,thumbnail_jpeg) VALUES (?,?,?)",
                asset.key(),asset.full(),asset.thumbnail());
    }

    @Transactional
    public void decide(ApiPrincipal actor, UUID id, boolean approved, boolean verified, boolean cover, String reason) {
        Entry current = find(id);
        Long previousLegacyId = current.legacySupersedes();
        long previousVillage = current.supersedes() != null ? find(current.supersedes()).villageId()
                : previousLegacyId != null ? legacyVillage(previousLegacyId) : current.villageId();
        lockVillages(current.villageId(), previousVillage);
        current = find(id);
        if (!"PENDING".equals(current.status())) throw conflict("The submission is no longer pending");
        if (current.contributorId() == actor.id()) throw failure(HttpStatus.FORBIDDEN, "Independent review is required");
        if (!approved && (verified || cover) || approved && !verified)
            throw failure(HttpStatus.BAD_REQUEST, "Approval requires verified locality and rights");
        if (cover && !current.metadata().context().permitsCover(current.historicalStatus(), current.region()))
            throw failure(HttpStatus.BAD_REQUEST, "This photograph is not eligible for this locality's cover");
        if (cover && jdbc.queryForList("SELECT id FROM village_photos WHERE asset_key=?",Long.class,keyOf(id))
                .stream().anyMatch(legacy -> !legacyIntrinsicEligible(legacy)))
            throw failure(HttpStatus.BAD_REQUEST, "This archival photograph is reserved for the gallery");
        boolean retainManual = false;
        if (approved) {
            if (count("SELECT count(*) FROM locality_photo_submissions WHERE village_id=? AND status='APPROVED'", current.villageId()) >= 50
                    && (current.supersedes() == null || current.villageId() != previousVillage))
                throw conflict("The locality gallery has reached its limit");
            if (current.supersedes() != null) {
                Entry previous = find(current.supersedes());
                if (!previous.status().equals("APPROVED")) throw conflict("The original photograph has changed");
                retainManual = cover && previous.villageId()==current.villageId()
                        && exists("SELECT EXISTS(SELECT 1 FROM locality_photo_covers WHERE managed_id=?)",previous.id());
                jdbc.update("UPDATE locality_photo_submissions SET status='ARCHIVED' WHERE id=?", previous.id());
                jdbc.update("DELETE FROM locality_photo_covers WHERE managed_id=?", previous.id());
                event(previous.id(), null, actor, "SUPERSEDED", reason);
                if (previous.villageId() == current.villageId())
                    jdbc.update("UPDATE locality_photo_submissions SET display_order=? WHERE id=?", previous.displayOrder(), id);
            }
            Long legacyId = current.legacySupersedes();
            if (legacyId != null) {
                if (legacy(previousVillage).stream().noneMatch(item -> item.id()==legacyId && !item.archived()))
                    throw conflict("The original photograph has changed");
                retainManual = cover && previousVillage==current.villageId()
                        && exists("SELECT EXISTS(SELECT 1 FROM locality_photo_covers WHERE legacy_id=?)",legacyId);
                jdbc.update("""
                        INSERT INTO locality_photo_legacy_settings(photo_id,archived) VALUES (?,true)
                        ON CONFLICT (photo_id) DO UPDATE SET archived=true
                        """,legacyId);
                removeCover(null,legacyId);
                event(null,legacyId,actor,"SUPERSEDED",reason);
            }
        }
        jdbc.update("""
            UPDATE locality_photo_submissions SET status=?,reviewer_id=?,reviewed_at=now(),
                   geographic_verified=?,cover_eligible=? WHERE id=?
            """, approved ? "APPROVED" : "REJECTED", actor.id(), verified, cover, id);
        if (retainManual) setCover(current.villageId(),id,null);
        event(id, null, actor, approved ? "APPROVED" : "REJECTED", reason);
        jdbc.update("""
            INSERT INTO community_notifications(user_id,kind)
            SELECT id,'MODERATION' FROM app_users WHERE id=? AND active
            """, current.contributorId());
    }

    @Transactional
    public void withdraw(ApiPrincipal actor, UUID id) {
        Entry entry = find(id);
        if (entry.contributorId() != actor.id()) throw missing();
        lockVillages(entry.villageId(), entry.villageId());
        if (jdbc.update("""
                UPDATE locality_photo_submissions SET status='WITHDRAWN' WHERE id=? AND status='PENDING'
                """, id) != 1) throw conflict("Only a pending submission can be withdrawn");
        event(id, null, actor, "WITHDRAWN", null);
    }

    @Transactional
    public void manage(ApiPrincipal actor, long village, UUID managed, Long legacy, String action, Integer order, String reason) {
        if ((managed == null) == (legacy == null)) throw failure(HttpStatus.BAD_REQUEST, "Choose one photograph");
        lockVillages(village, village);
        if (managed != null) {
            Entry photo = find(managed);
            if (photo.villageId() != village || !List.of("APPROVED","ARCHIVED").contains(photo.status())) throw missing();
            switch (action) {
                case "COVER" -> {
                    if (!photo.status().equals("APPROVED") || !photo.coverEligible()
                            || !photo.metadata().context().permitsCover(photo.historicalStatus(), photo.region()))
                        throw conflict("Photograph is unavailable for cover selection");
                    setCover(village, managed, null);
                }
                case "ARCHIVE" -> {
                    if (!photo.status().equals("APPROVED")) throw conflict("Photograph is already archived");
                    jdbc.update("UPDATE locality_photo_submissions SET status='ARCHIVED' WHERE id=?", managed);
                    removeCover(managed, null);
                }
                case "RESTORE" -> {
                    if (!photo.status().equals("ARCHIVED") || count("""
                            SELECT count(*) FROM locality_photo_submissions WHERE village_id=? AND status='APPROVED'
                            """, village) >= 50) throw conflict("Photograph cannot be restored");
                    if (exists("""
                            SELECT EXISTS(SELECT 1 FROM locality_photo_submissions WHERE asset_key=?
                                AND status='APPROVED')
                            """, keyOf(managed))) throw conflict("Another approved version of this photograph exists");
                    if (exists("""
                            SELECT EXISTS(SELECT 1 FROM village_photos p LEFT JOIN locality_photo_legacy_settings a
                                ON a.photo_id=p.id WHERE p.asset_key=? AND NOT coalesce(a.archived,false))
                            """,keyOf(managed))) throw conflict("The original catalog photograph is still published");
                    jdbc.update("UPDATE locality_photo_submissions SET status='APPROVED' WHERE id=?", managed);
                }
                case "NO_COVER" -> {
                    jdbc.update("UPDATE locality_photo_submissions SET cover_eligible=false WHERE id=?", managed);
                    removeCover(managed, null);
                }
                case "REORDER" -> jdbc.update("UPDATE locality_photo_submissions SET display_order=? WHERE id=?", requiredOrder(order), managed);
                default -> throw failure(HttpStatus.BAD_REQUEST, "Unknown photograph action");
            }
        } else {
            long legacyId = Objects.requireNonNull(legacy);
            Legacy photo = legacy(village).stream().filter(item -> item.id() == legacyId)
                    .findFirst().orElseThrow(ManagedPhotoService::missing);
            switch (action) {
                case "COVER" -> {
                    if (photo.archived() || photo.coverDisabled() || !legacyIntrinsicEligible(legacyId))
                        throw conflict("Photograph is unavailable for cover selection");
                    setCover(village, null, legacy);
                }
                case "ARCHIVE", "RESTORE" -> {
                    if (action.equals("RESTORE") && exists("""
                            SELECT EXISTS(SELECT 1 FROM locality_photo_submissions WHERE asset_key=? AND status='APPROVED')
                            """,photo.assetKey())) throw conflict("Another approved version of this photograph exists");
                    jdbc.update("""
                        INSERT INTO locality_photo_legacy_settings(photo_id,archived) VALUES (?,?)
                        ON CONFLICT (photo_id) DO UPDATE SET archived=excluded.archived
                        """, legacy, action.equals("ARCHIVE"));
                    if (action.equals("ARCHIVE")) removeCover(null, legacy);
                }
                case "NO_COVER" -> {
                    jdbc.update("""
                        INSERT INTO locality_photo_legacy_settings(photo_id,cover_disabled) VALUES (?,true)
                        ON CONFLICT (photo_id) DO UPDATE SET cover_disabled=true
                        """, legacy);
                    removeCover(null, legacy);
                }
                case "REORDER" -> jdbc.update("""
                    INSERT INTO locality_photo_legacy_settings(photo_id,display_order) VALUES (?,?)
                    ON CONFLICT (photo_id) DO UPDATE SET display_order=excluded.display_order
                    """, legacy, requiredOrder(order));
                default -> throw failure(HttpStatus.BAD_REQUEST, "Unknown photograph action");
            }
        }
        event(managed, legacy, actor, action, reason);
    }

    private boolean legacyIntrinsicEligible(long id) {
        return jdbc.query("""
                SELECT p.asset_key,s.url FROM village_photos p JOIN sources s ON p.source_id=s.id WHERE p.id=?
                """, (row, _) -> LocalityPhotoController.legacyEligible(row.getString(1), row.getString(2)), id)
                .stream().findFirst().orElse(false);
    }

    private void setCover(long village, UUID managed, Long legacy) {
        jdbc.update("""
            INSERT INTO locality_photo_covers(village_id,managed_id,legacy_id) VALUES (?,?,?)
            ON CONFLICT (village_id) DO UPDATE SET managed_id=excluded.managed_id,legacy_id=excluded.legacy_id
            """, village, managed, legacy);
    }

    private void removeCover(UUID managed, Long legacy) {
        jdbc.update("DELETE FROM locality_photo_covers WHERE managed_id=? OR legacy_id=?", managed, legacy);
    }

    List<Legacy> legacy(long village) {
        return jdbc.query("""
            SELECT p.id,p.village_id,p.title,p.asset_key,coalesce(s.archived,false),coalesce(s.cover_disabled,false),
                   coalesce(s.display_order,p.display_order)
            FROM village_photos p LEFT JOIN locality_photo_legacy_settings s ON s.photo_id=p.id
            WHERE p.village_id=? ORDER BY coalesce(s.display_order,p.display_order),p.id
            """, (row, _) -> new Legacy(row.getLong(1),row.getLong(2),row.getString(3),row.getString(4),
                    row.getBoolean(5),row.getBoolean(6),row.getInt(7)), village);
    }

    View inspect(ApiPrincipal actor, UUID id) {
        Entry entry = find(id);
        boolean admin = "ADMIN".equals(actor.role());
        if (!admin && entry.contributorId() != actor.id() && !entry.status().equals("APPROVED")) throw missing();
        boolean privileged = admin || entry.contributorId() == actor.id();
        if (!privileged) return new View(entry.id(), entry.villageId(), entry.nameAr(), entry.nameEn(), entry.region(),
                entry.historicalStatus(), null, null, entry.status(), publicMetadata(entry.metadata()), entry.geographicVerified(),
                entry.coverEligible(), entry.displayOrder(), entry.createdAt(), false, List.of());
        return view(actor, entry, jdbc.query("""
            SELECT action,reason,occurred_at FROM locality_photo_history WHERE managed_id=? ORDER BY id DESC LIMIT 40
            """, (row, _) -> new Event(row.getString(1),row.getString(2),row.getObject(3,OffsetDateTime.class)), id));
    }

    List<View> list(ApiPrincipal actor, boolean mine, Long village, String q, String state, String context,
                    String region, String history, Boolean missingCover, int page) {
        var parameters = new ArrayList<Object>();
        var criteria = new StringBuilder(" WHERE true");
        if (mine) condition(criteria, parameters, " AND p.contributor_id=?", actor.id());
        if (village != null) condition(criteria, parameters, " AND p.village_id=?", village);
        if (PhotoSubmissionInput.has(q)) {
            criteria.append(" AND (strpos(lower(v.name_ar),lower(?))>0 OR strpos(lower(v.name_en),lower(?))>0)");
            parameters.add(q); parameters.add(q);
        }
        if (PhotoSubmissionInput.has(state)) condition(criteria, parameters, " AND p.status=?", state);
        if (PhotoSubmissionInput.has(context)) condition(criteria, parameters, " AND p.metadata->>'context'=?", context);
        if (PhotoSubmissionInput.has(region)) condition(criteria, parameters, " AND "+REGION+"=?", region);
        if (PhotoSubmissionInput.has(history)) condition(criteria, parameters, " AND m.historical_status=?", history);
        if (missingCover != null) condition(criteria,parameters," AND v.id "+(missingCover ? "<> ALL" : "= ANY")+"(?::bigint[])",
                "{"+String.join(",",coveredVillages().stream().map(Object::toString).toList())+"}");
        parameters.add(PAGE_SIZE); parameters.add((long)page * PAGE_SIZE);
        return jdbc.query(ENTRY+criteria+" ORDER BY p.created_at DESC,p.id LIMIT ? OFFSET ?", READ_ENTRY, parameters.toArray())
                .stream().map(row -> view(actor, row, List.of())).toList();
    }

    private List<Long> coveredVillages() {
        return jdbc.query("""
            SELECT id FROM villages WHERE name_en IN ('Battir','Haris')
            UNION SELECT p.village_id FROM village_photos p JOIN sources s ON p.source_id=s.id
            LEFT JOIN locality_photo_legacy_settings a ON a.photo_id=p.id
            WHERE NOT coalesce(a.archived,false) AND NOT coalesce(a.cover_disabled,false)
              AND NOT (p.asset_key = ANY (?::text[])) AND NOT (s.url = ANY (?::text[]))
            UNION SELECT village_id FROM locality_photo_submissions
                WHERE status='APPROVED' AND cover_eligible
            """, (row, _) -> row.getLong(1), pgArray(LocalityPhotoController.archivedAssets()),
                pgArray(com.group11.qaryati.locality.ReviewedArchive.galleryOnlySources()));
    }

    private static String pgArray(List<String> values) {
        return "{"+String.join(",",values.stream().map(value -> "\""+value.replace("\\","\\\\").replace("\"","\\\"")+"\"").toList())+"}";
    }

    java.util.Map<String,Object> summary() {
        var history = jdbc.query("""
            SELECT action,reason,occurred_at FROM locality_photo_history
            WHERE action IN ('APPROVED','REJECTED','ARCHIVE','RESTORE','COVER') ORDER BY id DESC LIMIT 10
            """, (row, _) -> new Event(row.getString(1),row.getString(2),row.getObject(3,OffsetDateTime.class)));
        return java.util.Map.of("published",count("""
                        SELECT (SELECT count(*) FROM locality_photo_submissions WHERE status='APPROVED') +
                            (SELECT count(*) FROM village_photos v WHERE NOT EXISTS
                                (SELECT 1 FROM locality_photo_legacy_settings a WHERE a.photo_id=v.id AND a.archived))
                        """), "pending",count("SELECT count(*) FROM locality_photo_submissions WHERE status='PENDING'"),
                "missingCover",count("SELECT count(*) FROM villages")-coveredVillages().size(), "archivedLocalities", count("""
                    SELECT count(*) FROM (SELECT village_id FROM locality_photo_submissions WHERE status='ARCHIVED'
                        UNION SELECT p.village_id FROM village_photos p JOIN locality_photo_legacy_settings a
                            ON a.photo_id=p.id WHERE a.archived) t
                    """), "historicalLocalities",count("""
                    SELECT count(*) FROM (SELECT village_id FROM village_photos WHERE photo_kind='ARCHIVAL'
                        UNION SELECT village_id FROM locality_photo_submissions WHERE status='APPROVED' AND metadata->>'context'
                        IN ('PRE_DEPOPULATION','BRITISH_MANDATE','OTTOMAN','HISTORICAL_AERIAL')) t
                    """),"activity",history);
    }

    Delivery deliver(UUID id, boolean thumbnail, ApiPrincipal actor) {
        var args = new ArrayList<Object>();
        args.add(id);
        String privacy = "p.status='APPROVED'";
        if (actor != null) {
            privacy = " (? OR p.contributor_id=?)";
            args.add("ADMIN".equals(actor.role())); args.add(actor.id());
        }
        return jdbc.query("SELECT a.asset_key,a."+(thumbnail ? "thumbnail_jpeg" : "full_jpeg")+"""
                 FROM locality_photo_submissions p JOIN locality_photo_assets a ON a.asset_key=p.asset_key
                 WHERE p.id=? AND
                """+privacy, (row, _) -> new Delivery(row.getString(1), row.getBytes(2)), args.toArray())
                .stream().findFirst().orElseThrow(ManagedPhotoService::missing);
    }

    String publishedKey(UUID id) {
        return jdbc.query("SELECT asset_key FROM locality_photo_submissions WHERE id=? AND status='APPROVED'",
                (row, _) -> row.getString(1),id).stream().findFirst().orElseThrow(ManagedPhotoService::missing);
    }

    private Entry find(UUID id) {
        return jdbc.query(ENTRY + " WHERE p.id=?", READ_ENTRY,id).stream().findFirst().orElseThrow(ManagedPhotoService::missing);
    }

    private String keyOf(UUID id) {
        return jdbc.queryForObject("SELECT asset_key FROM locality_photo_submissions WHERE id=?",String.class,id);
    }

    private long legacyVillage(long id) {
        return jdbc.query("SELECT village_id FROM village_photos WHERE id=?",(row,_) -> row.getLong(1),id)
                .stream().findFirst().orElseThrow(ManagedPhotoService::missing);
    }

    private void lockVillages(long first, long second) {
        long start = Math.min(first, second), end = Math.max(first, second);
        var ids = jdbc.queryForList("SELECT id FROM villages WHERE id IN (?,?) ORDER BY id FOR UPDATE",Long.class,start,end);
        if (!ids.contains(first) || !ids.contains(second)) throw missing();
    }

    private void event(UUID managed, Long legacy, ApiPrincipal actor, String action, String reason) {
        jdbc.update("INSERT INTO locality_photo_history(managed_id,legacy_id,actor_id,action,reason) VALUES (?,?,?,?,?)",
                managed, legacy, actor.id(), action, reason);
    }

    private static void condition(StringBuilder criteria, List<Object> parameters, String sql, Object value) {
        criteria.append(sql); parameters.add(value);
    }

    private static View view(ApiPrincipal actor, Entry entry, List<Event> history) {
        return new View(entry.id(), entry.villageId(), entry.nameAr(),entry.nameEn(),entry.region(),entry.historicalStatus(),
                entry.supersedes(),entry.legacySupersedes(),entry.status(),entry.metadata(),entry.geographicVerified(),entry.coverEligible(),
                entry.displayOrder(),entry.createdAt(), !Objects.equals(entry.contributorId(),actor.id()) && entry.status().equals("PENDING"),history);
    }

    private static PhotoSubmissionInput publicMetadata(PhotoSubmissionInput item) {
        return new PhotoSubmissionInput(item.titleAr(),item.titleEn(),item.captionAr(),item.captionEn(),
                item.photographer(),item.institution(),item.collection(),item.accession(),item.sourceUrl(),
                item.takenFrom(),item.takenTo(),item.context(),item.license(),item.rights(),null);
    }

    private boolean exists(String sql, Object... parameters) { return Boolean.TRUE.equals(jdbc.queryForObject(sql,Boolean.class,parameters)); }
    private long count(String sql, Object... parameters) { return Objects.requireNonNull(jdbc.queryForObject(sql,Long.class,parameters)); }
    private static int requiredOrder(Integer order) {
        if (order==null || order<0 || order>999) throw failure(HttpStatus.BAD_REQUEST,"Display order must be from 0 to 999");
        return order;
    }
    private static ResponseStatusException conflict(String message) { return failure(HttpStatus.CONFLICT,message); }
    private static ResponseStatusException missing() { return failure(HttpStatus.NOT_FOUND,"Photograph or locality not found"); }
    private static ResponseStatusException failure(HttpStatus status,String message) { return new ResponseStatusException(status,message); }
}
