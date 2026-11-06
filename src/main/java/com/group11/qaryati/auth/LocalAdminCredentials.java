package com.group11.qaryati.auth;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.nio.CharBuffer;
import java.util.Locale;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

/** Offline DB-owner maintenance. Deliberately not a bean, startup hook or HTTP endpoint. */
public final class LocalAdminCredentials {
    public record Target(@Positive long userId,
            @NotBlank @Email @Size(max=254) String currentEmail,
            @NotBlank @Email @Size(max=254) String newEmail) { }
    public record Preview(long userId,String currentEmail,String newEmail,long version) { }
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final Validator validator;

    public LocalAdminCredentials(JdbcTemplate jdbc,PasswordEncoder encoder,Validator validator) {
        this.jdbc=jdbc;this.encoder=encoder;this.validator=validator;
    }

    public Preview preview(Target target) {
        target=validated(target);
        var tx=transaction();tx.setReadOnly(true);
        Target selected=target;
        return Objects.requireNonNull(tx.execute(status->inspect(selected,false)));
    }

    public Preview reset(Target target,long expectedVersion,char[] password) {
        Target selected=validated(target);
        if(expectedVersion<0 || password==null)throw bad("A reviewed nonnegative version and a password are required");
        // Reuse authentication policy/encoder. No secret enters SQL, reports or audit.
        CharBuffer secret=CharBuffer.wrap(password);PasswordPolicy.validate(secret);
        String hash=Objects.requireNonNull(encoder.encode(secret));
        return Objects.requireNonNull(transaction().execute(status->{
            jdbc.queryForList("SELECT pg_advisory_xact_lock(71311)");
            var before=inspect(selected,true);
            if(before.version()!=expectedVersion)throw bad("Admin changed; run preview again before resetting");
            if(jdbc.update("UPDATE app_users SET email=?,password_hash=?,admin_version=admin_version+1 WHERE id=?",
                    selected.newEmail(),hash,selected.userId())!=1)throw bad("Admin changed; rerun preview");
            jdbc.update("DELETE FROM auth_sessions WHERE user_id=?",selected.userId());
            jdbc.update("""
                    INSERT INTO admin_credential_changes(user_id,previous_email,new_email,previous_version,new_version)
                    VALUES (?,?,?,?,?)
                    """,selected.userId(),before.currentEmail(),selected.newEmail(),expectedVersion,expectedVersion+1);
            return new Preview(selected.userId(),selected.newEmail(),selected.newEmail(),expectedVersion+1);
        }));
    }

    private Preview inspect(Target target,boolean lock) {
        // Check the audit schema in the same read-only preview; never run Flyway here.
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regclass('admin_credential_changes') IS NOT NULL",Boolean.class)))
            throw bad("V15 is required; review and apply pending schema migrations through normal application setup first");
        var rows=jdbc.query("SELECT id,email,role,active,admin_version FROM app_users WHERE id=?"+(lock?" FOR UPDATE":""),
                (rs,index)->new Account(rs.getLong("id"),rs.getString("email"),rs.getString("role"),rs.getBoolean("active"),rs.getLong("admin_version")),target.userId());
        if(rows.size()!=1)throw bad("The selected account does not exist; no account will be created");
        var user=rows.getFirst();
        if(!user.email().equalsIgnoreCase(target.currentEmail()) || !user.role().equals("ADMIN") || !user.active())
            throw bad("Select the exact existing active Admin ID and current email; role and activation are never changed");
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM app_users WHERE lower(email)=? AND id<>?)",
                Boolean.class,target.newEmail(),target.userId())))throw bad("The requested email belongs to another account; no accounts will be merged or promoted");
        return new Preview(user.id(),user.email(),target.newEmail(),user.version());
    }
    private Target validated(Target target) {
        if(target==null || target.currentEmail()==null || target.newEmail()==null)throw bad("Admin ID and valid current/new email are required");
        var normalized=new Target(target.userId(),target.currentEmail().trim().toLowerCase(Locale.ROOT),target.newEmail().trim().toLowerCase(Locale.ROOT));
        if(!validator.validate(normalized).isEmpty())throw bad("Admin ID and valid current/new email are required");
        return normalized;
    }
    private TransactionTemplate transaction() {
        return new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource())));
    }
    private static IllegalArgumentException bad(String message) {return new IllegalArgumentException(message);}
    private record Account(long id,String email,String role,boolean active,long version) { }
}
