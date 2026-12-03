package com.group11.qaryati.community;

import java.util.UUID;
import com.group11.qaryati.common.validation.NoControlChars;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class CommunityInput {
    private CommunityInput() {}

    public enum Kind { MEMORY, QUESTION }
    public enum Category { HISTORY, TRADITIONS, HERITAGE, AGRICULTURE, PHOTOGRAPHS, LANDMARKS, ORAL_HISTORY, OTHER }
    public enum ReportKind { POST, REPLY, CONTACT, MESSAGE }
    public enum Reason { SPAM, HARASSMENT, INAPPROPRIATE, PRIVACY, MISLEADING, OTHER }
    public enum ContactDecision { ACCEPTED, DECLINED, CANCELLED }
    public enum ModerationDecision { REVIEWED, DISMISSED, HIDDEN }

    public record Profile(@Positive Long originId, @Positive Long residenceId, @Size(max=100) @NoControlChars(allowWhitespaceControls=true) String diaspora,
            @Size(max=500) @NoControlChars(allowWhitespaceControls=true) String bio, @Size(max=200) @NoControlChars(allowWhitespaceControls=true) String interests, Boolean showOrigin, Boolean showResidence,
            Boolean volunteer, Boolean allowContact, Boolean notifications) {}

    public record Post(@NotNull Kind kind, @NotNull Category category, @NotBlank @Size(max=160) @NoControlChars(allowWhitespaceControls=true) String title,
            @NotBlank @Size(max=6000) @NoControlChars(allowWhitespaceControls=true) String body, @Size(max=500) @NoControlChars(allowWhitespaceControls=true) String source) {}

    public record Reply(@NotBlank @Size(max=3000) @NoControlChars(allowWhitespaceControls=true) String body) {}
    public record Ambassador(@NotBlank @Size(max=200) @NoControlChars(allowWhitespaceControls=true) String expertise, @NotBlank @Size(max=100) @NoControlChars(allowWhitespaceControls=true) String languages,
            @NotBlank @Size(max=500) @NoControlChars(allowWhitespaceControls=true) String introduction, boolean available) {}
    public record Contact(@NotNull UUID recipient, @Positive long villageId, @NotBlank @Size(max=160) @NoControlChars(allowWhitespaceControls=true) String topic,
            @NotBlank @Size(max=500) @NoControlChars(allowWhitespaceControls=true) String introduction) {}
    public record Message(@NotBlank @Size(max=2000) @NoControlChars(allowWhitespaceControls=true) String body) {}
    public record Report(@NotNull ReportKind kind, @NotNull UUID target, @NotNull Reason reason) {}
    public record Moderation(@NotNull ModerationDecision decision, @NotBlank @Size(max=500) @NoControlChars(allowWhitespaceControls=true) String reason) {}
}

