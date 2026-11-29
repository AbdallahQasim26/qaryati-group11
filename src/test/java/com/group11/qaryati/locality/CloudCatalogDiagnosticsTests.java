package com.group11.qaryati.locality;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.SocketTimeoutException;
import java.security.cert.CertificateException;
import java.sql.SQLException;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;

class CloudCatalogDiagnosticsTests {
    private static final String PRIVATE_TEXT = "fixture-role secret-password private-neon-host jdbc:postgresql://private-neon-host";

    @Test
    void authenticationSqlStateAndRootSurviveWrappersWithoutServerText() {
        var wrapped = new IllegalStateException(PRIVATE_TEXT, new SQLException(PRIVATE_TEXT, "28P01"));
        assertDiagnostic(wrapped, "authentication", "SQLException", "28P01");
    }

    @Test
    void certificateAndTimeoutAreDistinguishedFromGenericConnectionSqlState() {
        var handshake = new SSLHandshakeException(PRIVATE_TEXT);
        handshake.initCause(new CertificateException(PRIVATE_TEXT));
        assertDiagnostic(new SQLException(PRIVATE_TEXT, "08006", handshake), "tls", "CertificateException", "08006");
        assertDiagnostic(new SQLException(PRIVATE_TEXT, "08001", new SocketTimeoutException(PRIVATE_TEXT)),
                "timeout", "SocketTimeoutException", "08001");
    }

    @Test
    void channelBindingHasItsOwnCategoryAndInvalidSqlStateIsNeverPrinted() {
        assertDiagnostic(new SQLException("Channel binding is required: " + PRIVATE_TEXT, "08004"),
                "channel-binding", "SQLException", "08004");
        assertDiagnostic(new SQLException(PRIVATE_TEXT, PRIVATE_TEXT), "operation", "SQLException", "none");
    }

    @Test
    void rolePermissionsAndMissingDatabaseHaveSeparateDiagnostics() {
        assertDiagnostic(new SQLException(PRIVATE_TEXT, "42501"), "permissions", "SQLException", "42501");
        assertDiagnostic(new SQLException(PRIVATE_TEXT, "3D000"), "database-identity", "SQLException", "3D000");
    }

    private static void assertDiagnostic(Throwable exception, String category, String root, String sqlState) {
        String result = CloudCatalogDiagnostics.describe("jdbc-connect", exception);
        assertTrue(result.contains("category=" + category + " |"), result);
        assertTrue(result.contains("root=" + root + " | SQLState=" + sqlState + " |"), result);
        for (String token : PRIVATE_TEXT.split(" ")) assertFalse(result.contains(token), result);
    }
}
