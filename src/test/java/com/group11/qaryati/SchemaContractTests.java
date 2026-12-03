package com.group11.qaryati;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Verify the submitted ER diagram against PostgreSQL, not merely Java entities. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL",
        matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class SchemaContractTests {
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @Test void erDiagramListsExactlyTheMigratedApplicationTablesAndColumns() throws Exception {
        String document = Files.readString(Path.of("docs", "ERD.md"));
        var blocks = Pattern.compile("(?m)^    ([a-z_]+) \\{\\R([\\s\\S]*?)^    \\}")
                .matcher(document);
        Map<String, TreeSet<String>> documented = new TreeMap<>();
        while (blocks.find()) {
            var columns = blocks.group(2).lines().filter(line -> !line.isBlank())
                    .map(line -> line.trim().split("\\s+")[1])
                    .collect(Collectors.toCollection(TreeSet::new));
            assertThat(documented.put(blocks.group(1), columns)).isNull();
        }
        assertThat(documented).isNotEmpty();
        Map<String, TreeSet<String>> actual = new TreeMap<>();
        jdbc.query("""
                SELECT c.table_name, c.column_name
                FROM information_schema.columns c
                JOIN information_schema.tables t USING (table_catalog, table_schema, table_name)
                WHERE c.table_schema='public' AND t.table_type='BASE TABLE'
                  AND c.table_name <> 'flyway_schema_history'
                ORDER BY c.table_name, c.ordinal_position
                """, rs -> {
                    actual.computeIfAbsent(rs.getString(1), _ -> new TreeSet<>())
                            .add(rs.getString(2));
                });
        assertThat(documented).isEqualTo(actual);
    }

    @Test void erDiagramRelationshipsMatchEveryActualForeignKeyIncludingJoinTables() throws Exception {
        String document = Files.readString(Path.of("docs", "ERD.md"));
        var relationships = Pattern.compile("(?m)^    ([a-z_]+) [|o}{-]+ ([a-z_]+) : .+$")
                .matcher(document);
        Map<String, Long> documented = new TreeMap<>();
        while (relationships.find()) {
            documented.merge(relationships.group(1) + "->" + relationships.group(2), 1L, (left, right) -> left + right);
        }
        List<String> relationshipsInDatabase = jdbc.query("""
                SELECT parent.relname, child.relname
                FROM pg_constraint c
                JOIN pg_class child ON child.oid=c.conrelid
                JOIN pg_namespace n ON n.oid=child.relnamespace
                JOIN pg_class parent ON parent.oid=c.confrelid
                WHERE n.nspname='public' AND c.contype='f'
                """, (rs, _) -> rs.getString(1) + "->" + rs.getString(2));
        Map<String, Long> actual = new TreeMap<>();
        relationshipsInDatabase.forEach(edge -> actual.merge(edge, 1L, (left, right) -> left + right));
        assertThat(documented).isEqualTo(actual);
    }

    @Test void publicationIdentityAndEvidenceKeysAreRealDatabaseConstraints() {
        assertThat(constraints("villages", "p")).containsExactly("PRIMARY KEY (id)");
        assertThat(constraints("villages", "u")).isEmpty();
        assertThat(constraints("locality_external_ids", "p"))
                .containsExactly("PRIMARY KEY (provider, external_id)");
        assertThat(constraints("locality_external_ids", "u"))
                .contains("UNIQUE (village_id, provider)");
        assertThat(constraints("village_names", "u"))
                .contains("UNIQUE (village_id, name, language_code, name_kind)");
        assertThat(constraints("village_population", "u"))
                .contains("UNIQUE (village_id, reference_year, source_id)");
        assertThat(constraints("edit_reviews", "u")).contains("UNIQUE (request_id)");
        assertThat(constraints("edit_requests", "f"))
                .contains("FOREIGN KEY (evidence_source_id) REFERENCES sources(id)");
        assertThat(constraints("edit_requests", "c")).anySatisfy(definition ->
                assertThat(definition).contains("evidence_note IS NOT NULL"));
        assertThat(constraints("contribution_publications", "p"))
                .containsExactly("PRIMARY KEY (request_id)");
        assertThat(constraints("contribution_publications", "f"))
                .contains("FOREIGN KEY (request_id) REFERENCES edit_requests(id) ON DELETE CASCADE",
                        "FOREIGN KEY (source_id) REFERENCES sources(id)",
                        "FOREIGN KEY (village_id) REFERENCES villages(id)");
        for (var entry : Map.of("edit_population_proposals", "village_population",
                "edit_history_proposals", "village_history_events",
                "edit_landmark_proposals", "village_landmarks",
                "edit_name_proposals", "village_names",
                "edit_agriculture_proposals", "village_agriculture",
                "edit_facility_proposals", "village_facilities").entrySet()) {
            assertThat(constraints(entry.getKey(), "p")).containsExactly("PRIMARY KEY (request_id)");
            assertThat(constraints(entry.getKey(), "f"))
                    .contains("FOREIGN KEY (target_id) REFERENCES " + entry.getValue() + "(id)");
        }
        String index = jdbc.queryForObject("""
                SELECT indexdef FROM pg_indexes
                WHERE schemaname='public' AND indexname='idx_edit_pending_submission'
                """, String.class);
        assertThat(index).contains("UNIQUE INDEX", "(editor_id, submission_key)", "PENDING",
                "submission_key IS NOT NULL");
    }

    @Test void v9UpgradePreservesExistingIdsPendingDraftAndVillageBaseline() {
        // The context has already proved server/data-directory ownership. A fresh
        // schema in that same disposable database models an existing V9 install.
        // Leave it for runner diagnostics; never clean/drop any schema/database.
        String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        var dataSource = new DriverManagerDataSource(System.getenv("QARYATI_TEST_DB_URL"),
                "qaryati_test", "");
        org.flywaydb.core.Flyway.configure().dataSource(dataSource)
                .schemas(schema).defaultSchema(schema).target("9").load().migrate();
        var upgrade = new JdbcTemplate(dataSource);
        List<Long> localityIds = upgrade.queryForList("SELECT id FROM " + schema
                + ".villages ORDER BY id", Long.class);
        assertThat(localityIds).hasSize(5);
        long village = localityIds.getFirst();
        String villageHash = upgrade.queryForObject("SELECT md5(to_jsonb(v)::text) FROM "
                + schema + ".villages v WHERE id=?", String.class, village);
        long editor = upgrade.queryForObject("INSERT INTO " + schema + """
                .app_users(email,display_name,password_hash,role)
                VALUES ('upgrade@example.test','Synthetic upgrade fixture','unused-fixture-hash','EDITOR')
                RETURNING id
                """, Long.class);
        long request = upgrade.queryForObject("INSERT INTO " + schema + """
                .edit_requests(village_id,editor_id,change_type,base_hash,proposed_data)
                VALUES (?,?,'UPDATE',?,CAST(? AS jsonb)) RETURNING id
                """, Long.class, village, editor, villageHash,
                "{\"nameAr\":\"Synthetic pending fixture\",\"governorate\":\"Synthetic\"}");
        String selection = "SELECT id,village_id,editor_id,status,base_hash,proposed_data::text AS draft FROM "
                + schema + ".edit_requests WHERE id=?";
        Map<String, Object> pending = upgrade.queryForMap(selection, request);

        org.flywaydb.core.Flyway.configure().dataSource(dataSource)
                .schemas(schema).defaultSchema(schema).load().migrate();

        assertThat(upgrade.queryForList("SELECT id FROM " + schema + ".villages ORDER BY id",
                Long.class)).isEqualTo(localityIds);
        assertThat(upgrade.queryForObject("SELECT md5(to_jsonb(v)::text) FROM " + schema
                + ".villages v WHERE id=?", String.class, village)).isEqualTo(villageHash);
        assertThat(upgrade.queryForMap(selection, request)).isEqualTo(pending);
        assertThat(upgrade.queryForObject("SELECT category FROM " + schema
                + ".edit_requests WHERE id=?", String.class, request)).isEqualTo("VILLAGE");
        assertThat(upgrade.queryForObject("SELECT count(*) FROM " + schema
                + ".flyway_schema_history WHERE success AND version IS NOT NULL", Integer.class))
                .isGreaterThanOrEqualTo(10);
    }

    @Test void v23UpgradePreservesExistingCommunityAuthenticationAndCatalogPhotos() {
        String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        var source = new DriverManagerDataSource(System.getenv("QARYATI_TEST_DB_URL"),"qaryati_test","");
        org.flywaydb.core.Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("23").load().migrate();
        var upgrade = new JdbcTemplate(source);
        String prefix=schema+".";
        long user=upgrade.queryForObject("INSERT INTO "+prefix+"app_users(email,display_name,password_hash,role) "
                +"VALUES ('v24@example.test','Synthetic fixture','unused-hash','VISITOR') RETURNING id",Long.class);
        long village=upgrade.queryForObject("SELECT min(id) FROM "+prefix+"villages",Long.class);
        long photoSource=upgrade.queryForObject("SELECT min(id) FROM "+prefix+"sources",Long.class);
        upgrade.update("INSERT INTO "+prefix+"village_photos(village_id,source_id,asset_key,title,author,original_url,"
                +"license_url,license,alt_text,caption,photo_kind,display_order,verified_on) VALUES "
                +"(?,?,repeat('b',64),'Synthetic photo','Synthetic author','https://example.test/photo',"
                +"'https://creativecommons.org/licenses/by/4.0/','CC BY 4.0','Synthetic alt','Synthetic caption','DOCUMENTARY',0,CURRENT_DATE)",
                village,photoSource);
        upgrade.update("INSERT INTO "+prefix+"auth_sessions(token_hash,user_id,expires_at) VALUES (repeat('a',64),?,now()+interval '1 hour')",user);
        upgrade.update("INSERT INTO "+prefix+"community_profiles(user_id,origin_id,bio,allow_contact) VALUES (?,?,?,true)",
                user,village,"Existing synthetic bio");
        upgrade.update("INSERT INTO "+prefix+"community_memberships(village_id,user_id) VALUES (?,?)",village,user);
        var post = upgrade.queryForObject("INSERT INTO "+prefix+"community_posts(village_id,author_id,kind,category,title,body)"
                +" VALUES (?,?,'MEMORY','HISTORY','Legacy note','Synthetic text') RETURNING id",UUID.class,village,user);
        upgrade.update("INSERT INTO "+prefix+"community_replies(post_id,author_id,body) VALUES (?,?,'Synthetic reply')",post,user);
        upgrade.update("INSERT INTO "+prefix+"community_reports(reporter_id,kind,target,reason) VALUES (?,'POST',?,'OTHER')",user,post);
        upgrade.update("INSERT INTO "+prefix+"community_notifications(user_id,kind) VALUES (?,'REPLY')",user);
        long peer=upgrade.queryForObject("INSERT INTO "+prefix+"app_users(email,display_name,password_hash,role) "
                +"VALUES ('peer-v24@example.test','Synthetic peer','unused-hash','VERIFIER') RETURNING id",Long.class);
        var contact=upgrade.queryForObject("INSERT INTO "+prefix
                +"community_contacts(requester_id,recipient_id,village_id,topic,introduction,status)"
                +" VALUES (?,?,?,'Topic','Synthetic introduction','ACCEPTED') RETURNING id",UUID.class,user,peer,village);
        upgrade.update("INSERT INTO "+prefix+"community_conversations(id) VALUES (?)",contact);
        upgrade.update("INSERT INTO "+prefix+"community_messages(conversation_id,sender_id,body) VALUES (?,?,'Synthetic message')",contact,user);
        long contribution=upgrade.queryForObject("INSERT INTO "+prefix
                +"edit_requests(village_id,editor_id,change_type,status,proposed_data) VALUES (?,?,'UPDATE','APPROVED','{}'::jsonb) RETURNING id",
                Long.class,village,user);
        upgrade.update("INSERT INTO "+prefix+"edit_reviews(request_id,reviewer_id,decision) VALUES (?,?,'APPROVED')",contribution,peer);
        var tables=List.of("villages","sources","app_users","auth_sessions","community_memberships","community_posts",
                "community_replies","community_reports","community_notifications","community_contacts",
                "community_conversations","community_messages","edit_requests","edit_reviews","village_photos");
        var initial=tables.stream().map(table->rowFingerprints(upgrade,prefix,table)).toList();
        org.flywaydb.core.Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).load().migrate();
        assertThat(tables.stream().map(table->rowFingerprints(upgrade,prefix,table)).toList()).isEqualTo(initial);
        var profile=upgrade.queryForMap("SELECT bio,origin_id,allow_contact,public_profile,public_membership FROM "+prefix
                +"community_profiles WHERE user_id=?",user);
        assertThat(profile).containsEntry("bio","Existing synthetic bio").containsEntry("origin_id",village)
                .containsEntry("allow_contact",true).containsEntry("public_profile",false).containsEntry("public_membership",false);
        assertThat(upgrade.queryForObject("SELECT max(version::int) FROM "+prefix+
                "flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class)).isEqualTo(25);
    }

    private List<String> rowFingerprints(JdbcTemplate source,String prefix,String table) {
        return source.queryForList("SELECT md5(to_jsonb(row)::text) FROM "+prefix+table+" AS row ORDER BY 1",String.class);
    }

    private List<String> constraints(String table, String type) {
        return jdbc.queryForList("""
                SELECT pg_get_constraintdef(c.oid)
                FROM pg_constraint c
                JOIN pg_class t ON t.oid=c.conrelid
                JOIN pg_namespace n ON n.oid=t.relnamespace
                WHERE n.nspname='public' AND t.relname=? AND CAST(c.contype AS text)=?
                ORDER BY c.conname
                """, String.class, table, type);
    }

    @Test void v11UpgradeRebuildsSearchKeysWithoutChangingPublishedRows() throws Exception {
        String schema="unicode_upgrade_"+UUID.randomUUID().toString().replace("-","");
        var dataSource=new DriverManagerDataSource(System.getenv("QARYATI_TEST_DB_URL"),"qaryati_test","");
        org.flywaydb.core.Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).target("11").load().migrate();
        var upgrade=new JdbcTemplate(dataSource);
        long id=upgrade.queryForObject("INSERT INTO "+schema+".villages(name_ar,governorate) VALUES ('ﺑﻴﺖ  لحم','Synthetic upgrade') RETURNING id",Long.class);
        String before=upgrade.queryForObject("SELECT to_jsonb(v)::text FROM "+schema+".villages v WHERE id=?",String.class,id);
        org.flywaydb.core.Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).load().migrate();
        assertThat(upgrade.queryForObject("SELECT to_jsonb(v)::text FROM "+schema+".villages v WHERE id=?",String.class,id)).isEqualTo(before);
        try(var connection=dataSource.getConnection();var statement=connection.createStatement()) {
            statement.execute("SET search_path TO "+schema+",public");
            statement.execute("SET enable_seqscan=off");
            String sql="SELECT id FROM villages WHERE qaryati_search_normalize(name_ar)='بيت لحم'";
            try(var result=statement.executeQuery(sql)){assertThat(result.next()).isTrue();assertThat(result.getLong(1)).isEqualTo(id);assertThat(result.next()).isFalse();}
            try(var plan=statement.executeQuery("EXPLAIN "+sql)){StringBuilder text=new StringBuilder();while(plan.next())text.append(plan.getString(1));assertThat(text.toString()).contains("idx_search_normalized_ar");}
        }
    }
}
