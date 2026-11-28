package com.group11.qaryati.village.details;

import java.time.LocalDate;
import java.util.List;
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
    private static final String SELECT = """
            SELECT p.village_id, p.asset_key, p.alt_text, p.caption, p.author, p.license, p.license_url,
                   p.taken_when, p.photo_kind, p.display_order, p.verified_on, s.url AS source_url
            FROM village_photos p JOIN sources s ON p.source_id=s.id
            """;
    private static final RowMapper<Photo> PHOTO = (row, _) -> {
        String path = "/images/localities/" + row.getString("asset_key");
        return new Photo(row.getLong("village_id"), path + ".jpg", path + "-330.jpg",
                row.getString("alt_text"), row.getString("caption"), row.getString("author"), row.getString("license"),
                row.getString("license_url"), row.getString("source_url"), row.getString("taken_when"),
                row.getString("photo_kind"), row.getInt("display_order"), row.getObject("verified_on", LocalDate.class));
    };

    private final JdbcTemplate jdbc;

    public LocalityPhotoController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/{villageId}/photos")
    public List<Photo> gallery(@PathVariable long villageId) {
        if (villageId <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid locality ID");
        return jdbc.query(SELECT + " WHERE p.village_id=? ORDER BY p.display_order", PHOTO, villageId);
    }

    @GetMapping("/photo-covers")
    public List<Photo> covers(@RequestParam List<Long> ids) {
        var distinct = ids.stream().distinct().toList();
        if (ids.isEmpty() || ids.size() > 30 || distinct.stream().anyMatch(id -> id == null || id <= 0))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide 1–30 positive locality IDs");
        String placeholders = String.join(",", java.util.Collections.nCopies(distinct.size(), "?"));
        return jdbc.query(SELECT + " WHERE p.display_order=0 AND p.village_id IN (" + placeholders + ")",
                PHOTO, distinct.toArray());
    }

    public record Photo(long villageId, String src, String thumbnail, String alt, String caption, String attribution,
            String license, String licenseUrl, String creditUrl, String takenWhen, String photoKind, int displayOrder,
            LocalDate verifiedOn) { }
}
