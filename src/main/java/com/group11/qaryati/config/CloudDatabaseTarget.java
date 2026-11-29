package com.group11.qaryati.config;

import java.net.URI;
import java.util.HashSet;
import java.util.Set;

/** A credential-free JDBC target restricted to direct, certificate-verified Neon connections. */
public record CloudDatabaseTarget(String identity, String database) {
    private static final Set<String> TLS_PARAMETERS = Set.of("sslmode=verify-full", "channelBinding=require",
            "sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory");

    public static CloudDatabaseTarget parse(String value) {
        if (value != null && value.startsWith("jdbc:postgresql://")) {
            try {
                URI uri = URI.create(value.substring(5));
                String host = uri.getHost();
                String path = uri.getRawPath();
                String query = uri.getRawQuery();
                int port = uri.getPort();
                if (host != null && host.matches("ep-[a-z0-9-]+(?:[.][a-z0-9-]+)*[.]neon[.]tech")
                        && !host.split("[.]", 2)[0].endsWith("-pooler")
                        && uri.getUserInfo() == null && uri.getRawFragment() == null
                        && (port == -1 || port > 0 && port <= 65535)
                        && path.matches("/[A-Za-z0-9_][A-Za-z0-9_-]{0,62}")
                        && query != null && query.split("&", -1).length == TLS_PARAMETERS.size()
                        && new HashSet<>(java.util.List.of(query.split("&", -1))).equals(TLS_PARAMETERS)) {
                    String endpoint = host + (port == -1 || port == 5432 ? "" : ":" + port);
                    return new CloudDatabaseTarget(endpoint + path, path.substring(1));
                }
            } catch (IllegalArgumentException ignored) {
                // URI parser errors can include the submitted URL, so discard them.
            }
        }
        throw new IllegalArgumentException("DB_URL must be a direct Neon JDBC URL with verify-full TLS and channel binding.");
    }

    public static String requireEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " is required.");
        return value;
    }
}
