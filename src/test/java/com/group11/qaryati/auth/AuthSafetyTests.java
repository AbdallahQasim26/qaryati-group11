package com.group11.qaryati.auth;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AuthSafetyTests {
    @Test void credentialAndTokenStringRepresentationsAreRedacted() {
        String secret = "sensitive-test-value";
        assertThat(new AuthDtos.RegisterRequest("test@example.test", "Test", secret).toString()).doesNotContain(secret);
        assertThat(new AuthDtos.LoginRequest("test@example.test", secret).toString()).doesNotContain(secret);
        assertThat(new AuthDtos.LoginResponse("Bearer", secret, Instant.now(), null).toString()).doesNotContain(secret);
    }

    @Test void passwordPolicyCountsUtf8Bytes() {
        assertThatCode(() -> PasswordPolicy.validate("ع".repeat(36))).doesNotThrowAnyException();
        assertThatThrownBy(() -> PasswordPolicy.validate("ع".repeat(37)))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test void passwordPolicyRejectsShortOrBlankValues() {
        assertThatThrownBy(() -> PasswordPolicy.validate("short"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatThrownBy(() -> PasswordPolicy.validate(" ".repeat(12)))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
}
