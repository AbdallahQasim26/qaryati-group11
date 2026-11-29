package com.group11.qaryati.locality;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertificateException;
import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;
import javax.net.ssl.SSLException;

final class CloudCatalogDiagnostics {
    private CloudCatalogDiagnostics() { }

    static String describe(String phase, Throwable failure) {
        String sqlState = "none";
        boolean certificate = false;
        boolean channelBinding = false;
        boolean timeout = false;
        boolean dns = false;
        boolean socket = false;
        boolean compute = false;
        boolean authentication = false;
        Throwable root = failure;
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            root = cause;
            if (cause instanceof SQLException sql && sql.getSQLState() != null && sql.getSQLState().matches("[0-9A-Z]{5}")) {
                sqlState = sql.getSQLState();
            }
            // Match known signatures for classification only. A database can place secrets or arbitrary text in messages.
            String text = cause.getMessage() == null ? "" : cause.getMessage().toLowerCase(Locale.ROOT);
            channelBinding |= text.contains("channel binding") || text.contains("channel-binding");
            certificate |= cause instanceof SSLException || cause instanceof CertificateException
                    || text.contains("hostnameverifier") || text.contains("ssl error") || text.contains("ssl disallowed");
            timeout |= cause instanceof SocketTimeoutException || text.contains("connection attempt timed out");
            dns |= cause instanceof UnknownHostException;
            socket |= cause instanceof ConnectException;
            compute |= text.contains("couldn't connect to compute node") || text.contains("failed to wake compute");
            authentication |= text.contains("password authentication failed");
        }
        String category = "operation";
        String detail = "Check the failing phase and the deployment guide.";
        if (phase.equals("target-validation") || phase.equals("credentials-configuration")) {
            category = "configuration";
            detail = "Check DB_URL, the independently expected direct host/database, DB_USER and DB_PASSWORD. No database was contacted.";
        } else if (channelBinding) {
            category = "channel-binding";
            detail = "The server or proxy did not complete required SCRAM channel binding. Keep channelBinding=require.";
        } else if (certificate) {
            category = "tls";
            detail = "Check the direct hostname, Java trust store and any TLS interception. Keep sslmode=verify-full.";
        } else if (authentication || sqlState.startsWith("28")) {
            category = "authentication";
            detail = "Check that the role and password come from the same Neon branch as the endpoint.";
        } else if (sqlState.equals("3D000")) {
            category = "database-identity";
            detail = "Check the database selected for this Neon branch.";
        } else if (sqlState.equals("42501")) {
            category = "permissions";
            detail = "Check the role's CONNECT, public USAGE and access to the Flyway/catalog tables.";
        } else if (dns || socket || timeout || compute || sqlState.startsWith("08") || sqlState.equals("57P03")) {
            category = dns ? "dns" : (timeout ? "timeout" : (compute || sqlState.equals("57P03") ? "compute-unavailable" : "connection"));
            detail = "Check DNS, port 5432 and Neon compute status. Retry the read-only command after compute resumes.";
        } else if (phase.startsWith("flyway")) {
            category = "flyway";
            detail = "Check PostgreSQL/Flyway compatibility, role permissions and schema history. A fresh database can have pending migrations.";
        } else if (failure instanceof IOException) {
            category = "file";
            detail = "Check the snapshot or report path and filesystem permissions.";
        } else if (failure instanceof IllegalArgumentException) {
            category = "input";
            detail = "Check the documented arguments and catalog checksum.";
        }
        return "Cloud catalog failure | phase=" + phase + " | category=" + category
                + " | exception=" + failure.getClass().getSimpleName() + " | root=" + root.getClass().getSimpleName()
                + " | SQLState=" + sqlState + " | " + detail;
    }
}
