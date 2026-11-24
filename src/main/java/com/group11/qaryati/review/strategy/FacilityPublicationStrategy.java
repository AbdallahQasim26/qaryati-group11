package com.group11.qaryati.review.strategy;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import com.group11.qaryati.review.EditDtos.FacilityDraft;
import com.group11.qaryati.review.EditDtos.FactDraft;

/**
 * Concrete strategy for Palestinian locality public institutions and communal facilities.
 * 
 * @author AliFoq
 */
@Component
public class FacilityPublicationStrategy extends AbstractFactPublicationStrategy {

    private static final List<String> COLUMNS = List.of("facility_name", "facility_type", "description");
    private static final List<String> CONFLICT_COLUMNS = List.of("facility_name", "facility_type", "source_id");
    private static final Set<String> NORMALIZED = Set.of("facility_name");

    private static final RowMapper<FactDraft> MAPPER = (rs, i) -> new FacilityDraft(
            rs.getString("facility_name"),
            rs.getString("facility_type"),
            rs.getString("description")
    );

    public FacilityPublicationStrategy(JdbcTemplate jdbc) {
        super(jdbc);
    }

    @Override
    public String category() {
        return "FACILITY";
    }

    @Override
    public Class<? extends FactDraft> draftType() {
        return FacilityDraft.class;
    }

    @Override
    public String targetTable() {
        return "village_facilities";
    }

    @Override
    public String proposalTable() {
        return "edit_facility_proposals";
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
        FacilityDraft f = (FacilityDraft) draft;
        return Arrays.asList(clean(f.facilityName()), clean(f.facilityType()), clean(f.description()));
    }

    @Override
    public RowMapper<FactDraft> rowMapper() {
        return MAPPER;
    }
}
