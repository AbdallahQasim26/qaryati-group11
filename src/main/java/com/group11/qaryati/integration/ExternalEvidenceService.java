package com.group11.qaryati.integration;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import com.group11.qaryati.common.exception.ExternalServiceException;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;

@Service
public class ExternalEvidenceService {
    private final JdbcTemplate jdbc;
    private final LocalityEvidencePort evidence;

    public ExternalEvidenceService(JdbcTemplate jdbc, LocalityEvidencePort evidence) {
        this.jdbc = jdbc;
        this.evidence = evidence;
    }

    // Deliberately no transaction: do not hold database locks/connections during network I/O.
    @PreAuthorize("hasAnyRole('VISITOR','EDITOR','VERIFIER','ADMIN')")
    public CandidateResponse names(Long villageId) {
        if (villageId == null || villageId <= 0) {
            throw new ValidationException("Invalid locality identifier");
        }
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM villages WHERE id=?)",
                Boolean.class, villageId))) {
            throw new ResourceNotFoundException("Village not found");
        }
        var ids = jdbc.queryForList("SELECT external_id FROM locality_external_ids WHERE village_id=? AND provider='WIKIDATA'",
                String.class, villageId);
        if (ids.isEmpty()) {
            throw new ResourceNotFoundException("Locality has no documented Wikidata identifier");
        }
        var result = evidence.fetchNames(ids.getFirst());
        if (result==null || !"WIKIDATA".equals(result.provider()) || !ids.getFirst().equals(result.externalId())
                || result.source()==null || result.revision()<=0) {
            throw new ExternalServiceException("External evidence source returned an unexpected identity");
        }
        var source = result.source();
        var suggested = new SuggestedEvidence(source.title(), source.publisher(), source.url(),
                "Wikidata " + result.externalId() + " revision " + result.revision()
                + "; retrieved " + source.retrievedOn() + "; structured data " + source.license()
                + ". Candidate name requires independent human identity/evidence review.");
        return new CandidateResponse(villageId, true, result, suggested);
    }

    public record SuggestedEvidence(String title, String publisher, String url, String note) { }
    public record CandidateResponse(Long villageId, boolean requiresHumanReview,
            LocalityEvidencePort.NameEvidence evidence, SuggestedEvidence suggestedEvidence) { }
}
