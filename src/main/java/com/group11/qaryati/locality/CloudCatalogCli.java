package com.group11.qaryati.locality;

import com.group11.qaryati.config.CloudDatabaseTarget;
import com.group11.qaryati.config.RenderConfiguration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Operator-only job. It never launches Spring MVC and never reads .env or exports data. */
public final class CloudCatalogCli {
    private CloudCatalogCli() { }

    public static void main(String[] args) {
        try {
            if (!run(args)) System.exit(2);
        } catch (IllegalArgumentException rejected) {
            System.err.println("Cloud catalog input rejected. Check the documented arguments, TLS configuration and snapshot.");
            System.exit(2);
        } catch (RuntimeException | IOException failure) {
            // Driver and server exceptions may include the database username or request details.
            System.err.println("Cloud catalog operation failed. Check connectivity, the migration history, the report path and database privileges.");
            System.exit(2);
        }
    }

    private static boolean run(String[] args) throws IOException {
        if (args.length == 2 && args[0].equals("verify")) {
            byte[] bytes = readSnapshot(Path.of(args[1]));
            verifyAssets(new SharedDataCodec().parse(bytes));
            System.out.println("Approved public resources verified. SHA-256: " + LocalityImporter.sha256(bytes));
            return true;
        }
        String action = args.length == 0 ? "" : args[0];
        int required = switch (action) {
            case "inspect", "migrate" -> 2;
            case "preview" -> 4;
            case "apply" -> 5;
            default -> throw new IllegalArgumentException();
        };
        if (args.length != required) throw new IllegalArgumentException();
        String url = CloudDatabaseTarget.requireEnvironment("DB_URL");
        CloudDatabaseTarget target = CloudDatabaseTarget.parse(url);
        if (!target.identity().equals(args[1])) throw new IllegalArgumentException();

        var codec = new SharedDataCodec();
        boolean importing = required >= 4;
        byte[] bytes = importing ? readSnapshot(Path.of(args[2])) : null;
        Path reportPath = importing ? Path.of(args[3]).toAbsolutePath().normalize() : null;
        boolean apply = action.equals("apply");
        if (importing) {
            if (Files.exists(reportPath) || !Files.isDirectory(reportPath.getParent())) throw new IllegalArgumentException();
            verifyAssets(codec.parse(bytes));
            if (apply && !LocalityImporter.sha256(bytes).equals(args[4])) throw new IllegalArgumentException();
        }

        var datasource = new DriverManagerDataSource(url, CloudDatabaseTarget.requireEnvironment("DB_USER"),
                CloudDatabaseTarget.requireEnvironment("DB_PASSWORD"));
        var properties = new Properties();
        properties.setProperty("connectTimeout", "8");
        properties.setProperty("socketTimeout", "90");
        datasource.setConnectionProperties(properties);
        var jdbc = new JdbcTemplate(datasource);
        String database = jdbc.queryForObject("SELECT current_database()", String.class);
        boolean tls = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT ssl FROM pg_stat_ssl WHERE pid=pg_backend_pid()", Boolean.class));
        if (!target.database().equals(database) || !tls) throw new IllegalStateException();

        var flyway = Flyway.configure().dataSource(datasource).cleanDisabled(true).baselineOnMigrate(false)
                .ignoreMigrationPatterns("*:pending").load();
        if (action.equals("inspect") || action.equals("migrate")) {
            inspect(jdbc, flyway);
            if (action.equals("migrate")) {
                // Flyway first validates existing checksums, then migrates under its database lock.
                flyway.migrate();
                RenderConfiguration.requireCurrent(flyway);
                System.out.println("Packaged migrations applied and validated.");
            }
            return true;
        }
        RenderConfiguration.requireCurrent(flyway);
        var report = new SharedDataService(jdbc).importData(bytes, apply, apply ? args[4] : null);
        var actions = new TreeMap<String, Integer>();
        for (var change : report.changes()) actions.merge(change.action(), 1, Integer::sum);
        System.out.printf("SHA-256: %s | ready=%s | applied=%s | %s%n",
                report.datasetSha256(), report.ready(), report.applied(), actions);
        Files.writeString(reportPath, codec.json(report) + "\n", StandardOpenOption.CREATE_NEW);
        if (report.applied()) inspect(jdbc, flyway);
        return report.ready();
    }

    private static void inspect(JdbcTemplate jdbc, Flyway flyway) {
        var migrations = flyway.info();
        System.out.println("PostgreSQL " + jdbc.queryForObject("SHOW server_version", String.class)
                + " | migration history version=" + (migrations.current() == null ? "none" : migrations.current().getVersion())
                + " | pending=" + migrations.pending().length + " | pg_trgm=" + jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM pg_extension WHERE extname='pg_trgm')", Boolean.class));
        for (var row : migrations.all()) {
            System.out.printf("Migration %s %s%n", row.getVersion(), row.getState());
        }
        for (String table : new String[]{"villages", "village_photos", "village_population", "village_history_events",
                "village_landmarks", "village_agriculture", "village_facilities", "sources"}) {
            if (tableExists(jdbc, table)) System.out.println(table + "=" + jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class));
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
            if (tableExists(jdbc, table)) System.out.println(table + " has rows="
                    + jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM " + table + ")", Boolean.class));
        }
    }

    private static boolean tableExists(JdbcTemplate jdbc, String table) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "public." + table));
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
