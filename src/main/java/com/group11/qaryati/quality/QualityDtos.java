package com.group11.qaryati.quality;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

public final class QualityDtos {
    private QualityDtos() { }

    public record Page<T>(List<T> content, int number, int size, long totalElements,
            long totalPages, boolean first, boolean last) {
        static <T> Page<T> of(List<T> content, int page, int size, long total) {
            long pages = (total + size - 1) / size;
            return new Page<>(content, page, size, total, pages, page == 0, (long) page + 1 >= pages);
        }
    }

    public record Person(Long id, String displayName) { }

    /* ---------- Sources ---------- */

    public record ClassificationRequest(
            @NotBlank @Pattern(regexp = "OFFICIAL_STATISTICS|GOVERNMENT_RECORD|ARCHIVAL_DOCUMENT|ACADEMIC_PUBLICATION"
                    + "|REFERENCE_WORK|GEOGRAPHIC_DATABASE|NEWS_MEDIA|ORAL_TESTIMONY|COMMUNITY_CONTRIBUTION|OTHER") String sourceType,
            @NotBlank @Pattern(regexp = "PRIMARY|SECONDARY|TERTIARY") String provenanceLevel,
            @Size(max = 2000) String note,
            @NotBlank @Size(max = 2000) String reason,
            @PositiveOrZero Long expectedVersion) { }

    public record Classification(String sourceType, String provenanceLevel, String note,
            Person classifiedBy, OffsetDateTime classifiedAt, long version) { }

    public record ClassificationChange(Long id, String previousType, String previousLevel, String newType,
            String newLevel, String reason, Person changedBy, OffsetDateTime changedAt) { }

    public record SourceSummary(Long id, String title, String publisher, String url, Integer publishedYear,
            String sourceType, String provenanceLevel, List<String> issues, long usageCount) { }

    public record SourceProvenance(Long id, String title, String publisher, String url, Integer publishedYear,
            java.time.LocalDate retrievedOn, String license, Classification classification,
            List<String> issues, Map<String, Long> usage, List<ClassificationChange> history) { }

    /* ---------- Conflicts ---------- */

    public record ConflictFlag(Long id, Long villageId, String villageNameAr, String category, String conflictType,
            List<Long> recordIds, JsonNode details, String status, OffsetDateTime detectedAt,
            OffsetDateTime lastDetectedAt, Person reviewedBy, OffsetDateTime reviewedAt, String reviewNote,
            Long linkedRequestId, OffsetDateTime obsoleteAt) { }

    public record ConflictReview(
            @NotBlank @Pattern(regexp = "DISMISSED|CORRECTION_REQUESTED") String decision,
            @NotBlank @Size(max = 2000) String note,
            @jakarta.validation.constraints.Positive Long linkedRequestId) { }

    public record ScanResult(long detected, long newFlags, long obsoleteFlags, long openFlags) { }

    public record ConflictingRecord(Long recordId, Map<String, Object> values, Long sourceId) { }

    public record ProposalConflicts(Long requestId, String category, String status, Long targetRecordId,
            List<ConflictingRecord> conflictingRecords, List<ConflictFlag> unresolvedFlags) { }

    /* ---------- Version history ---------- */

    public record Evidence(Long sourceId, String title, String publisher, String url, Integer publishedYear,
            String sourceType, String provenanceLevel, String note) { }

    public record Version(Long requestId, String category, String changeType, Long recordId, Long version,
            Person contributor, Person reviewer, OffsetDateTime submittedAt, OffsetDateTime approvedAt,
            OffsetDateTime publishedAt, String changeReason, Evidence evidence, boolean snapshotAvailable,
            JsonNode before, JsonNode after) { }

    /* ---------- Data quality ---------- */

    public record MissingSource(String category, Long villageId, String villageNameAr, Long recordId, String label) { }

    public record IncompleteLocality(Long villageId, String nameAr, String nameEn, List<String> missing) { }

    public record Summary(long localities, long incompleteLocalities, long localitiesWithoutSourceLinks,
            Map<String, Long> recordsMissingSources, long sources, long unclassifiedSources,
            long sourcesWithProvenanceIssues, long openConflicts, long correctionRequestedConflicts) { }
}
