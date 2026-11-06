package com.group11.qaryati.auth;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@PreAuthorize("hasRole('ADMIN')")
public class AdminService {
    private static final Set<String> ROLES = Set.of("VISITOR", "EDITOR", "VERIFIER", "ADMIN");
    private final JdbcTemplate jdbc;
    public AdminService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    static final RowMapper<AdminDtos.User> USER = (r,i) -> new AdminDtos.User(r.getLong("id"),
            r.getString("email"),r.getString("display_name"),r.getString("role"),r.getBoolean("active"),
            r.getLong("admin_version"),r.getObject("created_at",java.time.OffsetDateTime.class));
    private static final String USER_COLUMNS="id,email,display_name,role,active,admin_version,created_at";

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public AdminDtos.Page<AdminDtos.User> users(int page,int size,String q,String role,Boolean active) {
        requireAdmin(false); validatePage(page,size);
        var args=new ArrayList<Object>(); String where=" WHERE true";
        q=search(q);
        if (!q.isEmpty()) { where+=" AND (display_name ILIKE ? ESCAPE '!' OR email ILIKE ? ESCAPE '!')";
            args.add(like(q));args.add(like(q)); }
        if (role!=null && !role.isBlank()) { where+=" AND role=?"; args.add(role(role)); }
        if (active!=null) { where+=" AND active=?";args.add(active); }
        long total=jdbc.queryForObject("SELECT count(*) FROM app_users"+where,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        var content=jdbc.query("SELECT "+USER_COLUMNS+" FROM app_users"+where+" ORDER BY id LIMIT ? OFFSET ?",USER,args.toArray());
        return AdminDtos.Page.of(content,page,size,total);
    }

    @Transactional
    public AdminDtos.User changeRole(Long id,AuthDtos.ChangeRoleRequest body,ApiPrincipal principal) {
        String role=role(body.role());
        lockActor(principal);
        if (principal.id().equals(id) && !role.equals("ADMIN")) throw bad("Cannot remove your own admin role");
        var target=target(id); checkVersion(target,body.expectedVersion());
        if (!role.equals(target.role())) {
            protectLastAdmin(target,role,target.active());
            jdbc.update("INSERT INTO user_role_changes(user_id,changed_by,previous_role,new_role,reason) VALUES (?,?,?,?,?)",
                    id,principal.id(),target.role(),role,reason(body.reason(),false));
            jdbc.update("UPDATE app_users SET role=?,admin_version=admin_version+1 WHERE id=?",role,id);
            jdbc.update("DELETE FROM auth_sessions WHERE user_id=?",id);
        }
        return target(id);
    }

    @Transactional
    public AdminDtos.User changeActive(Long id,AdminDtos.AccountChange body,ApiPrincipal principal) {
        lockActor(principal);
        if (principal.id().equals(id) && !body.active()) throw bad("Cannot deactivate your own account");
        var target=target(id); checkVersion(target,body.expectedVersion());
        String reason=reason(body.reason(),true);
        if (target.active()!=body.active()) {
            protectLastAdmin(target,target.role(),body.active());
            jdbc.update("INSERT INTO user_account_changes(user_id,changed_by,previous_active,new_active,reason) VALUES (?,?,?,?,?)",
                    id,principal.id(),target.active(),body.active(),reason);
            jdbc.update("UPDATE app_users SET active=?,admin_version=admin_version+1 WHERE id=?",body.active(),id);
            jdbc.update("DELETE FROM auth_sessions WHERE user_id=?",id);
        }
        return target(id);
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
        var result=jdbc.query("SELECT "+USER_COLUMNS+" FROM app_users WHERE id=? FOR UPDATE",USER,id);
        if(result.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"User not found");
        return result.getFirst();
    }
    private void protectLastAdmin(AdminDtos.User target,String role,boolean active) {
        if (target.active() && target.role().equals("ADMIN") && (!active || !role.equals("ADMIN"))
                && jdbc.queryForObject("SELECT count(*) FROM app_users WHERE role='ADMIN' AND active",Long.class)<=1)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The last active admin must be retained");
    }
    private void checkVersion(AdminDtos.User target,Long version) {
        if (version!=null && target.version()!=version) throw new ResponseStatusException(HttpStatus.CONFLICT,"User changed; reload before retrying");
    }
    private String role(String input) {
        String role=input==null?"":input.trim().toUpperCase(Locale.ROOT);
        if (!ROLES.contains(role)) throw bad("Unknown role");
        return role;
    }
    private String reason(String value,boolean required) {
        String text=value==null?null:value.trim();
        if ((text!=null && text.length()>2000) || (required && (text==null || text.isBlank()))) throw bad("A reason of 1-2000 characters is required");
        return text==null || text.isBlank()?null:text;
    }
    static void validatePage(int page,int size) {
        if(page<0 || size<1 || size>100) throw bad("Invalid page or size (1-100)");
    }
    static String search(String text) {
        text=text==null?"":text.trim();
        if(text.length()>200) throw bad("Search exceeds 200 characters");
        return text;
    }
    static String like(String text) { return "%"+text.replace("!","!!").replace("%","!%").replace("_","!_")+"%"; }
    static ResponseStatusException bad(String text) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,text); }
    private static ResponseStatusException forbidden() { return new ResponseStatusException(HttpStatus.FORBIDDEN,"Access denied"); }
}
