package com.group11.qaryati.review.strategy;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import com.group11.qaryati.review.EditDtos.FactDraft;
import com.group11.qaryati.review.EditDtos.LandmarkDraft;

/**
 * Concrete strategy for Palestinian locality landmarks, archaeological sites, and shrines.
 * 
 * @author AliFoq
 */
@Component
public class LandmarkPublicationStrategy extends AbstractFactPublicationStrategy {

    private static final List<String> COLUMNS = List.of("name", "category", "description");
    private static final List<String> CONFLICT_COLUMNS = List.of("name", "source_id");
    private static final Set<String> NORMALIZED = Set.of("name");

    private static final RowMapper<FactDraft> MAPPER = (rs, i) -> new LandmarkDraft(
            rs.getString("name"),
            rs.getString("category"),
            rs.getString("description")
    );

    public LandmarkPublicationStrategy(JdbcTemplate jdbc) {
        super(jdbc);
    }

    @Override
    public String category() {
        return "LANDMARK";
    }

    @Override
    public Class<? extends FactDraft> draftType() {
        return LandmarkDraft.class;
    }

    @Override
    public String targetTable() {
        return "village_landmarks";
    }

    @Override
    public String proposalTable() {
        return "edit_landmark_proposals";
    }

    @Override
    public List<String> proposalColumns() {
        return COLUMNS;
    }

    @Override
    public List<String> conflictColumns() {
        return CONFLICT_COLUMNS;
    }

    @Override
    protected Set<String> normalizedColumns() {
        return NORMALIZED;
    }

    @Override
    public List<Object> extractValues(FactDraft draft) {
        LandmarkDraft l = (LandmarkDraft) draft;
        return Arrays.asList(clean(l.name()), clean(l.landmarkCategory()), clean(l.description()));
    }

    @Override
    public RowMapper<FactDraft> rowMapper() {
        return MAPPER;
    }
}
