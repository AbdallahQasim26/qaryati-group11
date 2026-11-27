package com.group11.qaryati.auth;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import com.group11.qaryati.common.ListQuery;
import com.group11.qaryati.common.PageValidation;
import com.group11.qaryati.common.exception.BaseDomainException;
import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.ForbiddenOperationException;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@PreAuthorize("hasRole('ADMIN')")
public class AdminService {
    private static final Set<String> ROLES = Set.of("VISITOR", "EDITOR", "VERIFIER", "ADMIN");
    private final JdbcTemplate jdbc;
    private final SessionService sessions;

    public AdminService(JdbcTemplate jdbc) {
        this(jdbc, null);
    }

    @Autowired
    public AdminService(JdbcTemplate jdbc, SessionService sessions) {
        this.jdbc = jdbc;
        this.sessions = sessions;
    }

    static final RowMapper<AdminDtos.User> USER = (r,i) -> new AdminDtos.User(r.getLong("id"),
            r.getString("email"),r.getString("display_name"),r.getString("role"),r.getBoolean("active"),
            r.getLong("admin_version"),r.getObject("created_at",java.time.OffsetDateTime.class));
    private static final String USER_COLUMNS="id,email,display_name,role,active,admin_version,created_at";

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public AdminDtos.Page<AdminDtos.User> users(int page,int size,String q,String role,Boolean active,String sort) {
        requireAdmin(false); validatePage(page,size);
        String order = ListQuery.orderBy(sort, Map.of("id","id","displayName","display_name",
                "role","role","createdAt","created_at"), "id");
        var args=new ArrayList<Object>(); String where=" WHERE true";
        q=ListQuery.search(q);
        if (!q.isEmpty()) { where+=" AND (display_name ILIKE ? ESCAPE '!' OR email ILIKE ? ESCAPE '!')";
            args.add(ListQuery.like(q));args.add(ListQuery.like(q)); }
        if (role!=null && !role.isBlank()) { where+=" AND role=?"; args.add(role(role)); }
        if (active!=null) { where+=" AND active=?";args.add(active); }
        long total=jdbc.queryForObject("SELECT count(*) FROM app_users"+where,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        var content=jdbc.query("SELECT "+USER_COLUMNS+" FROM app_users"+where+order+" LIMIT ? OFFSET ?",USER,args.toArray());
        return AdminDtos.Page.of(content,page,size,total);
    }

    @Transactional
    public AdminDtos.User changeRole(Long id,AuthDtos.ChangeRoleRequest body,ApiPrincipal principal) {
        String role=role(body.role());
        String reason=body.reason()==null || body.reason().isBlank() ? "No reason provided" : reason(body.reason());
        // Legacy clients omit the version. Observe it before waiting for a competing
        // writer, so an overlapping role request cannot overwrite that writer.
        Long expectedVersion=body.expectedVersion();
        if (expectedVersion==null) {
            expectedVersion=jdbc.queryForObject("SELECT (SELECT admin_version FROM app_users WHERE id=?)",Long.class,id);
        }
        lockActor(principal);
        if (principal.id().equals(id) && !role.equals("ADMIN")) throw bad("Cannot remove your own admin role");
        var target=target(id); checkVersion(target,expectedVersion);
        if (!role.equals(target.role())) {
            protectLastAdmin(target,role,target.active());
            jdbc.update("INSERT INTO user_role_changes(user_id,changed_by,previous_role,new_role,reason) VALUES (?,?,?,?,?)",
                    id,principal.id(),target.role(),role,reason);
            jdbc.update("UPDATE app_users SET role=?,admin_version=admin_version+1 WHERE id=?",role,id);
            revokeUserSessions(id);
        }
        return target(id);
    }

    @Transactional
    public AdminDtos.User changeActive(Long id,AdminDtos.AccountChange body,ApiPrincipal principal) {
        lockActor(principal);
        if (principal.id().equals(id) && !body.active()) throw bad("Cannot deactivate your own account");
        var target=target(id); checkVersion(target,body.expectedVersion());
        String reason=reason(body.reason());
        if (target.active()!=body.active()) {
            protectLastAdmin(target,target.role(),body.active());
            jdbc.update("INSERT INTO user_account_changes(user_id,changed_by,previous_active,new_active,reason) VALUES (?,?,?,?,?)",
                    id,principal.id(),target.active(),body.active(),reason);
            jdbc.update("UPDATE app_users SET active=?,admin_version=admin_version+1 WHERE id=?",body.active(),id);
            revokeUserSessions(id);
        }
        return target(id);
    }

    private void revokeUserSessions(long userId) {
        if (sessions != null) {
            sessions.revokeAllForUser(userId);
        } else {
            jdbc.update("DELETE FROM auth_sessions WHERE user_id=?", userId);
        }
    }

    private void lockActor(ApiPrincipal principal) {
        // Shared with bootstrap: competing administrators cannot remove each other's final privilege.
        jdbc.queryForList("SELECT pg_advisory_xact_lock(71311)");
        if (!requireAdmin(true).id().equals(principal.id())) throw forbidden();
    }
    ApiPrincipal requireAdmin(boolean lock) {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if (authentication==null || !(authentication.getPrincipal() instanceof ApiPrincipal principal)) throw forbidden();
        if (jdbc.queryForList("SELECT id FROM app_users WHERE id=? AND role='ADMIN' AND active"+(lock?" FOR SHARE":""),
                Long.class,principal.id()).isEmpty()) throw forbidden();
        return principal;
    }
    private AdminDtos.User target(Long id) {
        if (id < 1) throw bad("Invalid user ID");
        var result=jdbc.query("SELECT "+USER_COLUMNS+" FROM app_users WHERE id=? FOR UPDATE",USER,id);
        if(result.isEmpty()) throw new ResourceNotFoundException("User not found");
        return result.getFirst();
    }
    private void protectLastAdmin(AdminDtos.User target,String role,boolean active) {
        if (target.active() && target.role().equals("ADMIN") && (!active || !role.equals("ADMIN"))
                && jdbc.queryForObject("SELECT count(*) FROM app_users WHERE role='ADMIN' AND active",Long.class)<=1)
            throw new ConflictException("The last active admin must be retained");
    }
    private void checkVersion(AdminDtos.User target,Long version) {
        if (version!=null && target.version()!=version) throw new ConflictException("User changed; reload before retrying");
    }
    private String role(String input) {
        String role=input==null?"":input.trim().toUpperCase(Locale.ROOT);
        if (!ROLES.contains(role)) throw bad("Unknown role");
        return role;
    }
    private String reason(String value) {
        String text=value==null?"":value.strip();
        if (text.isBlank() || text.length()>2000 || text.indexOf(0)>=0) throw bad("A reason of 1-2000 characters is required");
        return text;
    }
    static void validatePage(int page,int size) {
        PageValidation.validatePage(page, size);
    }
    static BaseDomainException bad(String text) { return new ValidationException(text); }
    private static BaseDomainException forbidden() { return new ForbiddenOperationException("Access denied"); }
}
