package com.group11.qaryati.village.details;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/villages")
public class LocalityPhotoController {
    private enum Context { CONFLICT_DOCUMENTATION, SURVIVING_SITE, PRE_2023_GAZA }

    private static final Map<String, Context> CONTEXT = loadContexts();
    private static final List<String> ARCHIVE_ONLY = CONTEXT.entrySet().stream()
            .filter(entry -> entry.getValue() == Context.CONFLICT_DOCUMENTATION)
            .map(Map.Entry::getKey).sorted().toList();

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
    private static final String PHOTO_FIELDS_AND_SOURCE = """
            p.village_id, p.asset_key, p.alt_text, p.caption, p.author, p.license, p.license_url,
                   p.taken_when, p.photo_kind, p.display_order, p.verified_on, s.url AS source_url
            FROM village_photos p JOIN sources s ON p.source_id=s.id
            """;
    private static final RowMapper<Photo> PHOTO = (row, _) -> {
        String asset = row.getString("asset_key");
        String path = "/images/localities/" + asset;
        Context context = CONTEXT.get(asset);
        return new Photo(row.getLong("village_id"), path + ".jpg", path + "-330.jpg",
                row.getString("alt_text"), row.getString("caption"), row.getString("author"), row.getString("license"),
                row.getString("license_url"), row.getString("source_url"), row.getString("taken_when"),
                row.getString("photo_kind"), row.getInt("display_order"), row.getObject("verified_on", LocalDate.class),
                context == null ? null : context.name(), context != Context.CONFLICT_DOCUMENTATION);
    };

    private final JdbcTemplate jdbc;

    public LocalityPhotoController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/{villageId}/photos")
    public List<Photo> gallery(@PathVariable long villageId) {
        if (villageId <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid locality ID");
        return jdbc.query("SELECT " + PHOTO_FIELDS_AND_SOURCE + " WHERE p.village_id=? ORDER BY p.display_order", PHOTO, villageId);
    }

    @GetMapping("/photo-covers")
    public List<Photo> covers(@RequestParam List<Long> ids) {
        var distinct = ids.stream().distinct().toList();
        if (ids.isEmpty() || ids.size() > 30 || distinct.stream().anyMatch(id -> id == null || id <= 0))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide 1–30 positive locality IDs");
        String placeholders = String.join(",", Collections.nCopies(distinct.size(), "?"));
        var parameters = new ArrayList<Object>(distinct);
        parameters.addAll(ARCHIVE_ONLY);
        String policyFilter = ARCHIVE_ONLY.isEmpty() ? "" : ARCHIVE_ONLY.stream().map(_ -> "?")
                .collect(Collectors.joining(",", " AND p.asset_key NOT IN (", ")"));
        String coverSelection = "SELECT DISTINCT ON (p.village_id) " + PHOTO_FIELDS_AND_SOURCE;
        return jdbc.query(coverSelection + " WHERE p.village_id IN (" + placeholders + ")" + policyFilter
                + " ORDER BY p.village_id,p.display_order", PHOTO, parameters.toArray());
    }

    public record Photo(long villageId, String src, String thumbnail, String alt, String caption, String attribution,
            String license, String licenseUrl, String creditUrl, String takenWhen, String photoKind, int displayOrder,
            LocalDate verifiedOn, String photoContext, boolean coverEligible) { }
}
