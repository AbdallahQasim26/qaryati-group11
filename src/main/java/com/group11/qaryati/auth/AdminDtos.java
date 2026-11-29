package com.group11.qaryati.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

public final class AdminDtos {
    private AdminDtos() { }
    public record User(Long id, String email, String displayName, String role, boolean active,
            long version, OffsetDateTime createdAt) { }
    public record AccountChange(@NotNull Boolean active, @NotBlank @Size(max=2000) String reason,
            @NotNull @PositiveOrZero Long expectedVersion) { }
    public record Page<T>(List<T> content, int number, int size, long totalElements,
            long totalPages, boolean first, boolean last) {
        static <T> Page<T> of(List<T> content, int page, int size, long total) {
            long pages=(total+size-1)/size;
            return new Page<>(content,page,size,total,pages,page==0,(long)page+1>=pages);
        }
    }
    public record Overview(long users, long activeUsers, long localities, long pending,
            long approved, long rejected, List<Activity> recentActivity, long contributions,
            long moderationDecisions, List<DailyActivity> dailyActivity) { }
    public record DailyActivity(java.time.LocalDate date, long submitted, long approved, long rejected) { }
    public record Activity(String eventId, String action, Long actorId, String actorName,
            String targetType, Long targetId, String reason, String previousValue,
            String newValue, OffsetDateTime occurredAt) { }
    public record Quality(Long id, String nameAr, String governorate, String historicalDistrict,
            boolean incomplete, boolean missingEvidence, boolean unverifiedLocation,
            boolean possibleDuplicate, String nameEn) { }
    public record QualityOverview(long incomplete, long missingEvidence, long unverifiedLocation,
            long possibleDuplicates, Page<Quality> records) { }
}
