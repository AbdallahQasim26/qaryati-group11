package com.group11.qaryati.quality;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import com.group11.qaryati.auth.ApiPrincipal;

/** The role in the database, not the one captured at login, decides every quality request. */
@Component
class QualityAccess {
    private static final List<String> REVIEWERS = List.of("VERIFIER", "ADMIN");
    private final JdbcTemplate jdbc;

    QualityAccess(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    ApiPrincipal requireReviewer() {
        ApiPrincipal caller = caller();
        var roles = jdbc.queryForList("SELECT role FROM app_users WHERE id=? AND active", String.class, caller.id());
        if (roles.isEmpty() || !REVIEWERS.contains(roles.getFirst())) throw forbidden();
        return caller;
    }

    /** For writes: holds the role until the transaction ends, so a concurrent revocation cannot slip past. */
    ApiPrincipal requireCurrentReviewer() {
        ApiPrincipal caller = caller();
        var roles = jdbc.queryForList("SELECT role FROM app_users WHERE id=? AND active FOR SHARE", String.class, caller.id());
        if (roles.isEmpty() || !REVIEWERS.contains(roles.getFirst())) throw forbidden();
        return caller;
    }

    private ApiPrincipal caller() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof ApiPrincipal principal)) throw forbidden();
        return principal;
    }

    static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw bad("Invalid page or size (1-100)");
    }

    /** Blank means "no filter"; anything else must be one of the allowed values. */
    static String option(String value, Set<String> allowed, String name) {
        if (value == null || value.isBlank()) return "";
        String upper = value.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(upper)) throw bad("Invalid " + name);
        return upper;
    }

    static ResponseStatusException bad(String reason) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason); }
    static ResponseStatusException notFound(String reason) { return new ResponseStatusException(HttpStatus.NOT_FOUND, reason); }
    static ResponseStatusException conflict(String reason) { return new ResponseStatusException(HttpStatus.CONFLICT, reason); }
    private static ResponseStatusException forbidden() { return new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied"); }
}
