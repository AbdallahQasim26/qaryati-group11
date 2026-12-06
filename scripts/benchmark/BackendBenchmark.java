import com.group11.qaryati.QaryatiApplication;
import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.SessionService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Real HTTP measurements against synthetic facts in a verified disposable cluster. */
class BackendBenchmark {
    private static final int WARMUPS = 5, SAMPLES = 20;
    private static final AtomicLong SQL_STATEMENTS=new AtomicLong();
    private static volatile boolean captureSearchSql;
    private static final java.util.concurrent.ConcurrentLinkedQueue<QueryTrace> SEARCH_SQL=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private record QueryTrace(String sql,List<Object> bindings) { }
    private final JdbcTemplate jdbc;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String base, reviewerToken, editorToken;
    private final long editorId, sourceId;
    private final List<Map<String,Object>> measurements = new ArrayList<>();
    private final String label = System.getenv("QARYATI_BENCHMARK_LABEL");
    private final String k6 = System.getenv("QARYATI_BENCHMARK_K6");

    BackendBenchmark(JdbcTemplate jdbc, int port, String reviewerToken, String editorToken,long editorId) {
        this.jdbc=jdbc; this.base="http://127.0.0.1:"+port; this.reviewerToken=reviewerToken; this.editorToken=editorToken;this.editorId=editorId;
        this.sourceId=jdbc.queryForObject("INSERT INTO sources(title,url) VALUES ('Synthetic benchmark source','https://example.invalid/benchmark') RETURNING id",Long.class);
    }

    public static void main(String[] args) throws Exception {
        verifyCluster();
        String url=System.getenv("QARYATI_BENCHMARK_DB_URL");
        var application=new SpringApplication(QaryatiApplication.class,CountingConfiguration.class);
        try (var context=application.run("--spring.datasource.url="+url,
                "--spring.datasource.username=qaryati_benchmark", "--spring.datasource.password=",
                "--app.bootstrap.enabled=false", "--server.address=127.0.0.1", "--server.port=0",
                "--debug=false", "--logging.level.root=WARN", "--logging.level.org.springframework=WARN",
                "--logging.level.org.hibernate=WARN")) {
            var users=context.getBean(AppUserRepository.class);
            var editor=users.saveAndFlush(new AppUser("benchmark-editor@example.invalid","Synthetic benchmark editor","no-interactive-login","EDITOR"));
            var reviewer=users.saveAndFlush(new AppUser("benchmark-reviewer@example.invalid","Synthetic benchmark reviewer","no-interactive-login","VERIFIER"));
            var token=context.getBean(SessionService.class).issue(reviewer).accessToken();
            var editorToken=context.getBean(SessionService.class).issue(editor).accessToken();
            var benchmark=new BackendBenchmark(context.getBean(JdbcTemplate.class),((WebServerApplicationContext)context).getWebServer().getPort(),token,editorToken,editor.getId());
            benchmark.run(1,1000);
            benchmark.run(1001,10000);
            benchmark.measureCommunityQueries();
            benchmark.measureDiverseSearches();
            var output=new LinkedHashMap<String,Object>();
            output.put("label",benchmark.label);
            output.put("recordedAt",java.time.OffsetDateTime.now().toString());
            output.put("java",System.getProperty("java.version"));
            output.put("postgres",benchmark.jdbc.queryForObject("SHOW server_version",String.class));
            output.put("os",System.getProperty("os.name")+" "+System.getProperty("os.version"));
            output.put("processors",Runtime.getRuntime().availableProcessors());
            output.put("warmups",WARMUPS); output.put("samples",SAMPLES);
            output.put("fixturePhases", "1,000 then 10,000 English synthetic localities; 100 Arabic aliases; 10,000 Arabic canonical names; final mixed phase with nullable English names/governorates, missing metadata, homonyms, multiple alias kinds and skewed classifications/regions. Five Flyway seed localities remain unchanged.");
            output.put("httpClient","JDK HttpClient, loopback HTTP/1.1, sequential requests; application startup and fixture generation excluded");
            output.put("sqlCount","Benchmark-only DataSource proxy counts connection.prepareStatement/createStatement calls, including JPA, JDBC and authentication; transaction commit/rollback is excluded");
            output.put("measurements",benchmark.measurements);
            output.put("indexInventory",benchmark.jdbc.queryForList("SELECT tablename,indexname,indexdef,pg_size_pretty(pg_relation_size(indexname::regclass)) AS size FROM pg_indexes WHERE schemaname='public' ORDER BY tablename,indexname"));
            Path report=Path.of("target","performance-"+System.getenv("QARYATI_BENCHMARK_LABEL")+".json");
            Files.writeString(report,JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(output));
            System.out.println("BENCHMARK_REPORT="+report.toAbsolutePath());
        }
    }

    @org.springframework.context.annotation.Configuration(proxyBeanMethods=false)
    static class CountingConfiguration {
        @org.springframework.context.annotation.Bean
        static org.springframework.beans.factory.config.BeanPostProcessor countSql() {
            return new org.springframework.beans.factory.config.BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean,String name) {
                    if (!(bean instanceof javax.sql.DataSource)) return bean;
                    return java.lang.reflect.Proxy.newProxyInstance(BackendBenchmark.class.getClassLoader(),new Class<?>[]{javax.sql.DataSource.class},(_,method,args)-> {
                        try {
                            Object value=method.invoke(bean,args);
                            if (!(value instanceof java.sql.Connection connection)) return value;
                            return java.lang.reflect.Proxy.newProxyInstance(BackendBenchmark.class.getClassLoader(),new Class<?>[]{java.sql.Connection.class},(_,connectionMethod,connectionArgs)-> {
                                if(connectionMethod.getName().equals("prepareStatement") || connectionMethod.getName().equals("createStatement")) SQL_STATEMENTS.incrementAndGet();
                                try {
                                    Object statement=connectionMethod.invoke(connection,connectionArgs);
                                    if(!captureSearchSql || !(statement instanceof java.sql.PreparedStatement prepared)
                                            || !(connectionArgs[0] instanceof String sql) || !sql.toLowerCase(Locale.ROOT).contains("from villages")) return statement;
                                    Map<Integer,Object> bindings=new TreeMap<>();
                                    return java.lang.reflect.Proxy.newProxyInstance(BackendBenchmark.class.getClassLoader(),new Class<?>[]{java.sql.PreparedStatement.class},(_,statementMethod,statementArgs)->{
                                        String operation=statementMethod.getName();
                                        if(operation.equals("clearParameters")) bindings.clear();
                                        if(operation.startsWith("set")&&statementArgs!=null&&statementArgs.length>=2&&statementArgs[0] instanceof Integer index)
                                            bindings.put(index,operation.equals("setNull")?null:statementArgs[1]);
                                        if(operation.startsWith("execute")) SEARCH_SQL.add(new QueryTrace(sql,new ArrayList<>(bindings.values())));
                                        try{return statementMethod.invoke(prepared,statementArgs);}
                                        catch(java.lang.reflect.InvocationTargetException ex){throw ex.getCause();}
                                    });
                                }
                                catch(java.lang.reflect.InvocationTargetException ex) { throw ex.getCause(); }
                            });
                        } catch(java.lang.reflect.InvocationTargetException ex) { throw ex.getCause(); }
                    });
                }
            };
        }
    }

    private static void verifyCluster() throws Exception {
        String run=System.getenv("QARYATI_BENCHMARK_RUN_ID"), url=System.getenv("QARYATI_BENCHMARK_DB_URL");
        if (run==null || !run.matches("[a-f0-9]{32}") || url==null || !url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_benchmark_db")) throw new IllegalStateException("Use scripts/benchmark-local.ps1");
        Path data=Path.of(System.getenv("QARYATI_BENCHMARK_DATA_DIR")).toRealPath(), target=Path.of("target").toRealPath();
        if (!data.startsWith(target) || !data.getFileName().toString().equals("data") || !data.getParent().getFileName().toString().equals("postgres-benchmark-"+run)
                || !Files.readString(data.getParent().resolve("benchmark-run.id")).trim().equals(run)) throw new IllegalStateException("Invalid benchmark cluster identity");
        try (var connection=DriverManager.getConnection(url,"qaryati_benchmark",""); var statement=connection.createStatement(); var result=statement.executeQuery("SHOW data_directory")) {
            if (!result.next() || !Path.of(result.getString(1)).toRealPath().equals(data)) throw new IllegalStateException("Refusing unowned database");
        }
    }

    private void run(int start,int size) throws Exception {
        jdbc.update("INSERT INTO villages(name_ar,name_en,governorate) SELECT 'Synthetic benchmark fixture-'||lpad(i::text,6,'0'),'Synthetic benchmark fixture-'||lpad(i::text,6,'0'),'Synthetic benchmark region' FROM generate_series(?,?) i",start,size);
        jdbc.update("INSERT INTO village_names(village_id,name,language_code,name_kind,source_id) SELECT id,'Synthetic alias fixture-'||right(name_en,6),'en','ALTERNATIVE',? FROM villages v WHERE name_ar LIKE 'Synthetic benchmark fixture-%' AND NOT EXISTS (SELECT 1 FROM village_names n WHERE n.village_id=v.id)",sourceId);
        jdbc.update("INSERT INTO locality_metadata(village_id,locality_type,historical_status,verified_on,identity_source_id) SELECT id,'VILLAGE','CURRENT',CURRENT_DATE,? FROM villages v WHERE name_ar LIKE 'Synthetic benchmark fixture-%' ON CONFLICT DO NOTHING",sourceId);
        jdbc.update("INSERT INTO edit_requests(village_id,editor_id,change_type,proposed_data) SELECT id,?,'UPDATE',jsonb_build_object('nameAr',name_ar) FROM villages v WHERE name_ar LIKE 'Synthetic benchmark fixture-%' AND mod(id,10)=0 AND NOT EXISTS (SELECT 1 FROM edit_requests r WHERE r.village_id=v.id)",editorId);
        long profile=jdbc.queryForObject("SELECT id FROM villages WHERE name_en='Synthetic benchmark fixture-000042'",Long.class);
        if(start==1) {
            jdbc.update("INSERT INTO village_population(village_id,population_count,reference_year,source_id,notes,observation_type) SELECT ?,i*10,1980+i,?,'Synthetic benchmark observation','ESTIMATE' FROM generate_series(1,20) i",profile,sourceId);
            jdbc.update("INSERT INTO village_history_events(village_id,event_year,title,description,source_id) SELECT ?,1980+i,'Synthetic benchmark event '||i,'Synthetic evidence only',? FROM generate_series(1,20) i",profile,sourceId);
            jdbc.update("INSERT INTO village_landmarks(village_id,name,category,description,source_id) SELECT ?,'Synthetic benchmark landmark '||i,'Synthetic','Synthetic evidence only',? FROM generate_series(1,20) i",profile,sourceId);
            jdbc.update("INSERT INTO village_sources(village_id,source_id,reference_note) VALUES (?,?,'Synthetic benchmark only')",profile,sourceId);
        }
        jdbc.execute("VACUUM (ANALYZE) villages"); jdbc.execute("VACUUM (ANALYZE) village_names"); jdbc.execute("ANALYZE locality_metadata"); jdbc.execute("ANALYZE edit_requests");
        String selective="/api/v1/villages/search?name=fixture-000042&size=20";
        String broad="/api/v1/villages/search?name=benchmark&size=20&page=5";
        String sortedBroad="/api/v1/villages/search?name=benchmark&governorate=Synthetic%20benchmark%20region&size=20&page=5&sortBy=nameEn&direction=DESC";
        measure(size,"search-selective",selective,false);
        measure(size,"search-broad-page",broad,false);
        measure(size,"search-broad-page-k6",sortedBroad,false);
        capturePlan(size,"actual-api-selective",selective);
        capturePlan(size,"actual-api-broad-page",broad);
        capturePlan(size,"actual-api-broad-page-k6",sortedBroad);
        if (anchoredSearchAvailable()) {
            measure(size,"search-exact","/api/v1/villages/search?name=Synthetic%20benchmark%20fixture-000042&match=EXACT&size=20",false);
            measure(size,"search-prefix","/api/v1/villages/search?name=Synthetic%20benchmark%20fixture-00004&match=PREFIX&size=20",false);
        }
        measure(size,"profile-20-population-20-events-20-landmarks","/api/v1/villages/"+profile+"/profile",false);
        measure(size,"profile-history-page-5-of-20","/api/v1/villages/"+profile+"/history?limit=5&offset=5",false);
        measure(size,"pending-review-page","/api/v1/edit-requests/pending?size=20&page=0",true);
        // Identical logical lookup, captured with buffers and actual runtime rather than estimated cost.
        String baseline="SELECT v.id FROM villages v WHERE qaryati_search_normalize(v.name_ar) LIKE '%fixture-000042%' ESCAPE '!' OR qaryati_search_normalize(v.name_en) LIKE '%fixture-000042%' ESCAPE '!' OR EXISTS (SELECT 1 FROM village_names n WHERE n.village_id=v.id AND qaryati_search_normalize(n.name) LIKE '%fixture-000042%' ESCAPE '!') ORDER BY v.name_ar,v.id LIMIT 20";
        String candidate="SELECT v.id FROM villages v WHERE v.id IN (SELECT id FROM villages WHERE qaryati_search_normalize(name_ar) LIKE '%fixture-000042%' ESCAPE '!' UNION SELECT id FROM villages WHERE qaryati_search_normalize(name_en) LIKE '%fixture-000042%' ESCAPE '!' UNION SELECT village_id FROM village_names WHERE qaryati_search_normalize(name) LIKE '%fixture-000042%' ESCAPE '!') ORDER BY v.name_ar,v.id LIMIT 20";
        explain(size,"baseline-correlated-substring",baseline);
        explain(size,"candidate-union-substring",candidate);
        explain(size,"exact-canonical-name","SELECT id FROM villages WHERE qaryati_search_normalize(name_en)='synthetic benchmark fixture-000042'");
        explain(size,"exact-all-name-candidates","SELECT v.id FROM villages v WHERE v.id IN (SELECT id FROM villages WHERE qaryati_search_normalize(name_ar) LIKE 'synthetic benchmark fixture-000042' ESCAPE '!' UNION SELECT id FROM villages WHERE qaryati_search_normalize(name_en) LIKE 'synthetic benchmark fixture-000042' ESCAPE '!' UNION SELECT village_id FROM village_names WHERE qaryati_search_normalize(name) LIKE 'synthetic benchmark fixture-000042' ESCAPE '!') ORDER BY v.name_ar,v.id LIMIT 20");
        if(anchoredSearchAvailable()) measureWrites(size);
        if (k6 != null && !k6.isBlank()) {
            Path summary = Path.of("target", "k6-" + label + "-" + size + ".json");
            var command = new ProcessBuilder(k6, "run", "--quiet", "--no-color", "--no-usage-report",
                    "--summary-export", summary.toString(), "--env", "BASE_URL=" + base,
                    "--env", "FIXTURE_SIZE=" + size, "k6/academic-search.js").inheritIO();
            Process load = command.start();
            try {
                if (!load.waitFor(65, java.util.concurrent.TimeUnit.SECONDS) || load.exitValue() != 0)
                    throw new IllegalStateException("k6 did not pass for " + size + " records");
            } finally {
                if (load.isAlive()) load.destroyForcibly();
            }
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT to_regprocedure('qaryati_geographic_region(text,text,bigint)') IS NOT NULL", Boolean.class))) {
            measureGeographicCoverage(size, broad);
        }
    }

    private void measureGeographicCoverage(int size, String broad) throws Exception {
        jdbc.update("""
                UPDATE locality_metadata m SET geographic_region = CASE mod(v.id, 3)
                    WHEN 0 THEN 'GAZA_STRIP' WHEN 1 THEN 'WEST_BANK' ELSE 'PALESTINE_1948' END
                FROM villages v WHERE v.id=m.village_id AND v.name_en LIKE 'Synthetic benchmark fixture-%'
                  AND m.geographic_region IS NULL
                """);
        jdbc.execute("ANALYZE locality_metadata");
        String region = "geographicRegion=GAZA_STRIP";
        String filtered = broad + "&" + region;
        measure(size, "coverage-unfiltered-search-control", broad, false);
        measure(size, "coverage-filtered-search", filtered, false);
        measure(size, "coverage-filtered-map", "/api/v1/villages/map?limit=200&" + region, false);
        measure(size, "coverage-aggregate", "/api/v1/villages/coverage?" + region, false);
        capturePlan(size, "actual-api-coverage-search", filtered);
        explain(size, "coverage-region-count-original-expression", """
                SELECT count(*) FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id
                WHERE qaryati_geographic_region(v.governorate,m.geographic_region,v.id)='GAZA_STRIP'
                """);
        explain(size, "coverage-region-count-explicit-first", """
                SELECT count(*) FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id
                WHERE COALESCE(m.geographic_region,qaryati_geographic_region(v.governorate,NULL,v.id))='GAZA_STRIP'
                """);
    }

    private static boolean anchoredSearchAvailable() {
        try { Class.forName("com.group11.qaryati.village.NameSearch"); return true; }
        catch (ClassNotFoundException ignored) { return false; }
    }

    private void measureCommunityQueries() throws Exception {
        measure(10000,"search-english-alias","/api/v1/villages/search?name=Synthetic%20alias%20fixture-000042&match=EXACT&size=20",false);
        measure(10000,"search-filtered-prefix","/api/v1/villages/search?name=Synthetic%20benchmark%20fixture-00004&match=PREFIX&governorate=Synthetic%20benchmark%20region&localityType=VILLAGE&size=20",false);
        measure(10000,"search-governorate-page","/api/v1/villages/search?governorate=Synthetic%20benchmark%20region&size=20",false);
        measure(10000,"search-descending-page","/api/v1/villages/search?name=benchmark&direction=DESC&sortBy=nameEn&size=20&page=5",false);
        measure(10000,"identity-candidates","/api/v1/villages/identity-candidates?name=Synthetic%20alias%20fixture-000042",false);
        explain(10000,"exact-alias","SELECT village_id FROM village_names WHERE qaryati_search_normalize(name)='synthetic alias fixture-000042'");
        explain(10000,"prefix-name","SELECT id FROM villages WHERE qaryati_search_normalize(name_en) LIKE 'synthetic benchmark fixture-00004%' ESCAPE '!'");
        explain(10000,"filtered-prefix","SELECT v.id FROM villages v JOIN locality_metadata m ON m.village_id=v.id WHERE qaryati_search_normalize(v.name_en) LIKE 'synthetic benchmark fixture-00004%' ESCAPE '!' AND qaryati_region_key(v.governorate)=qaryati_region_key('Synthetic benchmark region') AND m.locality_type='VILLAGE' ORDER BY v.name_ar,v.id LIMIT 20");
        explain(10000,"broad-count","SELECT count(*) FROM villages v WHERE qaryati_search_normalize(v.name_ar) LIKE '%benchmark%' OR qaryati_search_normalize(v.name_en) LIKE '%benchmark%' OR EXISTS (SELECT 1 FROM village_names n WHERE n.village_id=v.id AND qaryati_search_normalize(n.name) LIKE '%benchmark%')");
        explain(10000,"governorate-page","SELECT v.id FROM villages v WHERE qaryati_region_key(v.governorate)=qaryati_region_key('Synthetic benchmark region') ORDER BY v.name_ar,v.id LIMIT 20");
        // Additional Arabic fixtures come after all comparable before/after paths.
        jdbc.update("INSERT INTO village_names(village_id,name,language_code,name_kind,source_id) SELECT id,'تجمع قياس اصطناعي-'||right(name_en,6),'ar','ALTERNATIVE',? FROM villages WHERE name_en BETWEEN 'Synthetic benchmark fixture-000001' AND 'Synthetic benchmark fixture-000100'",sourceId);
        jdbc.execute("ANALYZE village_names");
        measure(10000,"search-arabic-alias","/api/v1/villages/search?name="+java.net.URLEncoder.encode("تجمع قياس اصطناعي-000042",java.nio.charset.StandardCharsets.UTF_8)+"&match=EXACT&size=20",false);
        explain(10000,"arabic-alias","SELECT village_id FROM village_names WHERE qaryati_search_normalize(name)='تجمع قياس اصطناعي-000042'");
        captureSearchPlans();
        // Separate final phase: all 10,000 canonical Arabic names are Arabic.
        // Do not confuse English-only fixture timings with Arabic scan costs.
        jdbc.update("UPDATE villages SET name_ar='تجمع قياس اصطناعي-'||right(name_en,6) WHERE name_en LIKE 'Synthetic benchmark fixture-%'");
        jdbc.execute("ANALYZE villages");
        String arabic=java.net.URLEncoder.encode("تجمع قياس اصطناعي-000042",java.nio.charset.StandardCharsets.UTF_8);
        measure(10000,"search-arabic-canonical-exact","/api/v1/villages/search?name="+arabic+"&match=EXACT&size=20",false);
        measure(10000,"search-arabic-canonical-contains","/api/v1/villages/search?name="+arabic+"&size=20",false);
        measure(10000,"search-arabic-broad-page","/api/v1/villages/search?name="+java.net.URLEncoder.encode("تجمع قياس",java.nio.charset.StandardCharsets.UTF_8)+"&size=20&page=5",false);
        explain(10000,"arabic-canonical-exact","SELECT id FROM villages WHERE qaryati_search_normalize(name_ar)='تجمع قياس اصطناعي-000042'");
        explain(10000,"arabic-canonical-contains","SELECT id FROM villages WHERE qaryati_search_normalize(name_ar) LIKE '%تجمع قياس اصطناعي-000042%' ORDER BY name_ar,id LIMIT 20");
    }

    private void captureSearchPlans() throws Exception {
        // Capture real Hibernate SQL and bound values outside timed samples. Only
        // anonymous public search statements containing villages are retained.
        for(String mode:List.of("EXACT","CONTAINS")) {
            capturePlan(10000,"actual-api-"+mode.toLowerCase(Locale.ROOT),
                "/api/v1/villages/search?name=Synthetic%20benchmark%20fixture-000042&match="+mode+"&size=20");
        }
    }

    private void measureDiverseSearches() throws Exception {
        // Only the synthetic Arabic phase is changed. No development connection,
        // seed identity, applied migration or production index is modified.
        jdbc.update("""
            UPDATE villages SET
                governorate=CASE WHEN right(name_ar,6)::int % 10 < 6 THEN 'Nablus'
                    WHEN right(name_ar,6)::int % 10 < 8 THEN 'Bethlehem' ELSE NULL END,
                name_en=CASE WHEN right(name_ar,6)::int % 10=0 THEN NULL ELSE name_en END
            WHERE name_ar LIKE 'تجمع قياس اصطناعي-%'
            """);
        jdbc.update("""
            UPDATE locality_metadata m SET
                locality_type=CASE WHEN right(v.name_ar,6)::int % 4=0 THEN 'TOWN' ELSE 'VILLAGE' END,
                historical_status=CASE WHEN right(v.name_ar,6)::int % 5=0 THEN 'DEPOPULATED' ELSE 'CURRENT' END
            FROM villages v WHERE v.id=m.village_id AND v.name_ar LIKE 'تجمع قياس اصطناعي-%'
            """);
        jdbc.update("""
            INSERT INTO village_names(village_id,name,language_code,name_kind,source_id)
            SELECT id,'اسم قياس مشترك','ar',kind,? FROM villages
            CROSS JOIN (VALUES ('FORMER'),('TRANSLITERATION')) kinds(kind)
            WHERE name_ar LIKE 'تجمع قياس اصطناعي-%' AND substring(name_ar from '([0-9]{6})$')::int <= 100
            """,sourceId);
        jdbc.update("""
            DELETE FROM locality_metadata m USING villages v
            WHERE v.id=m.village_id AND v.name_ar LIKE 'تجمع قياس اصطناعي-%'
                AND substring(v.name_ar from '([0-9]{6})$')::int % 20=0
            """);
        jdbc.update("UPDATE villages SET name_ar='تجمع قياس متشابه' WHERE name_ar LIKE 'تجمع قياس اصطناعي-%' AND substring(name_ar from '([0-9]{6})$')::int % 100=0");
        jdbc.execute("ANALYZE villages");
        jdbc.execute("ANALYZE village_names");
        jdbc.execute("ANALYZE locality_metadata");
        String arabic=java.net.URLEncoder.encode("تجمع قياس اصطناعي-000042",java.nio.charset.StandardCharsets.UTF_8);
        String prefix=java.net.URLEncoder.encode("تجمع قياس اصطناعي-00004",java.nio.charset.StandardCharsets.UTF_8);
        String broad=java.net.URLEncoder.encode("تجمع قياس",java.nio.charset.StandardCharsets.UTF_8);
        String alias=java.net.URLEncoder.encode("اسم قياس مشترك",java.nio.charset.StandardCharsets.UTF_8);
        var workloads=new LinkedHashMap<String,String>();
        workloads.put("mixed-arabic-exact","name="+arabic+"&match=EXACT&size=20");
        workloads.put("mixed-arabic-prefix","name="+prefix+"&match=PREFIX&size=20");
        workloads.put("mixed-arabic-contains","name="+arabic+"&size=20");
        workloads.put("mixed-broad-page-count","name="+broad+"&size=20&page=5");
        workloads.put("mixed-filtered-prefix","name="+prefix+"&match=PREFIX&governorate=Nablus&localityType=VILLAGE&historicalStatus=CURRENT&size=20");
        workloads.put("mixed-alias-page-count","name="+alias+"&match=EXACT&size=20&page=1");
        workloads.put("mixed-empty","name=SyntheticAbsentName&match=EXACT&size=20");
        workloads.put("mixed-null-descending","name="+broad+"&sortBy=nameEn&direction=DESC&size=20&page=5");
        var expectedTotals=Map.of("mixed-arabic-exact",1L,"mixed-arabic-prefix",10L,
            "mixed-arabic-contains",1L,"mixed-broad-page-count",10000L,
            "mixed-filtered-prefix",3L,"mixed-alias-page-count",100L,
            "mixed-empty",0L,"mixed-null-descending",10000L);
        for (var workload:workloads.entrySet()) {
            String path="/api/v1/villages/search?"+workload.getValue();
            var response=http.send(HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(30)).GET().build(),HttpResponse.BodyHandlers.ofString());
            if (response.statusCode()!=200 || JsonMapper.builder().build().readTree(response.body()).get("totalElements").asLong()!=expectedTotals.get(workload.getKey()))
                throw new IllegalStateException("Unexpected fixture matches for "+workload.getKey());
            measure(10000,workload.getKey(),path,false);
            capturePlan(10000,"actual-api-"+workload.getKey(),path);
        }
        var fixture=new LinkedHashMap<String,Object>();
        fixture.put("operation","mixed-fixture-inventory");
        fixture.put("expectedAndVerifiedTotals",expectedTotals);
        fixture.put("localities",jdbc.queryForList("SELECT governorate,count(*) AS localities,count(name_en) AS english_names FROM villages WHERE name_ar LIKE 'تجمع قياس%' GROUP BY governorate ORDER BY governorate NULLS LAST"));
        fixture.put("aliases",jdbc.queryForObject("SELECT count(*) FROM village_names WHERE name LIKE 'Synthetic alias fixture-%' OR name LIKE 'تجمع قياس%' OR name='اسم قياس مشترك'",Long.class));
        fixture.put("classifications",jdbc.queryForList("SELECT m.locality_type,coalesce(m.historical_status,'UNKNOWN') AS historical_status,count(*) AS localities FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id WHERE v.name_ar LIKE 'تجمع قياس%' GROUP BY m.locality_type,m.historical_status ORDER BY m.locality_type,m.historical_status"));
        measurements.add(fixture);
    }

    private void capturePlan(int size,String operation,String path) throws Exception {
        SEARCH_SQL.clear();captureSearchSql=true;
        try {
            var response=http.send(HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(30)).GET().build(),HttpResponse.BodyHandlers.discarding());
            if(response.statusCode()!=200)throw new IllegalStateException("Search SQL capture failed");
        } finally {captureSearchSql=false;}
        if(SEARCH_SQL.isEmpty())throw new IllegalStateException("No actual search SQL was captured");
        int sequence=0;
        for(var trace:SEARCH_SQL) {
            var row=new LinkedHashMap<String,Object>();row.put("syntheticLocalities",size);row.put("operation",operation+"-"+(++sequence));
            row.put("requestPath",path);
            row.put("sql",trace.sql());row.put("bindings",trace.bindings());
            row.put("plan",jdbc.queryForList("EXPLAIN (ANALYZE, BUFFERS, FORMAT TEXT) "+trace.sql(),String.class,trace.bindings().toArray()));
            measurements.add(row);
        }
    }

    private void measure(int size,String operation,String path,boolean authenticated) throws Exception {
        long[] nanos=new long[SAMPLES],statements=new long[SAMPLES]; int bytes=0;
        for(int i=-WARMUPS;i<SAMPLES;i++) {
            var request=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(30)).GET();
            if(authenticated) request.header("Authorization","Bearer "+reviewerToken);
            long queries=SQL_STATEMENTS.get(),start=System.nanoTime();
            var response=http.send(request.build(),HttpResponse.BodyHandlers.ofByteArray());
            long elapsed=System.nanoTime()-start;
            if(response.statusCode()!=200) throw new IllegalStateException(operation+" returned "+response.statusCode());
            if(operation.equals("profile-history-page-5-of-20")) {
                var page=JsonMapper.builder().build().readTree(response.body());
                if(page.size()!=5) {
                    throw new IllegalStateException(operation+" returned an incorrect page length");
                }
            }
            bytes=response.body().length;
            if(i>=0) { nanos[i]=elapsed;statements[i]=SQL_STATEMENTS.get()-queries; }
        }
        record(size,operation,nanos,statements,bytes);
    }

    private void record(int size,String operation,long[] nanos,long[] statements,int bytes) {
        Arrays.sort(nanos);Arrays.sort(statements);
        var row=new LinkedHashMap<String,Object>(); row.put("syntheticLocalities",size); row.put("operation",operation);
        row.put("p50Ms",nanos[SAMPLES/2]/1_000_000.0); row.put("p95Ms",nanos[(int)Math.ceil(SAMPLES*.95)-1]/1_000_000.0);
        row.put("minMs",nanos[0]/1_000_000.0); row.put("maxMs",nanos[SAMPLES-1]/1_000_000.0); row.put("responseBytes",bytes);
        row.put("sqlStatementsMedian",statements[SAMPLES/2]);row.put("sqlStatementsMax",statements[SAMPLES-1]);
        measurements.add(row); System.out.println(row);
    }

    private void measureWrites(int size) throws Exception {
        long target=jdbc.queryForObject("INSERT INTO villages(name_ar,governorate) VALUES ('Synthetic benchmark contribution target','Synthetic') RETURNING id",Long.class);
        long[] submits=new long[SAMPLES],reviews=new long[SAMPLES],submitQueries=new long[SAMPLES],reviewQueries=new long[SAMPLES];
        int submitBytes=0,reviewBytes=0;
        var json=JsonMapper.builder().build();
        for(int i=0;i<WARMUPS+SAMPLES;i++) {
            String body=json.writeValueAsString(Map.of("changeType","ADD_FACT","villageId",target,
                    "fact",Map.of("category","POPULATION","populationCount",123+i,"referenceYear",1800+i,"observationType","CENSUS","notes","Synthetic benchmark only"),
                    "evidence",Map.of("title","Synthetic benchmark source","url","https://example.invalid/benchmark/contribution/"+size+"/"+i,"note","Synthetic benchmark fixture; no factual claim")));
            var submit=HttpRequest.newBuilder(URI.create(base+"/api/v1/edit-requests")).timeout(Duration.ofSeconds(30)).header("Authorization","Bearer "+editorToken).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
            long count=SQL_STATEMENTS.get(),start=System.nanoTime();
            var result=http.send(submit,HttpResponse.BodyHandlers.ofString());
            long submitTime=System.nanoTime()-start, submitCount=SQL_STATEMENTS.get()-count;
            if(result.statusCode()!=201) throw new IllegalStateException("Benchmark submission failed: "+result.statusCode()+" "+result.body());
            long id=json.readTree(result.body()).get("id").asLong();
            var review=HttpRequest.newBuilder(URI.create(base+"/api/v1/edit-requests/"+id+"/review")).timeout(Duration.ofSeconds(30)).header("Authorization","Bearer "+reviewerToken).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString("{\"decision\":\"APPROVED\",\"comment\":\"Synthetic benchmark evidence review\"}")).build();
            count=SQL_STATEMENTS.get();start=System.nanoTime();
            var decision=http.send(review,HttpResponse.BodyHandlers.ofString());
            long reviewTime=System.nanoTime()-start,reviewCount=SQL_STATEMENTS.get()-count;
            if(decision.statusCode()!=200) throw new IllegalStateException("Benchmark review failed: "+decision.statusCode()+" "+decision.body());
            if(i>=WARMUPS) { int index=i-WARMUPS;submits[index]=submitTime;reviews[index]=reviewTime;submitQueries[index]=submitCount;reviewQueries[index]=reviewCount; }
            submitBytes=result.body().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            reviewBytes=decision.body().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        }
        int published=jdbc.queryForObject("SELECT count(*) FROM contribution_publications WHERE village_id=?",Integer.class,target);
        if(published!=WARMUPS+SAMPLES) throw new IllegalStateException("Benchmark publication count mismatch");
        record(size,"submit-population-contribution",submits,submitQueries,submitBytes);
        record(size,"approve-population-contribution",reviews,reviewQueries,reviewBytes);
    }

    private void explain(int size,String operation,String sql) {
        List<String> plan=jdbc.queryForList("EXPLAIN (ANALYZE, BUFFERS, FORMAT TEXT) "+sql,String.class);
        var row=new LinkedHashMap<String,Object>();row.put("syntheticLocalities",size);row.put("operation",operation);row.put("sql",sql);row.put("plan",plan);measurements.add(row);
    }
}
