package com.group11.qaryati.review;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Resolves a citation; never downloads a user-supplied URL or asserts its truth. */
@Service
public class EvidenceService {
    private final JdbcTemplate jdbc;
    public EvidenceService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Long resolve(EditDtos.Evidence evidence) {
        if (evidence == null || evidence.note() == null || evidence.note().isBlank()) {
            throw bad("Traceable evidence and a claim-specific note are required");
        }
        if (evidence.sourceId() != null) {
            if (evidence.title() != null || evidence.url() != null || evidence.publisher() != null || evidence.publishedYear() != null) {
                throw bad("Use sourceId or inline source fields, not both");
            }
            var sources = jdbc.queryForList("SELECT * FROM sources WHERE id=?", evidence.sourceId());
            if (sources.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence source not found");
            var source = sources.getFirst();
            traceable((String)source.get("title"), (String)source.get("publisher"), (String)source.get("url"), (Integer)source.get("published_year"));
            return evidence.sourceId();
        }
        String title = clean(evidence.title()), publisher = clean(evidence.publisher()), url = clean(evidence.url());
        traceable(title, publisher, url, evidence.publishedYear());
        if (url == null) {
            // Same-locality submissions are serialized by the owning contribution transaction.
            var existing=jdbc.queryForList("SELECT id FROM sources WHERE url IS NULL AND title=? AND publisher=? AND published_year=? ORDER BY id LIMIT 1",
                Long.class,title,publisher,evidence.publishedYear());
            return existing.isEmpty()?jdbc.queryForObject(
                "INSERT INTO sources(title,publisher,published_year) VALUES (?,?,?) RETURNING id",
                Long.class, title, publisher, evidence.publishedYear()):existing.getFirst();
        }
        jdbc.update("INSERT INTO sources(title,publisher,url,published_year) VALUES (?,?,?,?) ON CONFLICT(url) DO NOTHING",
                title, publisher, url, evidence.publishedYear());
        return jdbc.queryForObject("SELECT id FROM sources WHERE url=?", Long.class, url);
    }

    private void traceable(String title, String publisher, String url, Integer year) {
        if (title == null || title.isBlank() || (clean(url) == null && (clean(publisher) == null || year == null))) {
            throw bad("Evidence needs a title and HTTP(S) URL, or publisher and publication year");
        }
        if (clean(url) != null) {
            try {
                URI uri = URI.create(url);
                if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                        || uri.getHost() == null || uri.getUserInfo() != null) throw bad("Invalid evidence URL");
            } catch (IllegalArgumentException ex) { throw bad("Invalid evidence URL"); }
        }
    }

    public EditDtos.Evidence get(Long request) {
        return jdbc.query("""
            SELECT s.id,s.title,s.publisher,s.url,s.published_year,r.evidence_note
            FROM edit_requests r JOIN sources s ON s.id=r.evidence_source_id WHERE r.id=?
            """, (rs,i) -> new EditDtos.Evidence(rs.getLong(1),rs.getString(2),rs.getString(3),
                rs.getString(4),rs.getObject(5,Integer.class),rs.getString(6)),request).stream().findFirst().orElse(null);
    }
    public static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public static ResponseStatusException bad(String reason) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason); }
}
