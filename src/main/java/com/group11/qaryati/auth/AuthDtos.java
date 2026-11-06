package com.group11.qaryati.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class AuthDtos {
    private AuthDtos() { }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 120) String displayName,
            @NotBlank @Size(min = 12, max = 72) String password) {
        @Override public String toString() { return "RegisterRequest[credentials redacted]"; }
    }

    public record LoginRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 72) String password) {
        @Override public String toString() { return "LoginRequest[credentials redacted]"; }
    }

    public record UserResponse(Long id, String email, String displayName, String role) {
        public static UserResponse of(AppUser user) {
            return new UserResponse(user.getId(), user.getEmail(),
                    user.getDisplayName(), user.getRole());
        }
    }

    public record LoginResponse(String tokenType, String accessToken,
                                Instant expiresAt, UserResponse user) {
        @Override public String toString() { return "LoginResponse[token redacted]"; }
    }

    public record SessionResponse(boolean authenticated, UserResponse user) { }

    public record ChangeRoleRequest(@NotBlank @Size(max=20) String role,
            @Size(max=2000) String reason, @jakarta.validation.constraints.PositiveOrZero Long expectedVersion) { }

    public record UserPageResponse(java.util.List<UserResponse> content, int number, int size,
            long totalElements, int totalPages, boolean first, boolean last) {
        public static UserPageResponse of(org.springframework.data.domain.Page<UserResponse> page) {
            return new UserPageResponse(page.getContent(), page.getNumber(), page.getSize(),
                    page.getTotalElements(), page.getTotalPages(), page.isFirst(), page.isLast());
        }
    }
}
