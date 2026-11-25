package com.group11.qaryati.quality;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.ForbiddenOperationException;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;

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

    static ValidationException bad(String reason) { return new ValidationException(reason); }
    static ResourceNotFoundException notFound(String reason) { return new ResourceNotFoundException(reason); }
    static ConflictException conflict(String reason) { return new ConflictException(reason); }
    private static ForbiddenOperationException forbidden() { return new ForbiddenOperationException("Access denied"); }
}
