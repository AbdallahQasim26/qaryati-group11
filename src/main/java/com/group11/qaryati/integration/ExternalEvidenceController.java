package com.group11.qaryati.integration;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/edit-requests/evidence/wikidata")
public class ExternalEvidenceController {
    private final ExternalEvidenceService service;
    public ExternalEvidenceController(ExternalEvidenceService service) { this.service = service; }

    @GetMapping("/{villageId}")
    @PreAuthorize("hasAnyRole('VISITOR','EDITOR','VERIFIER','ADMIN')")
    public ExternalEvidenceService.CandidateResponse names(@PathVariable Long villageId) {
        return service.names(villageId);
    }
}
