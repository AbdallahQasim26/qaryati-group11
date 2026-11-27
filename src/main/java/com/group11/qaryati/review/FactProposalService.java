package com.group11.qaryati.review;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.review.EditDtos.*;
import com.group11.qaryati.review.strategy.FactInspector;
import com.group11.qaryati.review.strategy.FactPublicationStrategy;

/** 
 * Typed relational proposal coordinator delegating read inspection to {@link FactInspector}
 * and write publication to {@link FactPublicationStrategy} instances (ISP / OCP / SRP).
 */
@Service
public class FactProposalService {
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Map<String, FactPublicationStrategy> strategiesByCategory = new HashMap<>();
    private final Map<String, FactInspector> inspectorsByCategory = new HashMap<>();
    private final Map<Class<? extends FactDraft>, FactPublicationStrategy> strategiesByDraftType = new HashMap<>();

    public FactProposalService(JdbcTemplate jdbc, List<FactPublicationStrategy> strategies) {
        this(jdbc, strategies, JsonMapper.builder().build());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public FactProposalService(JdbcTemplate jdbc, List<FactPublicationStrategy> strategies, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json != null ? json : JsonMapper.builder().build();
        for (FactPublicationStrategy s : strategies) {
<<<<<<< HEAD
            String key = s.category().toUpperCase(Locale.ROOT);
            strategiesByCategory.put(key, s);
            inspectorsByCategory.put(key, s);
            strategiesByDraftType.put(s.draftType(), s);
=======
            if (strategiesByCategory.putIfAbsent(s.category().toUpperCase(Locale.ROOT), s) != null
                    || strategiesByDraftType.putIfAbsent(s.draftType(), s) != null) {
                throw new IllegalStateException("Duplicate fact publication strategy for " + s.category());
            }
>>>>>>> refs/remotes/origin/main
        }
    }

    public FactInspector getInspector(String category) {
        if (category == null) throw EvidenceService.bad("Unsupported fact category");
        FactInspector inspector = inspectorsByCategory.get(category.trim().toUpperCase(Locale.ROOT));
        if (inspector == null) throw EvidenceService.bad("Unsupported fact category");
        return inspector;
    }

    public FactPublicationStrategy getStrategy(String category) {
        if (category == null) throw EvidenceService.bad("Unsupported fact category");
        FactPublicationStrategy strategy = strategiesByCategory.get(category.trim().toUpperCase(Locale.ROOT));
        if (strategy == null) throw EvidenceService.bad("Unsupported fact category");
        return strategy;
    }

    public FactPublicationStrategy getStrategy(FactDraft draft) {
        if (draft == null) throw EvidenceService.bad("Unsupported fact category");
        FactPublicationStrategy strategy = strategiesByDraftType.get(draft.getClass());
        if (strategy == null) throw EvidenceService.bad("Unsupported fact category");
        return strategy;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PublishedFact inspect(Long village, String category, Long record) {
        return getInspector(category).inspect(village, record);
    }

    public void lockVillage(Long village) {
        if (village == null) throw EvidenceService.bad("A fact requires an exact villageId");
        if (jdbc.queryForList("SELECT id FROM villages WHERE id=? FOR UPDATE", Long.class, village).isEmpty())
            throw new ResourceNotFoundException("Village not found");
    }

    public Prepared prepare(SubmitRequest body, Long source) {
        FactPublicationStrategy strategy = getStrategy(body.fact());
        strategy.validateDraft(body.fact());
        Long target = body.targetRecordId();
        if (body.draft() != null) throw EvidenceService.bad("Supply fact or village draft, not both");
        String type = body.changeType().trim().toUpperCase(Locale.ROOT);
        if (!(type.equals("ADD_FACT") || type.equals("CORRECT_FACT")))
            throw EvidenceService.bad("Facts support ADD_FACT or CORRECT_FACT");
        if (type.equals("ADD_FACT") && (target != null || body.baseHash() != null))
            throw EvidenceService.bad("ADD_FACT cannot specify targetRecordId or baseHash");
        if (type.equals("CORRECT_FACT") && target == null)
            throw EvidenceService.bad("CORRECT_FACT requires targetRecordId");
        String before = target == null ? null : strategy.snapshot(body.villageId(), target);
        String hash = target == null ? null : strategy.computeHash(body.villageId(), target);
        if (target != null && body.baseHash() != null && !body.baseHash().equals(hash))
            throw new ConflictException("Published fact changed before submission");
        strategy.protectPreconditions(body.villageId(), target, body.fact());
        strategy.checkConflicts(body.villageId(), target, body.fact(), source);
        if (target != null && strategy.sameValues(body.fact(), source, strategy.getCurrent(body.villageId(), target)))
            throw new ConflictException("Correction does not change the published fact");
        String key = sha256(json.writeValueAsString(Arrays.asList(body.villageId(), strategy.category(), target, source, strategy.extractValues(body.fact()))));
        return new Prepared(strategy.category(), hash, key, before);
    }

    public void store(Long request, SubmitRequest body) {
        getStrategy(body.fact()).storeProposal(request, body.targetRecordId(), body.fact());
    }

    public FactDraft proposed(Long request, String category) {
        return getInspector(category).getProposed(request);
    }

    public Long target(Long request, String category) {
        return getInspector(category).getTargetRecordId(request);
    }

    public Map<String, Object> current(String category, Long village, Long target) {
        return target == null ? null : getInspector(category).getCurrent(village, target);
    }

    public boolean stale(Long request, String category, Long village, String baseline) {
        return getInspector(category).isStale(request, village, baseline);
    }

    public Published publish(Long request, String category, Long village, Long source, String baseline) {
        FactPublicationStrategy strategy = getStrategy(category);
        FactDraft draft = strategy.getProposed(request);
        return strategy.publish(request, village, source, baseline, draft);
    }

    public static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public record Prepared(String category, String baseline, String key, String before) { }
    public record Published(Long recordId, String before, String after) { }
    public record PublishedFact(Long villageId, String category, Long recordId, Long sourceId, FactDraft fact, String baseline) { }
}
