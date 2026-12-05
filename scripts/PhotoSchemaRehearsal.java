import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import com.group11.qaryati.config.RenderConfiguration;

/** Local encrypted restore only. Row fingerprints and record contents stay in memory. */
class PhotoSchemaRehearsal {
    private static final Map<String, Set<String>> ADDED_COLUMNS = Map.of(
            "community_profiles", Set.of("username", "avatar", "cover", "preferred_language",
                    "website", "roots_description", "public_profile", "public_membership"),
            "community_ambassadors", Set.of("approved_by", "approved_at"));
    private static final Map<String, Set<String>> NEW_TABLES = Map.of(
            "community_heritage_connections", Set.of("user_id", "village_id"),
            "locality_photo_assets", Set.of("asset_key", "full_jpeg", "thumbnail_jpeg", "byte_count", "created_at"),
            "locality_photo_submissions", Set.of("id", "village_id", "asset_key", "contributor_id", "reviewer_id",
                    "supersedes", "legacy_supersedes", "status", "metadata", "geographic_verified",
                    "cover_eligible", "display_order", "created_at", "reviewed_at"),
            "locality_photo_legacy_settings", Set.of("photo_id", "archived", "cover_disabled", "display_order"),
            "locality_photo_covers", Set.of("village_id", "managed_id", "legacy_id"),
            "locality_photo_history", Set.of("id", "managed_id", "legacy_id", "actor_id", "action", "reason", "occurred_at"));

    private record Fingerprint(long count, byte[] digest) {
        boolean matches(Fingerprint other) {
            return count == other.count && MessageDigest.isEqual(digest, other.digest);
        }
    }

    public static void main(String[] args) {
        java.util.logging.LogManager.getLogManager().reset();
        if (org.slf4j.LoggerFactory.getLogger("org.flywaydb") instanceof ch.qos.logback.classic.Logger logger)
            logger.setLevel(ch.qos.logback.classic.Level.OFF);
        try {
            rehearse(args);
        } catch (Exception error) {
            // Never print SQL errors, connection configuration, hashes of private rows, or stack traces.
            System.err.println("Local rehearsal failed (" + error.getClass().getSimpleName() + ").");
            if (error instanceof java.sql.SQLException sql) System.err.println("SQLState=" + sql.getSQLState());
            if (error instanceof IllegalStateException) System.err.println(error.getMessage());
            System.exit(1);
        }
    }

    private static void rehearse(String[] args) throws Exception {
        require(args.length == 3 && Set.of("23","24").contains(args[2])
                && args[0].matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]{1,5}/photo_restore_[a-f0-9]{32}"),
                "Unexpected isolated database URL.");
        int baseline = Integer.parseInt(args[2]);
        var newTables = new java.util.HashMap<>(NEW_TABLES);
        if (baseline == 24) newTables.remove("community_heritage_connections");
        Path data = Path.of(args[1]).toRealPath();
        String user = System.getenv("QARYATI_RESTORE_USER");
        String password = System.getenv("QARYATI_RESTORE_PASSWORD");
        require(user != null && user.matches("restore_[a-f0-9]{32}") && password != null && password.length() >= 32,
                "The isolated role or password is missing.");
        require(data.getParent().getFileName().toString().equals("isolated-restore-" + user.substring(8)),
                "Unexpected isolated data directory.");
        try (Connection client = DriverManager.getConnection(args[0], user, password)) {
            Path postgresPath = Path.of(scalar(client, "SHOW data_directory")).toRealPath();
            require(postgresPath.equals(data) && "180007".equals(scalar(client, "SHOW server_version_num")),
                    "Loopback cluster identity or PostgreSQL 18.7 check failed.");
            require(args[0].endsWith("/"+scalar(client,"SELECT current_database()")), "Restore database identity mismatch.");
            var flyway = Flyway.configure().dataSource(args[0],user,password).schemas("public")
                    .cleanDisabled(true).baselineOnMigrate(false).ignoreMigrationPatterns("*:pending").load();
            flyway.validate();
            verifyHistory(flyway,baseline);
            try {
                RenderConfiguration.requireCurrent(flyway);
                throw new IllegalStateException("Production startup unexpectedly accepted a database with pending migrations.");
            } catch (org.flywaydb.core.api.exception.FlywayValidateException pending) {
                System.out.printf("Production startup guard rejected isolated V%d with V%d–V25 pending.%n", baseline, baseline+1);
            }
            var beforeColumns = columns(client);
            var before = fingerprints(client,beforeColumns);
            require(newTables.keySet().stream().noneMatch(before::containsKey), "The restored baseline contains unexpected new tables.");
            System.out.println("Restored PostgreSQL 18.7 / V"+baseline+"; original migration checksums validated.");
            require(flyway.migrate().migrationsExecuted == 25-baseline, "The isolated upgrade applied an unexpected number of migrations.");
            var strict = Flyway.configure().dataSource(args[0],user,password).schemas("public")
                    .cleanDisabled(true).baselineOnMigrate(false).ignoreMigrationPatterns(new String[0]).load();
            strict.validate();
            verifyHistory(strict,25);
            RenderConfiguration.requireCurrent(strict);
            System.out.println("Production startup guard accepted isolated V25.");
            var afterColumns = columns(client);
            var expectedTables = new java.util.HashSet<>(beforeColumns.keySet());
            expectedTables.addAll(newTables.keySet());
            require(afterColumns.keySet().equals(expectedTables), "Unexpected public tables after isolated upgrade.");
            for (var entry : beforeColumns.entrySet()) {
                var expected = new java.util.HashSet<>(entry.getValue());
                if (baseline == 23) expected.addAll(ADDED_COLUMNS.getOrDefault(entry.getKey(),Set.of()));
                require(Set.copyOf(afterColumns.get(entry.getKey())).equals(expected),
                        "Unexpected columns on " + entry.getKey());
            }
            for (var entry : newTables.entrySet()) {
                require(Set.copyOf(afterColumns.get(entry.getKey())).equals(entry.getValue())
                        && "0".equals(scalar(client,"SELECT count(*) FROM public."+identifier(entry.getKey()))),
                        "Unexpected new table state: " + entry.getKey());
            }
            for (var after : fingerprints(client,beforeColumns).entrySet()) {
                require(before.get(after.getKey()).matches(after.getValue()), "Preserved rows differ in " + after.getKey());
                System.out.printf("%s=%d unchanged%n",after.getKey(),after.getValue().count());
            }
            verifyReleaseConstraints(client);
            verifyPreviousReleaseGuard(args[0], user, password, data.getParent(), strict);
            require("0".equals(scalar(client,"""
                    SELECT count(*) FROM pg_constraint WHERE connamespace='public'::regnamespace AND contype='f' AND NOT convalidated
                    """)), "Unvalidated public foreign keys were found.");
            System.out.printf("V25 VERIFIED: %d existing tables unchanged; %d new empty tables match the release schema.%n",
                    before.size(),newTables.size());
        }
    }

    private static void verifyPreviousReleaseGuard(String url, String user, String password, Path directory,
                                                   Flyway upgraded) throws Exception {
        var resources = Files.createDirectory(directory.resolve("previous-release-migrations"));
        for (var migration : upgraded.info().all()) {
            if ("25".equals(migration.getVersion().getVersion())) continue;
            String script = migration.getScript();
            try (var input = PhotoSchemaRehearsal.class.getResourceAsStream("/db/migration/" + script)) {
                require(input != null, "Previous migration resource is missing.");
                Files.copy(input, resources.resolve(script));
            }
        }
        var previous = Flyway.configure().dataSource(url,user,password).schemas("public")
                .locations("filesystem:" + resources.toString().replace('\\','/'))
                .ignoreMigrationPatterns(new String[0]).load();
        var validation = previous.validateWithResult();
        require(!validation.validationSuccessful && validation.invalidMigrations.size() == 1
                && "25".equals(validation.invalidMigrations.getFirst().version),
                "V24 compatibility check failed for a reason other than the new migration.");
        System.out.println("Forward recovery: strict V24 validation rejects only V25; the V25 release validates.");
    }

    private static void verifyReleaseConstraints(Connection client) throws Exception {
        require("11".equals(scalar(client,"""
                SELECT count(*) FROM pg_index i JOIN pg_class idx ON idx.oid=i.indexrelid
                WHERE idx.relnamespace='public'::regnamespace AND i.indisvalid AND i.indisready
                  AND idx.relname IN ('community_profiles_username_unique','community_heritage_connections_village',
                     'community_posts_author_memories','locality_photo_gallery','locality_photo_moderation',
                     'locality_photo_owner','locality_photo_active_original','locality_photo_pending_original',
                     'locality_photo_pending_correction','locality_photo_pending_legacy_correction','locality_photo_history_submission')
                """)), "Missing or invalid V24/V25 application indexes.");
        require("6".equals(scalar(client,"""
                SELECT count(*) FROM pg_constraint
                WHERE connamespace='public'::regnamespace AND convalidated AND contype='p'
                  AND conrelid IN ('community_heritage_connections'::regclass,'locality_photo_assets'::regclass,
                     'locality_photo_submissions'::regclass,'locality_photo_legacy_settings'::regclass,
                     'locality_photo_covers'::regclass,'locality_photo_history'::regclass)
                """)), "Missing V24/V25 primary keys.");
        require("4".equals(scalar(client,"""
                SELECT count(*) FROM pg_constraint
                WHERE connamespace='public'::regnamespace AND convalidated AND contype='c'
                  AND ((conrelid='locality_photo_submissions'::regclass
                        AND (pg_get_constraintdef(oid) ILIKE '%reviewer_id IS DISTINCT FROM contributor_id%'
                             OR pg_get_constraintdef(oid) ILIKE '%cover_eligible%'))
                       OR (conrelid='locality_photo_covers'::regclass AND pg_get_constraintdef(oid) ILIKE '%num_nonnulls%')
                       OR (conrelid='community_ambassadors'::regclass AND pg_get_constraintdef(oid) ILIKE '%approved_by <> user_id%'))
                """)), "Missing moderation or cover-selection constraints.");
        require("5".equals(scalar(client,"""
                SELECT count(*) FROM information_schema.columns
                WHERE table_schema='public' AND is_nullable='NO'
                  AND ((table_name='community_profiles' AND column_name IN ('public_profile','public_membership')
                        AND column_default='false')
                    OR (table_name='locality_photo_submissions' AND column_name IN ('geographic_verified','cover_eligible')
                        AND column_default='false')
                    OR (table_name='locality_photo_submissions' AND column_name='status'
                        AND column_default='''PENDING''::character varying'))
                """)), "Missing V24/V25 privacy or moderation defaults.");
        System.out.println("V24/V25 indexes, six primary keys, four moderation/cover constraints and five safe defaults verified.");
    }

    private static void verifyHistory(Flyway flyway,int current) {
        var info=flyway.info();
        var migrations=info.all();
        require(info.current()!=null && info.current().getVersion().getVersion().equals(Integer.toString(current))
                && migrations.length==25,"Unexpected Flyway history.");
        for(int version=1;version<=25;version++) {
            final String expected=Integer.toString(version);
            var state=version<=current?MigrationState.SUCCESS:MigrationState.PENDING;
            require(Arrays.stream(migrations).anyMatch(m -> m.getVersion()!=null
                    && m.getVersion().getVersion().equals(expected) && m.getState()==state), "Unexpected Flyway state for V"+version);
        }
    }

    private static Map<String, List<String>> columns(Connection client) throws Exception {
        var result = new LinkedHashMap<String,List<String>>();
        try(var statement=client.createStatement(); var rows=statement.executeQuery("""
                SELECT c.table_name,c.column_name FROM information_schema.columns c
                JOIN information_schema.tables t USING(table_catalog,table_schema,table_name)
                WHERE c.table_schema='public' AND t.table_type='BASE TABLE' AND c.table_name<>'flyway_schema_history'
                ORDER BY c.table_name,c.ordinal_position
                """)) {
            while(rows.next()) result.computeIfAbsent(rows.getString(1), _ -> new ArrayList<>()).add(rows.getString(2));
        }
        return result;
    }

    private static Map<String,Fingerprint> fingerprints(Connection client,Map<String,List<String>> schema) throws Exception {
        var results = new LinkedHashMap<String,Fingerprint>();
        for(var table:schema.entrySet()) {
            var columns=String.join(",",table.getValue().stream().map(PhotoSchemaRehearsal::identifier).toList());
            String query="SELECT to_jsonb(row_value)::text COLLATE \"C\" AS canonical FROM (SELECT "+columns
                    +" FROM public."+identifier(table.getKey())+") row_value ORDER BY canonical";
            var digest=MessageDigest.getInstance("SHA-256");
            long count=0;
            try(var statement=client.createStatement(); var rows=statement.executeQuery(query)) {
                while(rows.next()) {
                    digest.update(rows.getString(1).getBytes(StandardCharsets.UTF_8));
                    digest.update((byte)'\n');
                    count++;
                }
            }
            results.put(table.getKey(),new Fingerprint(count,digest.digest()));
        }
        return results;
    }

    private static String identifier(String input) { return "\"" + input.replace("\"","\"\"") + "\""; }
    private static String scalar(Connection connection,String sql)throws Exception {
        try(var statement=connection.createStatement(); var rows=statement.executeQuery(sql)) {
            require(rows.next(),"An isolated metadata query returned no rows.");
            return rows.getString(1);
        }
    }
    private static void require(boolean value,String message) {
        if(!value) throw new IllegalStateException(message);
    }
}
