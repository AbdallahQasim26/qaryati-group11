package com.group11.qaryati.auth;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Bounds expensive authentication work per peer and per login identity for this process. */
@Component
class AuthAttemptLimiter {
    private static final long WINDOW = Duration.ofMinutes(1).toNanos();
    private static final long SECOND = Duration.ofSeconds(1).toNanos();
    private static final int MAX_KEYS = 4096;

    private enum Scope { REGISTRATION, LOGIN, LOGIN_IDENTITY, PASSWORD_CHANGE }
    private record Key(Scope scope, String address, String email) { }

    private final LongSupplier ticker;
    private final Map<Key, Integer> attempts = new HashMap<>();
    private long startedAt;

    @Autowired
    AuthAttemptLimiter() {
        this(System::nanoTime);
    }

    AuthAttemptLimiter(LongSupplier ticker) {
        this.ticker = ticker;
        startedAt = ticker.getAsLong();
    }

    synchronized void registration(String address) {
        take(new Key(Scope.REGISTRATION, address, ""), 60);
    }

    synchronized void login(String address, String email) {
        take(new Key(Scope.LOGIN, address, ""), 120);
        take(new Key(Scope.LOGIN_IDENTITY, address, email), 8);
    }

    synchronized void clearFailedLogins(String address, String email) {
        attempts.remove(new Key(Scope.LOGIN_IDENTITY, address, email));
    }

    synchronized void passwordChange(long user) {
        take(new Key(Scope.PASSWORD_CHANGE,"",Long.toString(user)),5);
    }

    private void take(Key key, int limit) {
        long now = ticker.getAsLong();
        long elapsed = now - startedAt;
        if (elapsed >= WINDOW) {
            attempts.clear();
            startedAt = now;
            elapsed = 0;
        }
        Integer count = attempts.get(key);
        if ((count == null && attempts.size() >= MAX_KEYS) || (count != null && count >= limit)) {
            long retrySeconds = (WINDOW - elapsed + SECOND - 1) / SECOND;
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many authentication requests; retry later") {
                @Override public HttpHeaders getHeaders() {
                    HttpHeaders headers = new HttpHeaders();
                    headers.set(HttpHeaders.RETRY_AFTER, Long.toString(retrySeconds));
                    return headers;
                }
            };
        }
        attempts.put(key, count == null ? 1 : count + 1);
    }
}
