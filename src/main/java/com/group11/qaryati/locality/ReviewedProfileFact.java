package com.group11.qaryati.locality;

import com.group11.qaryati.review.EditDtos;
import com.group11.qaryati.review.strategy.AgriculturePublicationStrategy;
import com.group11.qaryati.review.strategy.FacilityPublicationStrategy;
import com.group11.qaryati.review.strategy.LandmarkPublicationStrategy;
import com.group11.qaryati.review.strategy.FactPublicationStrategy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;

/** Reviewed, append-only additions use the same public columns and draft types as community proposals. */
public record ReviewedProfileFact(String kind, String name, String category, String description, String source) {
    enum Plan { ADD, MATCH, CONFLICT }
    public boolean valid() {
        if (kind == null || !text(description, 3000)) return false;
        return switch (kind) {
            case "LANDMARK" -> text(name, 200) && text(category, 80);
            case "AGRICULTURE" -> text(name, 150) && category == null;
            case "FACILITY" -> text(name, 180) && text(category, 90);
            default -> false;
        };
    }

    public String key() {
        return kind + ":" + LocalityImporter.normalize(name);
    }

    Plan plan(JdbcTemplate db, Long id, String sourceUrl) {
        if (id == null) return Plan.ADD;
        var strategy = strategy(db);
        var columns = strategy.proposalColumns();
        var values = strategy.extractValues(draft());
        var existing = db.queryForList("SELECT " + String.join(",", columns) + ", s.url FROM "
                + strategy.targetTable() + " t LEFT JOIN sources s ON t.source_id=s.id WHERE t.village_id=?"
                + " AND qaryati_normalize(t." + columns.getFirst() + ")=qaryati_normalize(?)", id, values.getFirst());
        if (existing.isEmpty()) return Plan.ADD;
        for (var row : existing) {
            if (!Objects.equals(row.get("url"), sourceUrl)) continue;
            if (columns.stream().map(row::get).toList().equals(values)) return Plan.MATCH;
        }
        return Plan.CONFLICT;
    }

    void insert(JdbcTemplate db, long id, long sourceId) {
        var strategy = strategy(db);
        List<Object> values = new ArrayList<>(strategy.extractValues(draft()));
        values.add(sourceId);
        values.add(id);
        db.update("INSERT INTO " + strategy.targetTable() + " (" + String.join(",", strategy.proposalColumns())
                + ",source_id,village_id) VALUES (" + String.join(",", Collections.nCopies(values.size(), "?")) + ")",
                values.toArray());
    }

    private FactPublicationStrategy strategy(JdbcTemplate db) {
        return switch (kind) {
            case "LANDMARK" -> new LandmarkPublicationStrategy(db);
            case "AGRICULTURE" -> new AgriculturePublicationStrategy(db);
            case "FACILITY" -> new FacilityPublicationStrategy(db);
            default -> throw new IllegalArgumentException("Unsupported reviewed fact");
        };
    }

    private EditDtos.FactDraft draft() {
        return switch (kind) {
            case "LANDMARK" -> new EditDtos.LandmarkDraft(name, category, description);
            case "AGRICULTURE" -> new EditDtos.AgricultureDraft(name, description);
            case "FACILITY" -> new EditDtos.FacilityDraft(name, category, description);
            default -> throw new IllegalArgumentException("Unsupported reviewed fact");
        };
    }

    private static boolean text(String value, int limit) {
        return value != null && !value.isBlank() && value.length() <= limit
                && value.codePoints().noneMatch(Character::isISOControl);
    }
}
