package com.group11.qaryati.auth;

import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.bootstrap.enabled", havingValue = "true", matchIfMissing = true)
public class AdminBootstrap implements ApplicationRunner {
    private final AppUserRepository users;
    private final PasswordEncoder encoder;
    private final String email;
    private final String password;
    private final JdbcTemplate jdbc;

    public AdminBootstrap(AppUserRepository users, PasswordEncoder encoder, JdbcTemplate jdbc,
            @Value("${APP_BOOTSTRAP_ADMIN_EMAIL:}") String email,
            @Value("${APP_BOOTSTRAP_ADMIN_PASSWORD:}") String password) {
        this.users = users;
        this.encoder = encoder;
        this.email = email;
        this.password = password;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) {
            return;
        }
        jdbc.queryForList("SELECT pg_advisory_xact_lock(71311)");
        if (users.existsByRole("ADMIN")) return;
        PasswordPolicy.validate(password);
        String address = email.trim().toLowerCase(Locale.ROOT);
        if (users.findByEmailIgnoreCase(address).isPresent()) {
            // Never promote an existing user silently.
            return;
        }
        users.saveAndFlush(new AppUser(address, "Qaryati Admin", encoder.encode(password), "ADMIN"));
    }
}
