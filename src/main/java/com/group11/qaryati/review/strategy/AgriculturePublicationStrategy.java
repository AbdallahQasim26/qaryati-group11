package com.group11.qaryati.review.strategy;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import com.group11.qaryati.review.EditDtos.AgricultureDraft;
import com.group11.qaryati.review.EditDtos.FactDraft;

/**
 * Concrete strategy for Palestinian locality agricultural produce, crops, crafts, and traditional industries.
 * 
 * @author AliFoq
 */
@Component
public class AgriculturePublicationStrategy extends AbstractFactPublicationStrategy {

    private static final List<String> COLUMNS = List.of("item_name", "description");
    private static final List<String> CONFLICT_COLUMNS = List.of("item_name", "source_id");
    private static final Set<String> NORMALIZED = Set.of("item_name");

    private static final RowMapper<FactDraft> MAPPER = (rs, i) -> new AgricultureDraft(
            rs.getString("item_name"),
            rs.getString("description")
    );

    public AgriculturePublicationStrategy(JdbcTemplate jdbc) {
        super(jdbc);
    }

    @Override
    public String category() {
        return "AGRICULTURE";
    }

    @Override
    public Class<? extends FactDraft> draftType() {
        return AgricultureDraft.class;
    }

    @Override
    public String targetTable() {
        return "village_agriculture";
    }

    @Override
    public String proposalTable() {
        return "edit_agriculture_proposals";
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
        AgricultureDraft a = (AgricultureDraft) draft;
        return Arrays.asList(clean(a.itemName()), clean(a.description()));
    }

    @Override
    public RowMapper<FactDraft> rowMapper() {
        return MAPPER;
    }
}
