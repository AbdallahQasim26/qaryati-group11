package com.group11.qaryati.auth;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthAttemptLimiterTests {
    private final AtomicLong ticker = new AtomicLong();
    private final AuthAttemptLimiter limiter = new AuthAttemptLimiter(ticker::get);

    @Test void aSuccessfulVerificationClearsOnlyTheIdentityBudget() {
        for (int i = 0; i < 8; i++) limiter.login("peer", "user");
        assertThatThrownBy(() -> limiter.login("peer", "user")).isInstanceOf(ResponseStatusException.class);
        limiter.clearFailedLogins("peer", "user");
        for (int i = 0; i < 111; i++) {
            limiter.login("peer", "user");
            limiter.clearFailedLogins("peer", "user");
        }
        assertThatThrownBy(() -> limiter.login("peer", "different")).isInstanceOf(ResponseStatusException.class);
        limiter.login("different-peer", "user");
    }

    @Test void registrationHasASeparateBudgetAndResetsAtTheWindowBoundary() {
        for (int i = 0; i < 60; i++) limiter.registration("peer");
        limiter.login("peer", "user");
        ticker.set(Duration.ofMillis(59500).toNanos());
        assertThatThrownBy(() -> limiter.registration("peer")).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getHeaders().getFirst("Retry-After")).isEqualTo("1"));
        ticker.set(Duration.ofMinutes(1).toNanos());
        limiter.registration("peer");
    }

    @Test void aFullWindowRejectsNewKeysWithoutEvictingExistingBudgets() {
        for (int i = 0; i < 4096; i++) limiter.registration("peer-" + i);
        assertThatThrownBy(() -> limiter.registration("new-peer")).isInstanceOf(ResponseStatusException.class);
        limiter.registration("peer-0");
    }
}
