package com.group11.qaryati.auth;

import java.util.Locale;
import java.util.Set;
import org.springframework.data.core.PropertyPath;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@PreAuthorize("hasRole('ADMIN')")
public class AdminService {
    private static final Set<String> ROLES = Set.of("VISITOR", "EDITOR", "VERIFIER", "ADMIN");
    private final AppUserRepository users;
    private final JdbcTemplate jdbc;

    public AdminService(AppUserRepository users, JdbcTemplate jdbc) {
        this.users = users;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Page<AuthDtos.UserResponse> users(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page or size (1-100)");
        }
        Sort order = Sort.by(PropertyPath.of((AppUser user) -> user.getId())).ascending();
        return users.findAll(PageRequest.of(page, size, order)).map(AuthDtos.UserResponse::of);
    }

    @Transactional
    public AuthDtos.UserResponse changeRole(Long id, String input, ApiPrincipal principal) {
        String role = input.trim().toUpperCase(Locale.ROOT);
        if (!ROLES.contains(role)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown role");
        if (principal.id().equals(id) && !"ADMIN".equals(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot remove your own admin role");
        }
        // Serialize role administration with bootstrap; audit and session revocation
        // commit together with the role change.
        jdbc.queryForList("SELECT pg_advisory_xact_lock(71311)");
        if (!"ADMIN".equals(jdbc.queryForObject("SELECT role FROM app_users WHERE id=?", String.class, principal.id()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
        }
        AppUser user = users.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (!role.equals(user.getRole())) {
            jdbc.update("""
                    INSERT INTO user_role_changes(user_id, changed_by, previous_role, new_role)
                    VALUES (?, ?, ?, ?)
                    """, id, principal.id(), user.getRole(), role);
            user.setRole(role);
            users.saveAndFlush(user);
            jdbc.update("DELETE FROM auth_sessions WHERE user_id = ?", id);
        }
        return AuthDtos.UserResponse.of(user);
    }
}
