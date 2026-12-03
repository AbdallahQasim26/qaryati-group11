package com.group11.qaryati.community;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.group11.qaryati.common.PageValidation;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class CommunityStore {
    final JdbcTemplate sql;

    CommunityStore(JdbcTemplate sql) {
        this.sql = sql;
    }

    Map<String, Object> one(String query, Object... arguments) {
        return sql.queryForList(query, arguments).stream().findFirst().orElseThrow(CommunityStore::missing);
    }

    List<Map<String, Object>> page(String query, int page, int size, Object... args) {
        PageValidation.validatePage(page, size, 50);
        var parameters = java.util.Arrays.copyOf(args, args.length + 2);
        parameters[args.length] = size;
        parameters[args.length + 1] = page * size;
        return sql.queryForList(query + " LIMIT ? OFFSET ?", parameters);
    }

    void ensureProfile(long user) {
        sql.update("INSERT INTO community_profiles(user_id) VALUES (?) ON CONFLICT DO NOTHING", user);
    }

    void active(long user) {
        if (sql.queryForList("SELECT id FROM app_users WHERE id=? AND active FOR UPDATE", user).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Community account unavailable");
        }
    }

    void lockPair(long first, long second) {
        active(Math.min(first, second));
        active(Math.max(first, second));
    }

    void requireMember(long user, long village) {
        one("SELECT village_id FROM community_memberships WHERE village_id=? AND user_id=? FOR KEY SHARE", village, user);
    }

    void rate(long user, String action, int limit) {
        int attempts = sql.queryForObject("""
            INSERT INTO community_write_limits(user_id,action,window_start,attempts) VALUES (?,?,now(),1)
            ON CONFLICT (user_id,action) DO UPDATE SET
            attempts=CASE WHEN community_write_limits.window_start <= now()-interval '1 hour'
                          THEN 1 ELSE community_write_limits.attempts+1 END,
            window_start=CASE WHEN community_write_limits.window_start <= now()-interval '1 hour'
                              THEN now() ELSE community_write_limits.window_start END
            RETURNING attempts
            """, Integer.class, user, action);
        if (attempts > limit) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Community limit reached");
    }

    void notify(long user, String kind) {
        sql.update("""
            INSERT INTO community_notifications(user_id,kind)
            SELECT p.user_id,? FROM community_profiles p JOIN app_users u ON u.id=p.user_id
            WHERE p.user_id=? AND p.notifications AND u.active
            """, kind, user);
    }

    void revokeContact(long recipient, Long village) {
        sql.update("""
            UPDATE community_contacts SET status='CANCELLED',decided_at=now()
            WHERE recipient_id=? AND status='PENDING' AND (CAST(? AS bigint) IS NULL OR village_id=?)
            """,recipient,village,village);
        sql.update("""
            UPDATE community_conversations v SET ended_at=now() FROM community_contacts c
            WHERE c.id=v.id AND c.recipient_id=? AND v.ended_at IS NULL
              AND (CAST(? AS bigint) IS NULL OR c.village_id=?)
            """,recipient,village,village);
    }

    UUID id(String query, Object... args) {
        return sql.queryForObject(query, UUID.class, args);
    }

    static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Community resource unavailable");
    }

    static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
}

