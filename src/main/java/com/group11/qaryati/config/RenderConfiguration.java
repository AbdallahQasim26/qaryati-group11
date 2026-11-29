package com.group11.qaryati.config;

import java.net.URI;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.health.application.ReadinessStateHealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@Profile("render")
public class RenderConfiguration {
    @Bean
    static BeanFactoryPostProcessor renderEnvironmentGuard(Environment environment) {
        return ignored -> {
            String url = CloudDatabaseTarget.requireEnvironment("DB_URL");
            CloudDatabaseTarget.parse(url);
            requireEffective(environment, "spring.datasource.url", url);
            requireEffective(environment, "spring.datasource.username", CloudDatabaseTarget.requireEnvironment("DB_USER"));
            requireEffective(environment, "spring.datasource.password", CloudDatabaseTarget.requireEnvironment("DB_PASSWORD"));
            String origin = httpsOrigin(CloudDatabaseTarget.requireEnvironment("RENDER_EXTERNAL_URL"));
            requireEffective(environment, "qaryati.auth.public-origin", origin);
            requireEffective(environment, "qaryati.cors.allowed-origins", origin);
            requireEffective(environment, "qaryati.auth.secure-cookie", "true");
            requireEffective(environment, "qaryati.rate-limit.enabled", "true");
            requireEffective(environment, "spring.flyway.enabled", "true", "true");
            // The Flyway strategy must check the same authenticated database the application uses.
            for (String key : new String[]{"spring.flyway.url", "spring.flyway.user", "spring.flyway.password",
                    "spring.datasource.hikari.jdbc-url", "spring.datasource.hikari.username",
                    "spring.datasource.hikari.password", "spring.datasource.hikari.data-source-class-name"}) {
                if (environment.containsProperty(key)) throw new IllegalStateException("Render does not allow overriding " + key);
            }
        };
    }

    static String httpsOrigin(String value) {
        try {
            URI uri = URI.create(value);
            if ("https".equals(uri.getScheme()) && uri.getHost() != null && uri.getRawPath().isEmpty()
                    && uri.getPort() == -1 && uri.getUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null) return value;
        } catch (IllegalArgumentException ignored) {
            // Keep malformed deployment configuration out of logs.
        }
        throw new IllegalArgumentException("RENDER_EXTERNAL_URL must be a bare HTTPS origin.");
    }

    private static void requireEffective(Environment env, String key, String expected) {
        requireEffective(env, key, expected, "");
    }

    private static void requireEffective(Environment env, String key, String expected, String fallback) {
        if (!expected.equals(env.getProperty(key, fallback))) {
            throw new IllegalStateException("Render configuration does not allow overriding " + key);
        }
    }

    @Bean
    ReadinessStateHealthIndicator renderReadinessHealthIndicator(ApplicationAvailability availability) {
        return new ReadinessStateHealthIndicator(availability);
    }

    @Bean
    FlywayMigrationStrategy renderValidateOnly() {
        return flyway -> {
            try {
                requireCurrent(flyway);
            } catch (RuntimeException failure) {
                throw new IllegalStateException("Render database unavailable or migrations not current. Inspect with the cloud catalog tool.");
            }
        };
    }

    public static void requireCurrent(Flyway flyway) {
        Flyway strict = Flyway.configure().configuration(flyway.getConfiguration())
                .ignoreMigrationPatterns(new String[0]).load();
        strict.validate();
        if (strict.info().pending().length != 0 || strict.info().current() == null) {
            throw new IllegalStateException("Apply and validate the packaged migrations before startup or import.");
        }
    }
}
