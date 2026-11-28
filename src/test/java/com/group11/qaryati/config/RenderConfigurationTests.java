package com.group11.qaryati.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class RenderConfigurationTests {
    private static final String TLS = "?sslmode=verify-full&channelBinding=require"
            + "&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory";

    @Test
    void cloudTargetRequiresDirectNeonWithExactTlsSettings() {
        String direct = "jdbc:postgresql://ep-test.eu-central-1.aws.neon.tech/qaryati";
        assertEquals("ep-test.eu-central-1.aws.neon.tech/qaryati", CloudDatabaseTarget.parse(direct + TLS).identity());
        for (String invalid : new String[]{
                direct + TLS.replace("verify-full", "require"), direct + TLS + "&user=placeholder-only",
                "jdbc:postgresql://localhost/qaryati_test_db" + TLS,
                "jdbc:postgresql://ep-test-pooler.neon.tech/qaryati" + TLS,
                "jdbc:postgresql://ep-test.neon.tech.invalid/qaryati" + TLS}) {
            var thrown = assertThrows(IllegalArgumentException.class, () -> CloudDatabaseTarget.parse(invalid));
            assertFalse(thrown.getMessage().contains(invalid));
        }
    }

    @Test
    void publicOriginIsAValidatedHttpsAuthority() {
        assertEquals("https://example.onrender.com", RenderConfiguration.httpsOrigin("https://example.onrender.com"));
        for (String invalid : new String[]{"", "http://example.onrender.com", "https://example.onrender.com/path",
                "https://example.onrender.com:10000", "https://user@example.onrender.com"}) {
            assertThrows(IllegalArgumentException.class, () -> RenderConfiguration.httpsOrigin(invalid));
        }
    }
}
