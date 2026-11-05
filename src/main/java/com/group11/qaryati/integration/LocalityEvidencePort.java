package com.group11.qaryati.integration;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** External candidates are evidence for a proposal, never instructions to publish. */
public interface LocalityEvidencePort {
    NameEvidence fetchNames(String externalId);

    record EvidenceSource(String title, String publisher, String url,
            LocalDate retrievedOn, String license) { }
    record NameCandidate(String name, String languageCode, String origin) { }
    record NameEvidence(String provider, String externalId, long revision,
            Instant fetchedAt, EvidenceSource source, List<NameCandidate> names) { }
}
