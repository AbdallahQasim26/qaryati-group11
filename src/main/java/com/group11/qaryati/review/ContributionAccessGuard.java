package com.group11.qaryati.review;

import java.util.List;
import jakarta.validation.Validator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.common.exception.ForbiddenOperationException;

/**
 * Enforces role freshness and bean validation for contribution and review workflows.
 */
@Component
public class ContributionAccessGuard {

    private final JdbcTemplate jdbc;
    private final Validator validator;

    public ContributionAccessGuard(JdbcTemplate jdbc, Validator validator) {
        this.jdbc = jdbc;
        this.validator = validator;
    }

    public ApiPrincipal caller() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof ApiPrincipal principal)) {
            throw new ForbiddenOperationException("Access denied");
        }
        return principal;
    }

    public void requireCaller(Long id) {
        if (!caller().id().equals(id)) {
            throw new ForbiddenOperationException("Access denied");
        }
    }

    public String requireCurrentRole(ApiPrincipal principal, String... allowed) {
        requireCaller(principal.id());
        // Hold the role stable until this transaction finishes; a concurrent admin revoke may have raced auth.
        var roles = jdbc.queryForList("SELECT role FROM app_users WHERE id = ? AND active FOR SHARE",
                String.class, principal.id());
        if (roles.isEmpty() || !List.of(allowed).contains(roles.getFirst())) {
            throw new ForbiddenOperationException("Access denied");
        }
        return roles.getFirst();
    }

    public void requireReadRole(ApiPrincipal principal, String... allowed) {
        var roles = jdbc.queryForList("SELECT role FROM app_users WHERE id=? AND active",
                String.class, principal.id());
        if (roles.isEmpty() || !List.of(allowed).contains(roles.getFirst())) {
            throw new ForbiddenOperationException("Access denied");
        }
    }

    public void validate(Object body) {
        var errors = validator.validate(body);
        if (!errors.isEmpty()) {
            throw EvidenceService.bad("Invalid contribution: " + errors.iterator().next().getPropertyPath());
        }
    }
}
