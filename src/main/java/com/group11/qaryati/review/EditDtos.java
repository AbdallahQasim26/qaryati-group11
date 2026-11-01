package com.group11.qaryati.review;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class EditDtos {
    private EditDtos() { }

    public record VillageDraft(
            @NotBlank @Size(max = 150) String nameAr,
            @Size(max = 150) String nameEn,
            @NotBlank @Size(max = 100) String governorate,
            @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
            @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
            @Size(max = 10000) String locationDescription,
            @Size(max = 10000) String nameOrigin) { }

    public record SubmitRequest(
            @NotBlank String changeType,
            @jakarta.validation.constraints.Positive Long villageId,
            @NotNull @Valid VillageDraft draft,
            @jakarta.validation.constraints.Pattern(regexp = "[a-f0-9]{32}") String baseHash) { }

    public record ReviewRequest(
            @NotBlank String decision,
            @Size(max = 2000) String comment) { }

    public record RequestItem(
            Long id, Long villageId, Long editorId,
            String editorName, String changeType, String status,
            String proposedName, OffsetDateTime createdAt,
            String decision, String reviewComment, OffsetDateTime reviewedAt,
            Long reviewerId, String reviewerName) { }

    public record RequestDetail(RequestItem request, VillageDraft proposed,
            VillageDraft current, boolean conflict) { }
}
