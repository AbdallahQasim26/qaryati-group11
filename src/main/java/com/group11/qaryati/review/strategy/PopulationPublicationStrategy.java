package com.group11.qaryati.review.strategy;

import java.time.Year;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import com.group11.qaryati.review.EditDtos.FactDraft;
import com.group11.qaryati.review.EditDtos.PopulationDraft;
import com.group11.qaryati.review.EvidenceService;

/**
 * Concrete strategy for Palestinian locality population census and demographic observations.
 * 
 * @author AliFoq
 */
@Component
public class PopulationPublicationStrategy extends AbstractFactPublicationStrategy {

    private static final List<String> COLUMNS = List.of("population_count", "reference_year", "observation_type", "notes");
    private static final List<String> CONFLICT_COLUMNS = List.of("reference_year", "source_id");

    private static final RowMapper<FactDraft> MAPPER = (rs, i) -> new PopulationDraft(
            rs.getLong("population_count"),
            rs.getInt("reference_year"),
            rs.getString("observation_type"),
            rs.getString("notes")
    );

    public PopulationPublicationStrategy(JdbcTemplate jdbc) {
        super(jdbc);
    }

    @Override
    public String category() {
        return "POPULATION";
    }

    @Override
    public Class<? extends FactDraft> draftType() {
        return PopulationDraft.class;
    }

    @Override
    public String targetTable() {
        return "village_population";
    }

    @Override
    public String proposalTable() {
        return "edit_population_proposals";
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
    public List<Object> extractValues(FactDraft draft) {
        PopulationDraft p = (PopulationDraft) draft;
        return Arrays.asList(p.populationCount(), p.referenceYear(), p.observationType(), clean(p.notes()));
    }

    @Override
    public RowMapper<FactDraft> rowMapper() {
        return MAPPER;
    }

    @Override
    public void validateDraft(FactDraft draft) {
        PopulationDraft p = (PopulationDraft) draft;
        int currentYear = Year.now(ZoneOffset.UTC).getValue();
        if (p.referenceYear() > currentYear && !"PROJECTION".equals(p.observationType())) {
            throw EvidenceService.bad("Future population observations must be marked PROJECTION");
        }
    }
}
