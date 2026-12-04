package com.group11.qaryati;

import com.group11.qaryati.locality.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print=org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class SharedDataTests {
    @Autowired JdbcTemplate owned;
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties)throws Exception{QaryatiApplicationTests.database(properties);}
    private final SharedDataCodec codec=new SharedDataCodec();
    private record Database(JdbcTemplate jdbc,SharedDataService service) { }
    private Database database(boolean differentIds){
        String schema="share_"+UUID.randomUUID().toString().replace("-","");owned.execute("CREATE SCHEMA "+schema);
        var ds=new DriverManagerDataSource(System.getenv("QARYATI_TEST_DB_URL")+"?currentSchema="+schema,"qaryati_test","");
        var jdbc=new JdbcTemplate(ds);
        if(differentIds){
            Flyway.configure().dataSource(ds).schemas(schema).defaultSchema(schema).target("1").load().migrate();
            jdbc.execute("ALTER TABLE villages ALTER COLUMN id RESTART WITH 10000");
            Flyway.configure().dataSource(ds).schemas(schema).defaultSchema(schema).target("3").load().migrate();
            jdbc.execute("ALTER TABLE sources ALTER COLUMN id RESTART WITH 50000");
        }
        Flyway.configure().dataSource(ds).schemas(schema).defaultSchema(schema).load().migrate();
        return new Database(jdbc,new SharedDataService(jdbc));
    }
    private long fixture(Database db){
        long source=db.jdbc.queryForObject("INSERT INTO sources(title,publisher,url,published_year) VALUES ('Synthetic sharing source','Synthetic publisher','https://example.test/shared-public',2000) RETURNING id",Long.class);
        long village=db.jdbc.queryForObject("INSERT INTO villages(name_ar,name_en,governorate,latitude,longitude) VALUES ('قرية مشاركة تجريبية','Synthetic sharing locality','Synthetic',31.5,35.0) RETURNING id",Long.class);
        db.jdbc.update("INSERT INTO source_metadata(source_id,retrieved_on,license) VALUES (?,DATE '2026-11-05','Synthetic test license')",source);
        db.jdbc.update("INSERT INTO locality_metadata(village_id,locality_type,historical_status,verified_on,identity_source_id,classification_source_id) VALUES (?,'VILLAGE','CURRENT',DATE '2026-11-05',?,?)",village,source,source);
        db.jdbc.update("INSERT INTO locality_external_ids(village_id,provider,external_id,source_id) VALUES (?,'WIKIDATA','Q999888000',?)",village,source);
        db.jdbc.update("INSERT INTO village_location_sources(village_id,latitude,longitude,source_id,retrieved_on,verification_note,verified,location_kind) VALUES (?,31.5,35,?,DATE '2026-11-05','Synthetic unverified coordinates',false,'UNKNOWN')",village,source);
        db.jdbc.update("INSERT INTO village_names(village_id,name,language_code,name_kind,source_id) VALUES (?,'Synthetic shared alias','en','ALTERNATIVE',?)",village,source);
        db.jdbc.update("INSERT INTO village_population(village_id,population_count,reference_year,source_id,notes,observation_type) VALUES (?,100,2000,?,'Synthetic observation','CENSUS')",village,source);
        db.jdbc.update("INSERT INTO village_history_events(village_id,event_year,title,description,source_id) VALUES (?,1900,'Synthetic shared event','Synthetic account',?)",village,source);
        db.jdbc.update("INSERT INTO village_landmarks(village_id,name,category,description,source_id) VALUES (?,'Synthetic shared landmark','CULTURAL','Synthetic description',?)",village,source);
        db.jdbc.update("INSERT INTO village_sources(village_id,source_id,reference_note) VALUES (?,?,'Published by contribution #987654')",village,source);
        db.jdbc.update("INSERT INTO village_agriculture(village_id,item_name,description,source_id) VALUES (?,'Synthetic olives','Synthetic crops',?)",village,source);
        db.jdbc.update("INSERT INTO village_facilities(village_id,facility_name,facility_type,description,source_id) VALUES (?,'Synthetic school','EDUCATION','Synthetic facility',?)",village,source);
        return village;
    }
    private SharedDataset.Report apply(Database db,byte[] data){return db.service.importData(data,true,LocalityImporter.sha256(data));}
    private long count(Database db,String table){return db.jdbc.queryForObject("SELECT count(*) FROM "+table,Long.class);}
    private long village(Database db){return db.jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Synthetic sharing locality'",Long.class);}

    @Test void photoOnlyDeltaKeepsAnchorsAndRejectsDuplicatesAndUnrelatedRows() {
        var db=database(false);
        long village=fixture(db);
        var baseline=codec.parse(db.service.exportData(null));
        var anchor=baseline.records().stream().filter(row->"Synthetic sharing locality".equals(row.values().get("name_en"))).findFirst().orElseThrow();
        String sourceKey=UUID.randomUUID().toString();
        var sourceValues=new HashMap<String,Object>();
        sourceValues.put("published_year",null);
        sourceValues.put("publisher","Wikimedia Commons");
        sourceValues.put("title","Synthetic test photograph");
        sourceValues.put("url","https://commons.wikimedia.org/wiki/File:Synthetic_fixture.jpg");
        var source=new SharedDataset.Row(sourceKey,"sources",sourceValues,List.of());
        var photoValues=new HashMap<String,Object>();
        photoValues.put("asset_key","be".repeat(32));
        photoValues.put("village_id",anchor.key());
        photoValues.put("source_id",sourceKey);
        photoValues.put("title","Synthetic test photograph");
        photoValues.put("author","Synthetic fixture");
        photoValues.put("original_url","https://upload.wikimedia.org/wikipedia/commons/0/00/Synthetic_fixture.jpg");
        photoValues.put("license_url","https://creativecommons.org/licenses/by/4.0/");
        photoValues.put("license","CC BY 4.0");
        photoValues.put("alt_text","Synthetic preview");
        photoValues.put("caption","Synthetic preview");
        photoValues.put("taken_when","2001");
        photoValues.put("photo_kind","DOCUMENTARY");
        photoValues.put("display_order",0);
        photoValues.put("verified_on","2026-11-05");
        var photo=new SharedDataset.Row(UUID.randomUUID().toString(),"village_photos",photoValues,List.of());
        byte[] delta=codec.encode(new SharedDataset(3,"qaryati-public",List.of(anchor,source,photo)));
        long sources=count(db,"sources"), runs=count(db,"shared_data_runs");
        var plan=db.service.importPhotos(delta,false,null);
        assertThat(plan.ready()).isTrue();
        assertThat(count(db,"sources")).isEqualTo(sources);
        assertThatThrownBy(()->db.service.importPhotos(delta,true,"wrong-hash")).isInstanceOf(IllegalArgumentException.class);
        assertThat(db.service.importPhotos(delta,true,LocalityImporter.sha256(delta)).applied()).isTrue();
        assertThat(count(db,"village_photos")).isEqualTo(1);
        assertThat(db.jdbc.queryForObject("SELECT village_id FROM village_photos",Long.class)).isEqualTo(village);
        assertThat(db.service.importPhotos(delta,true,LocalityImporter.sha256(delta)).changes())
                .allMatch(row->row.action().equals("UNCHANGED"));
        assertThat(count(db,"shared_data_runs")).isEqualTo(runs+1);

        var otherValues=new HashMap<>(photoValues);
        otherValues.put("asset_key","ec".repeat(32));
        otherValues.put("original_url","https://upload.wikimedia.org/wikipedia/commons/0/00/Synthetic_other.jpg");
        var duplicate=new SharedDataset.Row(UUID.randomUUID().toString(),"village_photos",otherValues,List.of());
        byte[] conflict=codec.encode(new SharedDataset(3,"qaryati-public",List.of(anchor,source,duplicate)));
        assertThat(db.service.importPhotos(conflict,false,null).ready()).isFalse();
        assertThatThrownBy(()->db.service.importPhotos(codec.encode(baseline),false,null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void deterministicRoundTripRemapsAllForeignKeysAndNeverPromotesUnverifiedCoordinates(){
        var a=database(false);var b=database(true);long original=fixture(a);
        byte[] data=a.service.exportData(null);assertThat(a.service.exportData(codec.parse(data))).isEqualTo(data);
        assertThat(b.service.importData(data,false,null).ready()).isTrue();assertThat(apply(b,data).applied()).isTrue();
        long imported=village(b);assertThat(imported).isNotEqualTo(original);
        assertThat(b.service.exportData(codec.parse(data))).isEqualTo(data);
        assertThat(b.jdbc.queryForObject("SELECT verified FROM village_location_sources WHERE village_id=?",Boolean.class,imported)).isFalse();
        assertThat(b.jdbc.queryForObject("SELECT s.url FROM village_population p JOIN sources s ON s.id=p.source_id WHERE p.village_id=?",String.class,imported)).isEqualTo("https://example.test/shared-public");
        for(String table:List.of("villages","sources","village_names","village_population","village_history_events","village_landmarks","village_agriculture","village_facilities","locality_external_ids","locality_metadata","source_metadata","village_location_sources","village_sources"))assertThat(count(b,table)).as(table).isEqualTo(count(a,table));
    }

    @Test void previewAndRepeatedImportsAreIdempotentAndDoNotChangeVillageBaseline(){
        var a=database(false);var b=database(false);fixture(a);byte[] data=a.service.exportData(null);
        long before=count(b,"villages"),runs=count(b,"shared_data_runs");
        assertThat(b.service.importData(data,false,null).applied()).isFalse();assertThat(count(b,"villages")).isEqualTo(before);assertThat(count(b,"shared_data_runs")).isEqualTo(runs);
        assertThatThrownBy(()->b.service.importData(data,true,"unreviewed")).isInstanceOf(IllegalArgumentException.class);
        assertThat(apply(b,data).ready()).isTrue();long id=village(b);
        String hash=b.jdbc.queryForObject("SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id=?",String.class,id);
        long population=count(b,"village_population");assertThat(apply(b,data).changes()).allMatch(c->c.action().equals("UNCHANGED"));
        assertThat(count(b,"village_population")).isEqualTo(population);
        b.service.exportData(codec.parse(data));assertThat(b.jdbc.queryForObject("SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id=?",String.class,id)).isEqualTo(hash);
    }

    @Test void regionSurvivesV2UpgradeAndV3RoundTripWithoutChangingVerification() {
        var a=database(false);var b=database(true);long id=fixture(a);
        var initial=codec.parse(a.service.exportData(null));
        var legacyRows=initial.records().stream().map(row -> {
            var values=new TreeMap<>(row.values());
            values.remove("geographic_region");
            return new SharedDataset.Row(row.key(),row.entity(),values,row.ancestors());
        }).toList();
        byte[] v2=codec.encode(new SharedDataset(2,"qaryati-public",legacyRows));
        assertThat(apply(b,v2).ready()).isTrue();
        a.jdbc.update("UPDATE locality_metadata SET geographic_region='GAZA_STRIP' WHERE village_id=?",id);
        byte[] v3=a.service.exportData(codec.parse(v2));
        assertThat(codec.parse(v3).schemaVersion()).isEqualTo(3);
        assertThat(apply(b,v3).ready()).isTrue();
        assertThat(apply(b,v2).ready()).isTrue();
        assertThat(apply(b,v3).changes()).allMatch(row -> row.action().equals("UNCHANGED"));
        assertThat(b.service.exportData(codec.parse(v3))).isEqualTo(v3);
        long mapped=village(b);
        assertThat(mapped).isNotEqualTo(id);
        assertThat(b.jdbc.queryForObject("SELECT geographic_region FROM locality_metadata WHERE village_id=?",String.class,mapped)).isEqualTo("GAZA_STRIP");
        assertThat(b.jdbc.queryForObject("SELECT verified FROM village_location_sources WHERE village_id=?",Boolean.class,mapped)).isFalse();
    }

    @Test void fourDevelopersExchangeFastForwardChangesAndRejectDivergentOrOldSnapshots(){
        var a=database(false);var b=database(false);var c=database(false);var d=database(false);fixture(a);
        byte[] base=a.service.exportData(null);for(var db:List.of(b,c,d))assertThat(apply(db,base).ready()).isTrue();
        b.jdbc.update("UPDATE villages SET name_origin='Synthetic newer approved origin' WHERE id=?",village(b));
        byte[] update=b.service.exportData(codec.parse(base));assertThat(apply(c,update).applied()).isTrue();
        assertThat(c.jdbc.queryForObject("SELECT name_origin FROM villages WHERE id=?",String.class,village(c))).isEqualTo("Synthetic newer approved origin");
        d.jdbc.update("UPDATE villages SET location_description='Synthetic local competing update' WHERE id=?",village(d));
        assertThat(apply(d,update).ready()).isFalse();assertThat(d.jdbc.queryForObject("SELECT name_origin FROM villages WHERE id=?",String.class,village(d))).isNull();
        assertThat(apply(c,base).ready()).isFalse();
        assertThatThrownBy(()->a.service.exportData(codec.parse(update))).isInstanceOf(IllegalArgumentException.class);
        assertThat(apply(a,update).ready()).isTrue();assertThat(a.service.exportData(codec.parse(update))).isEqualTo(update);
    }

    @Test void accountsSessionsPendingRejectedEvidenceAndOrphanSourcesNeverEnterExport(){
        var a=database(false);fixture(a);
        long user=a.jdbc.queryForObject("INSERT INTO app_users(email,display_name,password_hash,role) VALUES ('private-user@example.test','Not public','secret-password-hash','VISITOR') RETURNING id",Long.class);
        a.jdbc.update("INSERT INTO auth_sessions(token_hash,user_id,expires_at) VALUES ('secret-session-hash',?,CURRENT_TIMESTAMP+INTERVAL '1 day')",user);
        long source=a.jdbc.queryForObject("INSERT INTO sources(title,url) VALUES ('private-source-only','https://example.test/private-evidence') RETURNING id",Long.class);
        a.jdbc.update("INSERT INTO source_metadata(source_id,retrieved_on,license) VALUES (?,CURRENT_DATE,'private-license-only')",source);
        for(String status:List.of("PENDING","REJECTED"))a.jdbc.update("INSERT INTO edit_requests(editor_id,change_type,status,proposed_data,evidence_source_id,evidence_note) VALUES (?,'CREATE',?,?::jsonb,?,'private-claim-note')",user,status,"{\"nameAr\":\"private-unpublished-village\"}",source);
        String data=new String(a.service.exportData(null),java.nio.charset.StandardCharsets.UTF_8);
        for(String secret:List.of("private-user","secret-password","secret-session","private-source-only","private-evidence","private-license-only","private-unpublished","private-claim-note","app_users","auth_sessions","edit_requests","987654"))assertThat(data).doesNotContain(secret);
    }

    @Test void exportRefusesSensitivePublicTextAndValidationRejectsInjectedPrivateFieldsAndBrokenReferences(){
        var a=database(false);long id=fixture(a);byte[] clean=a.service.exportData(null);var dataset=codec.parse(clean);
        a.jdbc.update("UPDATE villages SET name_origin='password=DO-NOT-SHARE' WHERE id=?",id);
        assertThatThrownBy(()->a.service.exportData(dataset)).isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("DO-NOT-SHARE");
        var first=dataset.records().getFirst();var values=new TreeMap<>(first.values());values.put("password_hash","not-allowed");
        var bad=new ArrayList<>(dataset.records());bad.set(0,new SharedDataset.Row(first.key(),first.entity(),values,first.ancestors()));
        assertThatThrownBy(()->codec.encode(new SharedDataset(2,"qaryati-public",bad))).isInstanceOf(IllegalArgumentException.class);
        var missing=new ArrayList<>(dataset.records());missing.removeIf(r->r.entity().equals("sources"));
        assertThatThrownBy(()->codec.encode(new SharedDataset(2,"qaryati-public",missing))).isInstanceOf(IllegalArgumentException.class);
        var duplicate=new ArrayList<>(dataset.records());duplicate.add(new SharedDataset.Row(UUID.randomUUID().toString(),first.entity(),first.values(),first.ancestors()));
        assertThatThrownBy(()->codec.encode(new SharedDataset(2,"qaryati-public",duplicate))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void localDeletionAndPendingReviewBlockImportWithoutRestoringOrInvalidatingLocalWork(){
        var a=database(false);var b=database(false);fixture(a);byte[] base=a.service.exportData(null);apply(b,base);
        long id=village(b);long user=b.jdbc.queryForObject("INSERT INTO app_users(email,display_name,password_hash,role) VALUES ('review@example.test','Synthetic','unused','EDITOR') RETURNING id",Long.class);
        b.jdbc.update("INSERT INTO edit_requests(village_id,editor_id,change_type,proposed_data) VALUES (?,?,'UPDATE','{}')",id,user);
        a.jdbc.update("UPDATE villages SET name_origin='Synthetic shared update' WHERE id=?",village(a));byte[] update=a.service.exportData(codec.parse(base));
        assertThat(apply(b,update).ready()).isFalse();assertThat(b.jdbc.queryForObject("SELECT name_origin FROM villages WHERE id=?",String.class,id)).isNull();
        b.jdbc.update("DELETE FROM village_landmarks WHERE village_id=?",id);
        assertThat(apply(b,base).ready()).isFalse();assertThat(b.jdbc.queryForObject("SELECT count(*) FROM village_landmarks WHERE village_id=?",Long.class,id)).isZero();
        assertThatThrownBy(()->b.service.exportData(codec.parse(base))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void failureAfterEarlierInsertsRollsBackEntireImportIncludingRegistryAndAudit(){
        var a=database(false);var b=database(false);fixture(a);byte[] data=a.service.exportData(null);
        b.jdbc.execute("CREATE FUNCTION fail_shared_test() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN RAISE EXCEPTION 'Synthetic transaction failure'; END$$");
        b.jdbc.execute("CREATE TRIGGER fail_shared BEFORE INSERT ON village_landmarks FOR EACH ROW EXECUTE FUNCTION fail_shared_test()");
        long villages=count(b,"villages"),sources=count(b,"sources"),keys=count(b,"shared_data_keys");
        assertThat(b.service.importData(data,false,null).ready()).isTrue();
        assertThatThrownBy(()->apply(b,data)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(count(b,"villages")).isEqualTo(villages);assertThat(count(b,"sources")).isEqualTo(sources);assertThat(count(b,"shared_data_keys")).isEqualTo(keys);assertThat(count(b,"shared_data_runs")).isZero();
    }
}
