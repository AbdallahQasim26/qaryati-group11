package com.group11.qaryati.review.strategy;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import com.group11.qaryati.review.EditDtos.FactDraft;
import com.group11.qaryati.review.EditDtos.NameDraft;
import com.group11.qaryati.review.EvidenceService;

/**
 * Concrete strategy for alternative, historical, and transliterated names of localities.
 * 
 * @author AliFoq
 */
@Component
public class NamePublicationStrategy extends AbstractFactPublicationStrategy {

    private static final List<String> COLUMNS = List.of("name", "language_code", "name_kind");
    private static final List<String> CONFLICT_COLUMNS = List.of("name", "language_code");
    private static final Set<String> NORMALIZED = Set.of("name");

    private static final RowMapper<FactDraft> MAPPER = (rs, i) -> new NameDraft(
            rs.getString("name"),
            rs.getString("language_code"),
            rs.getString("name_kind")
    );

    public NamePublicationStrategy(JdbcTemplate jdbc) {
        super(jdbc);
    }

    @Override
    public String category() {
        return "ALTERNATIVE_NAME";
    }

    @Override
    public Class<? extends FactDraft> draftType() {
        return NameDraft.class;
    }

    @Override
    public String targetTable() {
        return "village_names";
    }

    @Override
    public String proposalTable() {
        return "edit_name_proposals";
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
        NameDraft n = (NameDraft) draft;
        return Arrays.asList(clean(n.name()), n.languageCode(), n.nameKind());
    }

    @Override
    public RowMapper<FactDraft> rowMapper() {
        return MAPPER;
    }

    @Override
    public void protectPreconditions(Long villageId, Long targetId, FactDraft draft) {
        NameDraft name = (NameDraft) draft;
        if (targetId != null && "CURRENT".equals(getCurrent(villageId, targetId).get("name_kind"))) {
            throw EvidenceService.bad("Canonical names require a VILLAGE identity proposal");
        }
        String column = "ar".equals(name.languageCode()) ? "name_ar" : "name_en";
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT qaryati_normalize(" + column + ")=qaryati_normalize(?) FROM villages WHERE id=?",
                Boolean.class, name.name(), villageId))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Name already matches this locality's canonical name");
        }
    }
}
