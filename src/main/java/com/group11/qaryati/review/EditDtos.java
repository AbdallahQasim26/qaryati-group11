package com.group11.qaryati.review;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import com.group11.qaryati.common.validation.NoControlChars;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class EditDtos {
    private EditDtos() { }

    /** Village draft containing core geographical identity and optional historical locality classification. */
    public record VillageDraft(
            @NotBlank(message = "Arabic locality name is required") @NoControlChars @Size(max = 150) String nameAr,
            @NoControlChars @Size(max = 150) String nameEn,
            @NoControlChars @Size(max = 100) String governorate,
            @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
            @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
            @NoControlChars @Size(max = 10000) String locationDescription,
            @NoControlChars @Size(max = 10000) String nameOrigin,
            @NoControlChars @Size(max = 100) String historicalDistrict,
            @jakarta.validation.constraints.Pattern(regexp = "CURRENT|HISTORICAL|DEPOPULATED|DESTROYED|UNKNOWN") String historicalStatus,
            @jakarta.validation.constraints.Pattern(regexp = "CITY|TOWN|VILLAGE|HAMLET|CAMP|OTHER") String localityType) {

        public VillageDraft(String nameAr, String nameEn, String governorate,
                BigDecimal latitude, BigDecimal longitude,
                String locationDescription, String nameOrigin) {
            this(nameAr, nameEn, governorate, latitude, longitude, locationDescription, nameOrigin, null, null, null);
        }
    }

    public record SubmitRequest(
            @NotBlank String changeType,
            @jakarta.validation.constraints.Positive Long villageId,
            @Valid VillageDraft draft,
            @jakarta.validation.constraints.Pattern(regexp = "[a-f0-9]{32}") String baseHash,
            @Valid FactDraft fact,
            @jakarta.validation.constraints.Positive Long targetRecordId,
            @Valid Evidence evidence) { }

    /** A source identifier or a traceable inline citation, plus claim-specific evidence. */
    public record Evidence(
            @jakarta.validation.constraints.Positive Long sourceId,
            @NoControlChars @Size(max = 250) String title,
            @NoControlChars @Size(max = 180) String publisher,
            @NoControlChars @Size(max = 2000) String url,
            @jakarta.validation.constraints.Min(1800) @jakarta.validation.constraints.Max(2200) Integer publishedYear,
            @NotBlank @NoControlChars @Size(max = 4000) String note) { }

    @com.fasterxml.jackson.annotation.JsonTypeInfo(use = com.fasterxml.jackson.annotation.JsonTypeInfo.Id.NAME,
            property = "category")
    @com.fasterxml.jackson.annotation.JsonSubTypes({
        @com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = PopulationDraft.class, name = "POPULATION"),
        @com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = HistoryDraft.class, name = "HISTORY"),
        @com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = LandmarkDraft.class, name = "LANDMARK"),
        @com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = NameDraft.class, name = "ALTERNATIVE_NAME"),
        @com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = AgricultureDraft.class, name = "AGRICULTURE"),
        @com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = FacilityDraft.class, name = "FACILITY")
    })
    public sealed interface FactDraft permits PopulationDraft, HistoryDraft, LandmarkDraft, NameDraft, AgricultureDraft, FacilityDraft { }

    public record PopulationDraft(
            @NotNull @jakarta.validation.constraints.Min(0) Long populationCount,
            @NotNull @jakarta.validation.constraints.Min(1800) @jakarta.validation.constraints.Max(2200) Integer referenceYear,
            @NotBlank @jakarta.validation.constraints.Pattern(regexp = "CENSUS|ESTIMATE|PROJECTION|UNKNOWN",
                    message = "Observation type must be CENSUS, ESTIMATE, PROJECTION, or UNKNOWN") String observationType,
            @NoControlChars @Size(max = 10000) String notes) implements FactDraft { }

    public record HistoryDraft(
            @jakarta.validation.constraints.Min(-10000) @jakarta.validation.constraints.Max(2200) Integer eventYear,
            @NotBlank @NoControlChars @Size(max = 220) String title,
            @NotBlank @NoControlChars @Size(max = 10000) String description) implements FactDraft { }

    public record LandmarkDraft(
            @NotBlank @NoControlChars @Size(max = 200) String name,
            @NotBlank @NoControlChars @Size(max = 80) String landmarkCategory,
            @NotBlank @NoControlChars @Size(max = 10000) String description) implements FactDraft { }

    public record NameDraft(
            @NotBlank @NoControlChars @Size(max = 180) String name,
            @NotBlank @jakarta.validation.constraints.Pattern(regexp = "ar|en") String languageCode,
            @NotBlank @jakarta.validation.constraints.Pattern(regexp = "FORMER|ALTERNATIVE|TRANSLITERATION") String nameKind) implements FactDraft { }

    /** Sourced village agriculture, crops, crafts, or industries proposal. */
    public record AgricultureDraft(
            @NotBlank @NoControlChars @Size(max = 150) String itemName,
            @NoControlChars @Size(max = 10000) String description) implements FactDraft { }

    /** Sourced village public facilities proposal. */
    public record FacilityDraft(
            @NotBlank @NoControlChars @Size(max = 180) String facilityName,
            @NotBlank @NoControlChars @Size(max = 90) String facilityType,
            @NoControlChars @Size(max = 10000) String description) implements FactDraft { }

    public record ReviewRequest(
            @NotBlank String decision,
            @NoControlChars @Size(max = 2000) String comment,
            @Valid Evidence evidence) { }

    public record RequestItem(
            Long id, Long villageId, Long editorId,
            String editorName, String changeType, String status,
            String proposedName, OffsetDateTime createdAt,
            String decision, String reviewComment, OffsetDateTime reviewedAt,
            Long reviewerId, String reviewerName, String category, Long sourceId) { }

    public record RequestDetail(RequestItem request, VillageDraft proposed,
            VillageDraft current, boolean conflict, FactDraft fact,
            Long targetRecordId, String baseline, Evidence evidence,
            java.util.Map<String, Object> currentFact,
            java.util.Map<String, Object> publication) { }

    public record RequestPage(java.util.List<RequestItem> content,int number,int size,
            long totalElements,long totalPages,boolean first,boolean last) { }
}
