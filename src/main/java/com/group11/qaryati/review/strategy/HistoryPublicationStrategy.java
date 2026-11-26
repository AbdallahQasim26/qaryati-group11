package com.group11.qaryati.review.strategy;

import java.time.Year;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import com.group11.qaryati.review.EditDtos.FactDraft;
import com.group11.qaryati.review.EditDtos.HistoryDraft;
import com.group11.qaryati.review.EvidenceService;

/**
 * Concrete strategy for Palestinian locality historical timeline events.
 * 
 * @author AliFoq
 */
@Component
public class HistoryPublicationStrategy extends AbstractFactPublicationStrategy {

    private static final List<String> COLUMNS = List.of("event_year", "title", "description");
    private static final List<String> CONFLICT_COLUMNS = List.of("event_year", "title", "source_id");
    private static final Set<String> NORMALIZED = Set.of("title");

    private static final RowMapper<FactDraft> MAPPER = (rs, _) -> new HistoryDraft(
            rs.getObject("event_year", Integer.class),
            rs.getString("title"),
            rs.getString("description")
    );

    public HistoryPublicationStrategy(JdbcTemplate jdbc) {
        super(jdbc);
    }

    @Override
    public String category() {
        return "HISTORY";
    }

    @Override
    public Class<? extends FactDraft> draftType() {
        return HistoryDraft.class;
    }

    @Override
    public String targetTable() {
        return "village_history_events";
    }

    @Override
    public String proposalTable() {
        return "edit_history_proposals";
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
        HistoryDraft h = (HistoryDraft) draft;
        return Arrays.asList(h.eventYear(), clean(h.title()), clean(h.description()));
    }

    @Override
    public RowMapper<FactDraft> rowMapper() {
        return MAPPER;
    }

    @Override
    public void validateDraft(FactDraft draft) {
        HistoryDraft h = (HistoryDraft) draft;
        int currentYear = Year.now(ZoneOffset.UTC).getValue();
        if (h.eventYear() != null && h.eventYear() > currentYear) {
            throw EvidenceService.bad("Historical events cannot have a future year");
        }
    }
}
