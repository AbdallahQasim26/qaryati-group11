package com.group11.qaryati.village.details;

import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.locality.ReviewedArchive;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/villages")
public class LocalityPhotoController {
    private enum Context { CONFLICT_DOCUMENTATION, DOCUMENTARY_ONLY, SURVIVING_SITE, PRE_2023_GAZA }

    private static final Map<String, Context> CONTEXT = loadContexts();
    private static final List<String> ARCHIVE_ONLY = CONTEXT.entrySet().stream()
            .filter(entry -> entry.getValue() == Context.CONFLICT_DOCUMENTATION || entry.getValue() == Context.DOCUMENTARY_ONLY)
            .map(Map.Entry::getKey).sorted().toList();

    private record Editorial(String context, String captionEn) {}
    private static final Map<String, Editorial> EDITORIAL = loadEditorial();

    private static Map<String, Editorial> loadEditorial() {
        var results = new HashMap<String, Editorial>();
        try (var source = LocalityPhotoController.class.getResourceAsStream("/phase2-photo-editorial.tsv")) {
            if (source == null) throw new IllegalStateException("Phase 2 photo captions are missing");
            var lines = new BufferedReader(new InputStreamReader(source, StandardCharsets.UTF_8));
            for (String line; (line = lines.readLine()) != null;) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] columns = line.split("\t", 3);
                if (columns.length != 3 || !columns[0].matches("[a-f0-9]{64}")
                        || results.putIfAbsent(columns[0], new Editorial(columns[1], columns[2])) != null)
                    throw new IllegalStateException("Invalid or duplicate photo caption");
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Phase 2 photo captions could not be read", failure);
        }
        return Map.copyOf(results);
    }

    private static Map<String, Context> loadContexts() {
        var properties = new Properties();
        try (var source = LocalityPhotoController.class.getResourceAsStream("/locality-photo-context.properties")) {
            if (source == null) throw new IllegalStateException("Locality photo policy is missing");
            properties.load(source);
        } catch (IOException failure) {
            throw new IllegalStateException("Locality photo policy could not be read", failure);
        }
        var contexts = new HashMap<String, Context>();
        for (String asset : properties.stringPropertyNames()) {
            if (!asset.matches("[a-f0-9]{64}")) throw new IllegalStateException("Invalid locality photo asset key");
            contexts.put(asset, Context.valueOf(properties.getProperty(asset)));
        }
        return Map.copyOf(contexts);
    }
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern CAPTURE_DATE = Pattern.compile("(?<!\\d)(\\d{4})(?:-(\\d{2})(?:-(\\d{2}))?)?(?!\\d)");

    private record Candidate(Photo photo, boolean manual, String historicalStatus, String region) {}
    private static final Comparator<Candidate> COVER = Comparator
            .comparing(Candidate::manual).reversed()
            .thenComparingInt(LocalityPhotoController::priority)
            .thenComparing(row -> captureDateOrder(row.photo().takenWhen()), Comparator.reverseOrder())
            .thenComparingInt(row -> row.photo().displayOrder());

    private final JdbcTemplate jdbc;

    public LocalityPhotoController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/{villageId}/photos")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Photo> gallery(@PathVariable long villageId) {
        if (villageId <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid locality ID");
        var candidates = photos(List.of(villageId));
        if (candidates.isEmpty() && !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM villages WHERE id = ?)", Boolean.class, villageId))) {
            throw new ResourceNotFoundException("Village not found");
        }
        var cover = candidates.stream().filter(row -> row.photo().coverEligible()).min(COVER).orElse(null);
        return candidates.stream().sorted(Comparator.comparingInt(row -> row.photo().displayOrder()))
                .map(row -> row == cover ? row.photo().asPrimary() : row.photo()).toList();
    }

    @GetMapping("/photo-covers")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Photo> covers(@RequestParam List<Long> ids) {
        var distinct = ids.stream().distinct().toList();
        if (ids.isEmpty() || distinct.size() > 30 || distinct.stream().anyMatch(id -> id == null || id <= 0))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide 1–30 positive locality IDs");
        var covers = new LinkedHashMap<Long,Candidate>();
        for (var row : photos(distinct)) {
            if (row.photo().coverEligible())
                covers.merge(row.photo().villageId(), row, (a,b) -> COVER.compare(a,b) <= 0 ? a : b);
        }
        return covers.values().stream().map(row -> row.photo().asPrimary()).toList();
    }

    static List<String> archivedAssets() { return ARCHIVE_ONLY; }

    static boolean legacyEligible(String asset, String source) {
        var archive = ReviewedArchive.item(source);
        var editorial = EDITORIAL.get(asset);
        return !ARCHIVE_ONLY.contains(asset) && (archive == null || archive.context().coverEligible())
                && (editorial == null || !List.of("HISTORICAL_DETAIL","HISTORICAL_AERIAL","CONFLICT_DOCUMENTATION","DOCUMENTARY_ONLY")
                        .contains(editorial.context()));
    }

    private List<Candidate> photos(List<Long> ids) {
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        var legacy = jdbc.query("""
                SELECT p.*,s.url AS source_url, coalesce(a.cover_disabled,false) AS cover_disabled,
                       coalesce(a.display_order,p.display_order) AS effective_order, c.legacy_id IS NOT NULL AS manual,
                       m.historical_status,qaryati_geographic_region(v.governorate,m.geographic_region,v.id) AS region
                FROM village_photos p JOIN sources s ON p.source_id=s.id JOIN villages v ON v.id=p.village_id
                LEFT JOIN locality_metadata m ON m.village_id=v.id
                LEFT JOIN locality_photo_legacy_settings a ON a.photo_id=p.id
                LEFT JOIN locality_photo_covers c ON c.village_id=v.id AND c.legacy_id=p.id
                WHERE NOT coalesce(a.archived,false) AND p.village_id IN (
                """ + placeholders + ") ORDER BY p.id", (row, _) -> {
            String asset = row.getString("asset_key"), source = row.getString("source_url");
            String path = "/images/localities/" + asset;
            Context context = CONTEXT.get(asset);
            var archive = ReviewedArchive.item(source);
            var editorial = EDITORIAL.get(asset);
            String label = archive != null ? archive.context().name() : context != null ? context.name()
                    : editorial != null ? editorial.context() : null;
            var photo = new Photo(row.getLong("village_id"),path+".jpg",path+"-330.jpg",row.getString("alt_text"),
                    row.getString("caption"),row.getString("author"),row.getString("license"),row.getString("license_url"),
                    source,row.getString("taken_when"),row.getString("photo_kind"),row.getInt("effective_order"),
                    row.getObject("verified_on", LocalDate.class),label,
                    !row.getBoolean("cover_disabled") && legacyEligible(asset,source),
                    editorial==null ? null : editorial.captionEn(),null,row.getLong("id"),false,row.getString("title"),null,null,null,null);
            return new Candidate(photo,row.getBoolean("manual"),row.getString("historical_status"),row.getString("region"));
        }, ids.toArray());
        var published = jdbc.query("""
                SELECT p.id,p.village_id,p.metadata,p.display_order,p.reviewed_at::date AS verified_on,p.cover_eligible,
                       c.managed_id IS NOT NULL AS manual,m.historical_status,
                       qaryati_geographic_region(v.governorate,m.geographic_region,v.id) AS region
                FROM locality_photo_submissions p JOIN villages v ON v.id=p.village_id
                LEFT JOIN locality_metadata m ON m.village_id=v.id
                LEFT JOIN locality_photo_covers c ON c.village_id=v.id AND c.managed_id=p.id
                WHERE p.status='APPROVED' AND p.village_id IN (
                """ + placeholders + ") ORDER BY p.id", (row, _) -> {
            UUID id = row.getObject("id", UUID.class);
            String path = "/api/v1/villages/photo-assets/" + id;
            var data = JSON.readValue(row.getString("metadata"), PhotoSubmissionInput.class);
            String history = row.getString("historical_status"), region = row.getString("region");
            String date = data.takenFrom()==null ? null : data.takenFrom().toString()
                    + (data.takenTo()==null ? "" : " – "+data.takenTo());
            String kind = switch (data.context()) {
                case OTTOMAN, BRITISH_MANDATE, PRE_DEPOPULATION, HISTORICAL_AERIAL -> "ARCHIVAL";
                default -> "DOCUMENTARY";
            };
            var photo=new Photo(row.getLong("village_id"),path+"/full.jpg",path+"/thumb.jpg",data.titleAr(),
                    data.captionAr(),data.photographer(),data.license().label,data.license().url,data.sourceUrl(),date,kind,
                    row.getInt("display_order"),row.getObject("verified_on",LocalDate.class),data.context().name(),
                    row.getBoolean("cover_eligible") && data.context().permitsCover(history,region),
                    data.captionEn(),id,null,false,data.titleAr(),data.titleEn(),data.institution(),data.collection(),data.accession());
            return new Candidate(photo,row.getBoolean("manual"),history,region);
        },ids.toArray());
        var combined = new ArrayList<>(legacy);
        combined.addAll(published);
        return combined;
    }

    private static int priority(Candidate row) {
        Photo photo = row.photo();
        String context = photo.photoContext()==null ? "" : photo.photoContext();
        int year = captureDateOrder(photo.takenWhen()) / 10000;
        if ("DEPOPULATED".equals(row.historicalStatus()) || "DESTROYED".equals(row.historicalStatus())) {
            if (context.equals("PRE_DEPOPULATION") || context.equals("HISTORICAL_PHOTOGRAPH") && year < 1948) return 0;
            return context.equals("SURVIVING_SITE") ? 1 : 2;
        }
        if ("GAZA_STRIP".equals(row.region()) && context.equals("PRE_2023_GAZA")) return 0;
        return !photo.photoKind().equals("ARCHIVAL") && (year >= 2015 || context.equals("MODERN_LOCALITY")) ? 1
                : !photo.photoKind().equals("ARCHIVAL") && !context.equals("HISTORICAL_PHOTOGRAPH") ? 2 : 3;
    }

    static int captureDateOrder(String value) {
        if (value == null) return 0;
        var match = CAPTURE_DATE.matcher(value);
        int date = 0;
        while (match.find()) {
            int year = Integer.parseInt(match.group(1));
            int month = match.group(2)==null ? 0 : Integer.parseInt(match.group(2));
            int day = match.group(3)==null ? 0 : Integer.parseInt(match.group(3));
            date = year*10000 + month*100 + day;
        }
        return date;
    }

    public record Photo(long villageId, String src, String thumbnail, String alt, String caption, String attribution,
            String license, String licenseUrl, String creditUrl, String takenWhen, String photoKind, int displayOrder,
            LocalDate verifiedOn, String photoContext, boolean coverEligible, String captionEn, UUID photoId, Long legacyPhotoId,
            boolean primaryCover, String titleAr, String titleEn, String institution, String collection, String accession) {
        Photo asPrimary() {
            return new Photo(villageId,src,thumbnail,alt,caption,attribution,license,licenseUrl,creditUrl,takenWhen,photoKind,
                    displayOrder,verifiedOn,photoContext,coverEligible,captionEn,photoId,legacyPhotoId,true,titleAr,titleEn,institution,collection,accession);
        }
    }
}
