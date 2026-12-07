package com.group11.qaryati.locality;

import com.group11.qaryati.config.CloudDatabaseTarget;
import com.group11.qaryati.config.RenderConfiguration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfoService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Operator-only job. It never launches Spring MVC and never reads .env or exports data. */
public final class CloudCatalogCli {
    private String phase = "input";

    private CloudCatalogCli() { }

    public static void main(String[] args) {
        var cli = new CloudCatalogCli();
        // Diagnostics below deliberately never forward a server message, connection URL or exception stack.
        if (org.slf4j.LoggerFactory.getLogger("org.flywaydb") instanceof ch.qos.logback.classic.Logger logger) {
            logger.setLevel(ch.qos.logback.classic.Level.OFF);
        }
        // JUL loggers can include the certificate hostname even when the thrown exception is sanitized.
        java.util.logging.LogManager.getLogManager().reset();
        try {
            if (!cli.run(args)) System.exit(2);
        } catch (RuntimeException | IOException | SQLException failure) {
            System.err.println(CloudCatalogDiagnostics.describe(cli.phase, failure));
            System.exit(2);
        }
    }

    private boolean run(String[] args) throws IOException, SQLException {
        if (args.length == 2 && args[0].equals("verify")) {
            byte[] bytes = readSnapshot(Path.of(args[1]));
            verifyAssets(new SharedDataCodec().parse(bytes));
            System.out.println("Approved public resources verified. SHA-256: " + LocalityImporter.sha256(bytes));
            return true;
        }
        String action = args.length == 0 ? "" : args[0];
        int required = switch (action) {
            case "diagnose", "inspect", "migrate" -> 2;
            case "preview", "photo-preview" -> 4;
            case "apply", "photo-apply" -> 5;
            default -> throw new IllegalArgumentException();
        };
        if (args.length != required) throw new IllegalArgumentException();
        phase = "target-validation";
        String url = CloudDatabaseTarget.requireEnvironment("DB_URL");
        CloudDatabaseTarget target = CloudDatabaseTarget.parse(url);
        if (!target.identity().equals(args[1])) throw new IllegalArgumentException();

        phase = "catalog-input";
        var codec = new SharedDataCodec();
        boolean importing = required >= 4;
        byte[] bytes = importing ? readSnapshot(Path.of(args[2])) : null;
        Path reportPath = importing ? newReportPath(Path.of(args[3])) : null;
        boolean apply = action.equals("apply") || action.equals("photo-apply");
        boolean photoOnly = action.startsWith("photo-");
        if (importing) {
            verifyAssets(codec.parse(bytes));
            if (apply && !LocalityImporter.sha256(bytes).equals(args[4])) throw new IllegalArgumentException();
        }

        boolean inspection = action.equals("diagnose") || action.equals("inspect");
        boolean readOnly = inspection || action.equals("photo-preview");
        phase = "credentials-configuration";
        var datasource = new DriverManagerDataSource(url, CloudDatabaseTarget.requireEnvironment("DB_USER"),
                CloudDatabaseTarget.requireEnvironment("DB_PASSWORD"));
        var properties = new Properties();
        properties.setProperty("connectTimeout", "8");
        properties.setProperty("loginTimeout", "20");
        properties.setProperty("socketTimeout", "90");
        if (readOnly) {
            properties.setProperty("readOnly", "true");
            properties.setProperty("readOnlyMode", "always");
        }
        datasource.setConnectionProperties(properties);
        var jdbc = new JdbcTemplate(datasource);
        verifyConnection(datasource, target, readOnly);

        phase = "flyway-inspection";
        var flyway = Flyway.configure().dataSource(datasource).cleanDisabled(true).baselineOnMigrate(false)
                .ignoreMigrationPatterns("*:pending").load();
        if (inspection || action.equals("migrate")) {
            var migrations = flyway.info();
            if (inspection && migrations.current() != null) {
                flyway.validate();
                System.out.println("Applied migration checksums validated.");
            }
            printHistory(migrations);
            if (action.equals("diagnose")) return true;
            phase = "catalog-inspection";
            inspectCounts(jdbc);
            if (action.equals("migrate")) {
                phase = "flyway-migration";
                // Flyway first validates existing checksums, then migrates under its database lock.
                flyway.migrate();
                RenderConfiguration.requireCurrent(flyway);
                System.out.println("Packaged migrations applied and validated.");
            }
            return true;
        }
        RenderConfiguration.requireCurrent(flyway);
        phase = "catalog-import";
        var data = new SharedDataService(jdbc);
        var report = photoOnly ? data.importPhotos(bytes, apply, apply ? args[4] : null)
                : data.importData(bytes, apply, apply ? args[4] : null);
        var actions = new TreeMap<String, Integer>();
        for (var change : report.changes()) actions.merge(change.action(), 1, Integer::sum);
        System.out.printf("SHA-256: %s | ready=%s | applied=%s | %s%n",
                report.datasetSha256(), report.ready(), report.applied(), actions);
        phase = "report-output";
        Files.writeString(Objects.requireNonNull(reportPath), codec.json(report) + "\n", StandardOpenOption.CREATE_NEW);
        if (report.applied()) {
            phase = "catalog-inspection";
            printHistory(flyway.info());
            inspectCounts(jdbc);
        }
        return report.ready();
    }

    private void verifyConnection(DriverManagerDataSource datasource, CloudDatabaseTarget target, boolean readOnly)
            throws SQLException {
        phase = "jdbc-connect";
        long started = System.nanoTime();
        try (var connection = datasource.getConnection()) {
            // Only the client can attest to its TLS/SCRAM connection to Neon. pg_stat_ssl sees the compute's peer.
            System.out.printf("pgJDBC=%s | TLS=verify-full | channel binding=require | connected in %d ms%n",
                    connection.getMetaData().getDriverVersion(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
            phase = "database-identity";
            printDatabaseIdentity(connection, target.database(), readOnly);
        }
    }

    static void printDatabaseIdentity(Connection connection, String database, boolean readOnly) throws SQLException {
        try (var statement = connection.createStatement(); var row = statement.executeQuery("""
                    SELECT pg_catalog.current_database() AS db,
                        pg_catalog.current_setting('transaction_read_only')::boolean AS read_only,
                        pg_catalog.current_setting('server_version_num')::integer AS server_version,
                        pg_catalog.has_database_privilege(pg_catalog.current_database(), 'CONNECT') AS db_connect,
                        pg_catalog.has_database_privilege(pg_catalog.current_database(), 'CREATE') AS db_create,
                        pg_catalog.has_schema_privilege(pg_catalog.to_regnamespace('public'), 'USAGE') AS schema_usage,
                        pg_catalog.has_schema_privilege(pg_catalog.to_regnamespace('public'), 'CREATE') AS schema_create,
                        EXISTS (SELECT FROM pg_catalog.pg_available_extensions WHERE name='pg_trgm') AS trgm_available,
                        EXISTS (SELECT FROM pg_catalog.pg_extension WHERE extname='pg_trgm') AS trgm_installed
                """)) {
            if (!row.next() || !database.equals(row.getString("db"))) {
                throw new SQLException("Database identity mismatch", "3D000");
            }
            if (readOnly && !row.getBoolean("read_only")) {
                throw new SQLException("Read-only session required", "25000");
            }
            System.out.printf("PostgreSQL server_version_num=%d | database identity=matched | read-only=%s%n",
                    row.getInt("server_version"), row.getBoolean("read_only"));
            System.out.printf("Database CONNECT=%s CREATE=%s | public USAGE=%s CREATE=%s | pg_trgm available=%s installed=%s%n",
                    row.getBoolean("db_connect"), row.getBoolean("db_create"), row.getBoolean("schema_usage"),
                    row.getBoolean("schema_create"), row.getBoolean("trgm_available"), row.getBoolean("trgm_installed"));
        }
        if (readOnly) System.out.println("PostgreSQL backend TLS (informational only)=" + backendTls(connection));
    }

    private static String backendTls(Connection connection) {
        // Only an informational statistic. The client-to-proxy hop is independently enforced by pgJDBC.
        try (var statement = connection.createStatement(); var row = statement.executeQuery(
                "SELECT ssl FROM pg_catalog.pg_stat_ssl WHERE pid=pg_catalog.pg_backend_pid()")) {
            if (row.next() && row.getObject(1) instanceof Boolean ssl) return ssl.toString();
        } catch (SQLException unavailable) {
            System.out.println(CloudCatalogDiagnostics.describe("optional-backend-tls-statistic", unavailable));
        }
        return "unknown";
    }

    private static void printHistory(MigrationInfoService migrations) {
        var current = migrations.current();
        System.out.println("Flyway history version=" + (current == null ? "none" : current.getVersion())
                + " | pending=" + migrations.pending().length);
        for (var row : migrations.all()) {
            System.out.printf("Migration %s %s%n", row.getVersion(), row.getState().name());
        }
    }

    private static void inspectCounts(JdbcTemplate jdbc) {
        System.out.println("database_bytes=" + jdbc.queryForObject("SELECT pg_database_size(current_database())", Long.class));
        for (String table : new String[]{"villages", "village_photos", "village_population", "village_history_events",
                "village_landmarks", "village_agriculture", "village_facilities", "sources"}) {
            if (tableExists(jdbc, table)) System.out.println(table + "=" + jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class));
        }
        if (tableExists(jdbc, "locality_photo_submissions")) {
            System.out.println("managed_approved_photos=" + jdbc.queryForObject(
                    "SELECT count(*) FROM locality_photo_submissions WHERE status='APPROVED'", Long.class));
            System.out.println("stored_photo_bytes=" + jdbc.queryForObject(
                    "SELECT coalesce(sum(byte_count),0) FROM locality_photo_assets", Long.class));
        }
        if (tableExists(jdbc, "locality_metadata") && Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT to_regprocedure('qaryati_geographic_region(text,text,bigint)') IS NOT NULL", Boolean.class))) {
            jdbc.query("""
                    SELECT COALESCE(m.geographic_region, qaryati_geographic_region(v.governorate, NULL, v.id)) AS region,
                           count(*) FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id
                    GROUP BY region ORDER BY region
                    """, rows -> {
                while (rows.next()) System.out.println("Region " + rows.getString(1) + "=" + rows.getLong(2));
                return null;
            });
            System.out.println("Verified centres=" + jdbc.queryForObject("""
                    SELECT count(*) FROM village_location_sources l JOIN villages v ON l.village_id=v.id
                    AND l.latitude=v.latitude AND l.longitude=v.longitude WHERE l.verified
                    """, Long.class));
        }
        for (String table : new String[]{"app_users", "auth_sessions", "edit_requests", "edit_reviews"}) {
            if (tableExists(jdbc, table)) {
                long count = jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
                System.out.println(table + " has rows=" + (count > 0));
                System.out.println(table + "=" + count);
            }
        }
        for (String table : new String[]{"community_profiles", "community_memberships", "community_posts",
                "community_replies", "community_messages", "community_notifications", "community_reports",
                "user_role_changes", "user_account_changes", "shared_data_runs", "locality_photo_history"}) {
            if (tableExists(jdbc, table)) System.out.println(table + "=" + jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class));
        }
        System.out.println("unvalidated_public_foreign_keys=" + jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE connamespace = to_regnamespace('public') AND contype='f' AND NOT convalidated
                """, Long.class));
    }

    private static boolean tableExists(JdbcTemplate jdbc, String table) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "public." + table));
    }

    static Path newReportPath(Path path) {
        Path report = path.toAbsolutePath().normalize();
        Path parent = report.getParent();
        if (parent == null || Files.exists(report) || !Files.isDirectory(parent)) {
            throw new IllegalArgumentException("Report path must be a new file in an existing directory");
        }
        return report;
    }

    private static byte[] readSnapshot(Path file) throws IOException {
        try (var stream = Files.newInputStream(file)) {
            byte[] bytes = stream.readNBytes(SharedDataCodec.MAX_BYTES + 1);
            if (bytes.length > SharedDataCodec.MAX_BYTES) throw new IllegalArgumentException();
            return bytes;
        }
    }

    private static void verifyAssets(SharedDataset dataset) throws IOException {
        if (dataset.schemaVersion() != 3) throw new IllegalArgumentException();
        Map<String, Integer> entities = new TreeMap<>();
        for (var row : dataset.records()) {
            entities.merge(row.entity(), 1, Integer::sum);
            if (!row.entity().equals("village_photos")) continue;
            String key = (String) row.values().get("asset_key");
            String base = "/static/images/localities/" + key;
            if (!LocalityImporter.sha256(jpeg(base + ".jpg")).equals(key)) throw new IllegalArgumentException();
            jpeg(base + "-330.jpg");
        }
        jpeg("/static/images/battir-terraces.jpg");
        jpeg("/static/images/haris-salfit.jpg");
        System.out.println("V3 public rows: " + entities);
    }

    private static byte[] jpeg(String path) throws IOException {
        try (var input = CloudCatalogCli.class.getResourceAsStream(path)) {
            if (input == null) throw new IllegalArgumentException();
            byte[] bytes = input.readAllBytes();
            if (bytes.length < 4 || bytes[0] != (byte)0xff || bytes[1] != (byte)0xd8 || bytes[2] != (byte)0xff) {
                throw new IllegalArgumentException();
            }
            return bytes;
        }
    }
}
