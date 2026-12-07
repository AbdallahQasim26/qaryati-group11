package com.group11.qaryati.quality;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.group11.qaryati.quality.QualityDtos.*;

/** Source verification and data quality for VERIFIER and ADMIN accounts. No endpoint here publishes or edits a fact. */
@RestController
@RequestMapping("/api/v1/quality")
@PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
public class DataQualityController {
    private final DataQualityService quality;
    private final CompletenessService completeness;
    private final SourceProvenanceService sources;
    private final ConflictDetectionService conflicts;
    private final LocalityVersionService versions;

    public DataQualityController(DataQualityService quality, CompletenessService completeness, SourceProvenanceService sources,
            ConflictDetectionService conflicts, LocalityVersionService versions) {
        this.quality = quality; this.completeness = completeness; this.sources = sources; this.conflicts = conflicts; this.versions = versions;
    }

    @GetMapping("/summary")
    public Summary summary() { return quality.summary(); }

    @GetMapping("/completeness/localities/{villageId}")
    public CompletenessDtos.LocalityCompleteness completeness(@PathVariable Long villageId) {
        return completeness.locality(villageId);
    }

    @GetMapping("/completeness/summary")
    public CompletenessDtos.CatalogCompleteness completenessSummary() { return completeness.summary(); }

    @GetMapping("/completeness/governorates")
    public java.util.List<CompletenessDtos.GovernorateCompleteness> completenessByGovernorate() {
        return completeness.byGovernorate();
    }

    @GetMapping("/completeness/localities")
    public QualityDtos.Page<CompletenessDtos.LocalityCompletenessItem> completenessLocalities(
            @RequestParam(defaultValue = "0") int minScore, @RequestParam(defaultValue = "100") int maxScore,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return completeness.localities(minScore, maxScore, page, size);
    }

    @GetMapping("/missing-sources")
    public Page<MissingSource> missingSources(@RequestParam(defaultValue = "") String category,
            @RequestParam(required = false) Long villageId, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return quality.missingSources(category, villageId, page, size);
    }

    @GetMapping("/incomplete-localities")
    public Page<IncompleteLocality> incomplete(@RequestParam(defaultValue = "") String missing,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return quality.incomplete(missing, page, size);
    }

    @GetMapping("/sources")
    public Page<SourceSummary> sources(@RequestParam(defaultValue = "") String issue,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return sources.sources(issue, page, size);
    }

    @GetMapping("/sources/{id}")
    public SourceProvenance source(@PathVariable Long id) { return sources.source(id); }

    @PutMapping("/sources/{id}/classification")
    public SourceProvenance classify(@PathVariable Long id, @Valid @RequestBody ClassificationRequest body) {
        return sources.classify(id, body);
    }

    @PostMapping("/conflicts/scan")
    public ScanResult scan(@RequestParam(required = false) Long villageId) { return conflicts.scan(villageId); }

    @GetMapping("/conflicts")
    public Page<ConflictFlag> conflicts(@RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "") String category, @RequestParam(required = false) Long villageId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return conflicts.list(status, category, villageId, page, size);
    }

    @GetMapping("/conflicts/{id}")
    public ConflictFlag conflict(@PathVariable Long id) { return conflicts.get(id); }

    @PostMapping("/conflicts/{id}/review")
    public ConflictFlag review(@PathVariable Long id, @Valid @RequestBody ConflictReview body) { return conflicts.review(id, body); }

    @GetMapping("/edit-requests/{id}/conflicts")
    public ProposalConflicts proposalConflicts(@PathVariable Long id) { return conflicts.forRequest(id); }

    @GetMapping("/villages/{villageId}/versions")
    public Page<Version> versions(@PathVariable Long villageId, @RequestParam(defaultValue = "") String category,
            @RequestParam(required = false) Long recordId, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return versions.versions(villageId, category, recordId, page, size);
    }
}
