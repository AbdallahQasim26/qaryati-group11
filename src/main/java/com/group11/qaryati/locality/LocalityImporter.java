package com.group11.qaryati.locality;

import static com.group11.qaryati.locality.ImportDataset.*;

import java.net.URI;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Offline, append-only import. Never instantiated by normal application startup. */
public final class LocalityImporter {
    private static final Set<String> TYPES = Set.of("CITY","TOWN","VILLAGE","HAMLET","CAMP","OTHER");
    private static final Set<String> STATUSES = Set.of("CURRENT","HISTORICAL","DEPOPULATED","DESTROYED","UNKNOWN");
    private static final Set<String> POP_TYPES = Set.of("CENSUS","ESTIMATE","PROJECTION");
    private final JdbcTemplate jdbc;
    private final LocalDate today;
    private final org.springframework.transaction.PlatformTransactionManager transactions;
    private final JsonMapper mapper = JsonMapper.builder().enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    public LocalityImporter(JdbcTemplate jdbc, LocalDate today) {
        this(jdbc,today,new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource())));
    }
    public LocalityImporter(JdbcTemplate jdbc, LocalDate today, org.springframework.transaction.PlatformTransactionManager transactions) {
        this.jdbc=jdbc; this.today=today; this.transactions=transactions;
    }
    public static String normalize(String text) {
        if (text == null) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
            .replaceAll("[أإآٱ]", "ا").replace('ى','ي').replace('ة','ه')
            .replaceAll("[\\p{M}\\p{P}\\p{Z}\\sـ]", "");
    }
    public static String normalizeSearch(String text) {
        if(text==null) return "";
        return Normalizer.normalize(text,Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
            .replaceAll("[أإآٱ]","ا").replace('ى','ي').replace('ة','ه').replaceAll("[\\p{M}ـ]","");
    }
    public static String sha256(byte[] data) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    public ImportDataset parse(byte[] bytes) { return mapper.readValue(bytes, ImportDataset.class); }

    public ImportReport run(byte[] bytes, boolean apply, String approval) {
        return run(bytes, apply, approval, false);
    }

    public ImportReport previewCandidates(byte[] bytes) {
        return run(bytes, false, null, true);
    }

    private ImportReport run(byte[] bytes, boolean apply, String approval, boolean candidates) {
        String hash = sha256(bytes);
        if (apply && !hash.equals(approval)) throw new IllegalArgumentException("Apply requires the reviewed dataset SHA-256");
        ImportDataset data = parse(bytes);
        runSources.clear();
        if (data.schemaVersion()!=1 || data.sources()==null || data.localities()==null
                || data.localities().isEmpty() || data.localities().size()>10000 || data.sources().size()>20000) {
            throw new IllegalArgumentException("Invalid dataset envelope or unsupported schemaVersion");
        }
        var tx = new TransactionTemplate(transactions);
        tx.setReadOnly(!apply);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_SERIALIZABLE);
        return tx.execute(_ -> {
            boolean schemaReady = Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT to_regclass('locality_metadata') IS NOT NULL", Boolean.class));
            if (apply && !schemaReady) throw new IllegalStateException("Apply V9 explicitly before import");
            boolean coverageReady = Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT to_regprocedure('qaryati_geographic_region(text,text,bigint)') IS NOT NULL", Boolean.class));
            boolean photosReady = Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT to_regclass('village_photos') IS NOT NULL", Boolean.class));
            if (apply) {
                jdbc.execute("SELECT pg_advisory_xact_lock(71511009)");
                jdbc.execute("LOCK TABLE villages, locality_metadata, locality_external_ids, sources, source_metadata, village_names, village_population, village_history_events, village_sources, village_location_sources IN SHARE ROW EXCLUSIVE MODE");
                if (photosReady) jdbc.execute("LOCK TABLE village_photos IN SHARE ROW EXCLUSIVE MODE");
                jdbc.execute("LOCK TABLE village_landmarks, village_agriculture, village_facilities IN SHARE ROW EXCLUSIVE MODE");
            }
            Map<String, SourceInput> sources = new LinkedHashMap<>();
            List<String> sourceErrors = new ArrayList<>();
            for (SourceInput source : data.sources()) {
                if (source==null || blank(source.key()) || sources.putIfAbsent(source.key(), source)!=null) {
                    sourceErrors.add("Duplicate/missing source key"); continue;
                }
                if (!httpUrl(source.url()) || !bounded(source.title(),250) || !bounded(source.publisher(),180)
                        || !bounded(source.license(),100) || !date(source.retrievedOn())) sourceErrors.add("Invalid source: "+source.key());
            }
            if (data.sources().stream().filter(Objects::nonNull).map(source -> source.url()).distinct().count()!=data.sources().size())
                sourceErrors.add("Duplicate source URL");
            Map<String,Long> externalFrequency = data.localities().stream().filter(Objects::nonNull)
                    .flatMap(r -> list(r.externalIds()).stream()).filter(Objects::nonNull)
                    .collect(Collectors.groupingBy(e -> e.provider()+":"+e.value(), Collectors.counting()));
            Map<String,Long> nameFrequency = data.localities().stream().filter(Objects::nonNull)
                    .collect(Collectors.groupingBy(r -> normalize(r.nameAr())+"|"+region(r), Collectors.counting()));
            Map<String,Long> keyFrequency = data.localities().stream().filter(Objects::nonNull)
                    .collect(Collectors.groupingBy(r -> Objects.toString(r.key(),""), Collectors.counting()));
            var plans = new ArrayList<Plan>();
            var targetIds = new HashSet<Long>();
            var assets = new HashSet<String>();
            var originals = new HashSet<String>();
            for (LocalityInput row : data.localities()) {
                var errors = validate(row,sources,candidates);
                errors.addAll(sourceErrors);
                if (row!=null) {
                    if (!list(row.photos()).isEmpty() && !photosReady)
                        errors.add("Photo records require Flyway V22");
                    Set<Integer> positions = new HashSet<>();
                    for (var photo : list(row.photos())) {
                        if (photo == null) { errors.add("Null photograph"); continue; }
                        ref(photo.source(), sources, errors);
                        var source = sources.get(photo.source());
                        if (!photo.valid(source == null ? null : source.url(), today)) errors.add("Invalid photograph metadata");
                        if (!assets.add(photo.assetKey()) || !originals.add(photo.originalUrl()) || !positions.add(photo.displayOrder()))
                            errors.add("Repeated photograph or display order");
                    }
                    Set<String> facts = new HashSet<>();
                    for (var fact : list(row.facts())) {
                        if (fact == null || !fact.valid()) { errors.add("Invalid sourced profile fact"); continue; }
                        ref(fact.source(), sources, errors);
                        if (!facts.add(fact.key())) errors.add("Repeated sourced profile fact");
                    }
                    if (apply && !coverageReady && (row.geographicRegion()!=null || "CAMP".equals(row.localityType())))
                        errors.add("This record requires Flyway V21");
                    if (coverageReady && row.geographicRegion()!=null && row.governorate()!=null) {
                        String inferred = jdbc.queryForObject("SELECT qaryati_geographic_region(?,NULL,NULL)", String.class, row.governorate());
                        if (inferred!=null && !inferred.equals(row.geographicRegion()))
                            errors.add("Geographic region conflicts with the governorate");
                    }
                    if (keyFrequency.get(Objects.toString(row.key(),""))>1) errors.add("Duplicate record key");
                    for (var e : list(row.externalIds())) if (e!=null && externalFrequency.get(e.provider()+":"+e.value())>1)
                        errors.add("Duplicate external ID in batch: "+e.provider()+":"+e.value());
                    if (nameFrequency.get(normalize(row.nameAr())+"|"+region(row))>1) errors.add("Duplicate normalized identity in batch");
                }
                Plan plan = errors.isEmpty() ? plan(row,schemaReady,coverageReady) : new Plan(row,null,"INVALID",new ArrayList<>(),errors);
                if (plan.id!=null && !targetIds.add(plan.id)) { plan.action="REVIEW"; plan.issues.add("Multiple input rows target the same locality"); }
                plans.add(plan);
            }
            ImportReport preview = report(hash,false,schemaReady,plans);
            if (apply && !preview.ready()) throw new IllegalArgumentException("Import refused: resolve validation errors/manual review in dry-run report");
            if (apply) {
                for (Plan plan : plans) if (!plan.action.equals("SKIP")) write(plan,sources);
                ImportReport result=report(hash,true,true,plans);
                jdbc.update("INSERT INTO locality_import_runs(dataset_sha256,report) VALUES (?,?::jsonb)",hash,mapper.writeValueAsString(result));
                return result;
            }
            return preview;
        });
    }

    private ArrayList<String> validate(LocalityInput r, Map<String,SourceInput> sources, boolean candidates) {
        var errors=new ArrayList<String>();
        if (r==null) { errors.add("Null locality"); return errors; }
        if (!bounded(r.key(),120) || !bounded(r.nameAr(),150) || !r.nameAr().matches(".*[\\p{IsArabic}].*")) errors.add("Arabic name and record key required");
        if (r.nameEn()!=null && !bounded(r.nameEn(),150)) errors.add("Invalid English name");
        if (r.governorate()!=null && !bounded(r.governorate(),100)) errors.add("Invalid governorate");
        if (r.historicalDistrict()!=null && !bounded(r.historicalDistrict(),100)) errors.add("Invalid historical district");
        if (r.locationDescription()!=null && !bounded(r.locationDescription(),1000))
            errors.add("Invalid foundational locality description");
        if (r.geographicRegion()!=null && !GeographicRegion.supported(r.geographicRegion())) errors.add("Invalid geographic region");
        if (r.localityType()!=null && !TYPES.contains(r.localityType())) errors.add("Invalid locality type");
        if (!STATUSES.contains(Objects.toString(r.historicalStatus(),""))) errors.add("Invalid historical status");
        if (candidates ? r.verifiedOn()!=null : !date(r.verifiedOn()))
            errors.add(candidates ? "Candidate must have no verification date" : "Invalid verification date");
        ref(r.identitySource(),sources,errors);
        if (r.geographicRegion()!=null || r.localityType()!=null || !"UNKNOWN".equals(r.historicalStatus())) ref(r.classificationSource(),sources,errors);
        if ("CURRENT".equals(r.historicalStatus()) && blank(r.governorate())
                && !"PALESTINE_1948".equals(r.geographicRegion())) errors.add("Current locality requires a sourced governorate");
        if (Set.of("HISTORICAL","DEPOPULATED","DESTROYED").contains(Objects.toString(r.historicalStatus(),"")) && blank(r.historicalDistrict())) errors.add("Historical locality requires historical district");
        if (list(r.externalIds()).isEmpty()) errors.add("At least one stable external ID required");
        Set<String> providers = new HashSet<>();
        for (var e : list(r.externalIds())) {
            if (e==null) { errors.add("Null external ID"); continue; }
            boolean valid = switch (Objects.toString(e.provider(),"")) {
                case "WIKIDATA" -> e.value()!=null && e.value().matches("Q[1-9][0-9]*");
                case "PCBS" -> e.value()!=null && e.value().matches("(?:[0-9]{5,6}|[0-9]{8})");
                case "OSM_NODE","OSM_WAY","OSM_RELATION","PALQUEST" -> e.value()!=null && e.value().matches("[1-9][0-9]*");
                default -> false;
            };
            if (!valid || !providers.add(e.provider())) errors.add("Invalid/repeated external provider or ID");
            ref(e.source(),sources,errors);
        }
        for (var a:list(r.aliases())) {
            if (a==null || !bounded(a.name(),180) || !Set.of("ar","en").contains(Objects.toString(a.language(),""))) errors.add("Invalid alias");
            else ref(a.source(),sources,errors);
        }
        var c=r.coordinates();
        if (c!=null) {
            if (c.latitude()==null || c.longitude()==null || c.latitude().abs().doubleValue()>90
                    || c.longitude().abs().doubleValue()>180 || c.latitude().scale()>6 || c.longitude().scale()>6) errors.add("Invalid coordinates (paired, <=6 decimals)");
            if (!Set.of("CURRENT","HISTORICAL").contains(Objects.toString(c.kind(),"")) || c.verified()==candidates)
                errors.add(candidates ? "Candidate coordinates require an explicit kind and must remain unverified"
                        : "Only verified coordinates with an explicit location kind may be imported");
            if (("CURRENT".equals(r.historicalStatus()) && !"CURRENT".equals(c.kind()))
                    || (Set.of("HISTORICAL","DEPOPULATED","DESTROYED").contains(Objects.toString(r.historicalStatus(),"")) && !"HISTORICAL".equals(c.kind()))) errors.add("Coordinate kind conflicts with historical status");
            ref(c.source(),sources,errors);
        }
        Set<String> observations=new HashSet<>();
        Map<Integer,Long> yearlyValues=new HashMap<>();
        for (var p:list(r.population())) {
            if (p==null) { errors.add("Null population observation"); continue; }
            if (p.count()==null || p.count()<0 || p.year()==null || p.year()<1800 || p.year()>today.getYear() || !POP_TYPES.contains(Objects.toString(p.type(),""))) errors.add("Population requires value, reference year and census/estimate/projection type");
            if (!observations.add(p.year()+":"+p.source())) errors.add("Repeated population source/year");
            if(p.year()!=null && p.count()!=null) {
                Long prior=yearlyValues.putIfAbsent(p.year(),p.count());
                if(prior!=null && !prior.equals(p.count())) errors.add("Conflicting input population values for one year; manual scope review required");
            }
            ref(p.source(),sources,errors);
        }
        Set<String> events=new HashSet<>();
        for (var h:list(r.history())) {
            if (h==null || !bounded(h.title(),220) || blank(h.description()) || h.description().length()>1000
                    || (h.year()!=null && h.year()>today.getYear())) errors.add("Invalid concise historical event");
            else { ref(h.source(),sources,errors); if (!events.add(h.year()+":"+h.title())) errors.add("Repeated historical event"); }
        }
        return errors;
    }

    private Plan plan(LocalityInput r, boolean schema, boolean coverageSchema) {
        var issues=new ArrayList<String>(); var changes=new ArrayList<String>();
        Set<Long> ids=new LinkedHashSet<>();
        if (schema) for (var e:list(r.externalIds())) ids.addAll(jdbc.queryForList(
                "SELECT village_id FROM locality_external_ids WHERE provider=? AND external_id=?",Long.class,e.provider(),e.value()));
        boolean externalMatch=!ids.isEmpty();
        // Indexed candidate lookup; no whole-database load, and no fuzzy auto-merging.
        String n=schema ? "qaryati_normalize(%s)" : "regexp_replace(translate(lower(coalesce(%s,'')), 'أإآٱىة', 'اااايه'), '[[:space:][:punct:]ـًٌٍَُِّْٰ]+', '', 'g')";
        Set<String> names=new LinkedHashSet<>(List.of(normalize(r.nameAr()),normalize(r.nameEn())));
        for (var a:list(r.aliases())) names.add(normalize(a.name())); names.remove("");
        Set<Long> candidates=new LinkedHashSet<>();
        for (String name:names) candidates.addAll(jdbc.queryForList("SELECT id FROM villages WHERE "+n.formatted("name_ar")+"=? OR "+n.formatted("name_en")+"=? UNION SELECT village_id FROM village_names WHERE "+n.formatted("name")+"=?",Long.class,name,name,name));
        if (ids.size()>1) issues.add("External IDs point to different localities");
        if (!externalMatch) for (Long id:candidates) {
            var v=jdbc.queryForMap("SELECT * FROM villages WHERE id=?",id);
            boolean sameRegion=normalize((String)v.get("governorate")).equals(normalize(r.governorate()));
            if (r.geographicRegion()!=null) {
                String existingRegion = coverageSchema ? jdbc.queryForObject("""
                        SELECT qaryati_geographic_region(v.governorate,m.geographic_region,v.id)
                        FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id WHERE v.id=?
                        """,String.class,id) : null;
                if (existingRegion==null || existingRegion.equals(r.geographicRegion()))
                    issues.add("Same-name identity requires a corroborated external ID or documented separation: "+id);
                continue;
            }
            if (r.governorate()==null) sameRegion=schema && Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM locality_metadata WHERE village_id=? AND qaryati_normalize(historical_district)=?)",Boolean.class,id,normalize(r.historicalDistrict())));
            if (!sameRegion) continue;
            boolean bilingual=names.contains(normalize((String)v.get("name_ar"))) && !normalize((String)v.get("name_en")).isEmpty() && names.contains(normalize((String)v.get("name_en")));
            if (bilingual) ids.add(id); else issues.add("Name/region candidate needs manual identity review: "+id);
        }
        if (ids.size()>1) issues.add("Multiple qualified candidates");
        Long id=ids.size()==1 ? ids.iterator().next() : null;
        if (id!=null) {
            var v=jdbc.queryForMap("SELECT * FROM villages WHERE id=?",id);
            if (!normalize((String)v.get("governorate")).equals(normalize(r.governorate()))) issues.add("Governorate conflicts with existing identity");
            if (externalMatch && !candidates.contains(id)) issues.add("External ID and names disagree; manual review required");
            if (candidates.stream().anyMatch(c -> !c.equals(id)) && externalMatch) {
                // Same names elsewhere are legitimate; only flag competing names in the same region.
                for (Long other:candidates) if (!other.equals(id) && Objects.equals(r.governorate(),jdbc.queryForObject("SELECT governorate FROM villages WHERE id=?",String.class,other))) issues.add("Competing same-region identity: "+other);
            }
            if (schema) {
                var ms=jdbc.queryForList("SELECT * FROM locality_metadata WHERE village_id=?",id);
                if (ms.isEmpty()) changes.add("metadata");
                else {
                    var m=ms.getFirst();
                    if (!Objects.equals(m.get("locality_type"),r.localityType()) || !Objects.equals(m.get("historical_status"),r.historicalStatus()) || !Objects.equals(m.get("historical_district"),r.historicalDistrict())) issues.add("Existing classification differs; explicit correction review required");
                    if (r.geographicRegion()!=null && !Objects.equals(m.get("geographic_region"),r.geographicRegion())) {
                        if (m.get("geographic_region")==null && externalMatch
                                && !Boolean.TRUE.equals(jdbc.queryForObject("""
                                        SELECT EXISTS(SELECT 1 FROM edit_requests WHERE village_id=? AND status='PENDING')
                                        """,Boolean.class,id))) changes.add("geographic-region");
                        else issues.add("Existing geographic region differs; explicit correction review required");
                    }
                }
                for (var e:list(r.externalIds())) {
                    var existing=jdbc.queryForList("SELECT external_id FROM locality_external_ids WHERE village_id=? AND provider=?",String.class,id,e.provider());
                    if (existing.isEmpty()) changes.add("external:"+e.provider());
                    else if (!existing.getFirst().equals(e.value())) issues.add("Conflicting external ID for "+e.provider());
                }
            } else { changes.add("metadata"); for (var e:list(r.externalIds())) changes.add("external:"+e.provider()); }
            if (r.coordinates()!=null) {
                if (v.get("latitude")==null && v.get("longitude")==null) changes.add("coordinates");
                else if (!decimalEqual(v.get("latitude"),r.coordinates().latitude()) || !decimalEqual(v.get("longitude"),r.coordinates().longitude())) issues.add("Coordinates disagree with stored location; existing location preserved");
                else if (jdbc.queryForObject("SELECT count(*) FROM village_location_sources WHERE village_id=?",Integer.class,id)==0) issues.add("Existing unsourced coordinates require separate verification");
                if (changes.contains("coordinates") && jdbc.queryForObject("SELECT count(*) FROM edit_requests WHERE village_id=? AND status='PENDING'",Integer.class,id)>0) issues.add("Pending edit proposal: coordinate changes require separate review");
            }
            for (var p:list(r.population())) {
                if(jdbc.queryForList("SELECT DISTINCT population_count FROM village_population WHERE village_id=? AND reference_year=?",Long.class,id,p.year())
                        .stream().anyMatch(count->!count.equals(p.count()))) issues.add("Population sources disagree in "+p.year()+"; manual scope review required");
                var rows=jdbc.queryForList("SELECT p.population_count"+(schema?", p.observation_type":"")+" FROM village_population p JOIN sources s ON s.id=p.source_id WHERE p.village_id=? AND p.reference_year=? AND s.url=?",id,p.year(),sourceUrl(p.source()));
                if (rows.isEmpty()) changes.add("population:"+p.year()+":"+p.source());
                else if (((Number)rows.getFirst().get("population_count")).longValue()!=p.count() || (schema && !Objects.equals(rows.getFirst().get("observation_type"),p.type()))) issues.add("Conflicting population source/year");
            }
            for (var h:list(r.history())) if (jdbc.queryForObject("SELECT count(*) FROM village_history_events h JOIN sources s ON s.id=h.source_id WHERE village_id=? AND event_year IS NOT DISTINCT FROM ? AND h.title=? AND h.description=? AND s.url=?",Integer.class,id,h.year(),h.title(),h.description(),sourceUrl(h.source()))==0) changes.add("history:"+h.title());
            for (var photo : list(r.photos())) planPhoto(id, photo, changes, issues);
            for (var fact : list(r.facts())) {
                switch (fact.plan(jdbc, id, sourceUrl(fact.source()))) {
                    case ADD -> changes.add("fact:" + fact.key());
                    case CONFLICT -> issues.add("Existing sourced fact requires separate review: " + fact.name());
                    case MATCH -> { }
                }
            }
            for (var a:allNames(r)) if (jdbc.queryForObject("SELECT count(*) FROM village_names WHERE village_id=? AND name=? AND language_code=?",Integer.class,id,a.name(),a.language())==0) changes.add("name:"+a.name());
            for (String key:usedSources(r)) if (jdbc.queryForObject("SELECT count(*) FROM village_sources vs JOIN sources s ON s.id=vs.source_id WHERE vs.village_id=? AND s.url=?",Integer.class,id,sourceUrl(key))==0) changes.add("reference:"+key);
        } else if (issues.isEmpty()) {
            changes.add("locality"); changes.add("metadata");
            if(r.locationDescription()!=null) changes.add("location-description");
            for(var e:list(r.externalIds())) changes.add("external:"+e.provider());
            for(var a:allNames(r)) changes.add("name:"+a.name());
            if(r.coordinates()!=null) changes.add("coordinates");
            for(var p:list(r.population())) changes.add("population:"+p.year()+":"+p.source());
            for(var h:list(r.history())) changes.add("history:"+h.title());
            for (var photo : list(r.photos())) planPhoto(null, photo, changes, issues);
            for (var fact : list(r.facts())) changes.add("fact:" + fact.key());
            for(String key:usedSources(r)) changes.add("reference:"+key);
        }
        return new Plan(r,id,!issues.isEmpty()?"REVIEW":id==null?"NEW":changes.isEmpty()?"SKIP":"UPDATE",changes,issues);
    }
    // Input is scoped to one run; the source map is assigned during planning by validate/ref.
    private final Map<String,SourceInput> runSources = new HashMap<>();
    private void planPhoto(Long id, ReviewedPhoto photo, List<String> changes, List<String> issues) {
        var existing = jdbc.queryForList("""
                SELECT p.*, s.url AS source_url FROM village_photos p JOIN sources s ON s.id=p.source_id
                WHERE p.asset_key=? OR p.original_url=? OR (p.village_id=? AND p.display_order=?)
                """, photo.assetKey(), photo.originalUrl(), id, photo.displayOrder());
        if (existing.isEmpty()) changes.add("photo:" + photo.assetKey());
        else if (existing.size() != 1 || !Objects.equals(id, existing.getFirst().get("village_id"))
                || !Objects.equals(sourceUrl(photo.source()), existing.getFirst().get("source_url"))
                || !photo.equals(readPhoto(existing.getFirst(), photo.source()))) issues.add("Photograph or position conflicts with an existing entry");
    }

    private static ReviewedPhoto readPhoto(Map<String, Object> row, String source) {
        return new ReviewedPhoto((String)row.get("asset_key"), (String)row.get("title"), (String)row.get("author"),
                (String)row.get("original_url"), (String)row.get("license_url"), (String)row.get("license"),
                (String)row.get("alt_text"), (String)row.get("caption"), (String)row.get("taken_when"),
                (String)row.get("photo_kind"), (Integer)row.get("display_order"), source);
    }
    private String sourceUrl(String key) { return runSources.get(key).url(); }
    private void ref(String key,Map<String,SourceInput> sources,List<String> errors) {
        if (key==null || !sources.containsKey(key)) errors.add("Unknown source reference: "+key);
        else runSources.put(key,sources.get(key));
    }

    private void write(Plan plan,Map<String,SourceInput> sources) {
        LocalityInput r=plan.row;
        Map<String,Long> sourceIds=new HashMap<>();
        for (String key:usedSources(r)) {
            SourceInput s=sources.get(key);
            jdbc.update("INSERT INTO sources(title,publisher,url) VALUES (?,?,?) ON CONFLICT(url) DO NOTHING",s.title(),s.publisher(),s.url());
            long sid=jdbc.queryForObject("SELECT id FROM sources WHERE url=?",Long.class,s.url()); sourceIds.put(key,sid);
            jdbc.update("INSERT INTO source_metadata(source_id,retrieved_on,license) VALUES (?,?::date,?) ON CONFLICT DO NOTHING",sid,s.retrievedOn(),s.license());
        }
        long id=plan.id!=null?plan.id:jdbc.queryForObject(
                "INSERT INTO villages(name_ar,name_en,governorate,location_description) VALUES (?,?,?,?) RETURNING id",
                Long.class,r.nameAr().trim(),r.nameEn(),r.governorate(),r.locationDescription());
        jdbc.update("INSERT INTO locality_metadata(village_id,locality_type,historical_status,historical_district,verified_on,identity_source_id,classification_source_id) VALUES (?,?,?,?,?::date,?,?) ON CONFLICT DO NOTHING",id,r.localityType(),r.historicalStatus(),r.historicalDistrict(),r.verifiedOn(),sourceIds.get(r.identitySource()),sourceIds.get(r.classificationSource()));
        if (r.geographicRegion()!=null)
            jdbc.update("UPDATE locality_metadata SET geographic_region=? WHERE village_id=? AND geographic_region IS NULL", r.geographicRegion(), id);
        for(var e:list(r.externalIds())) jdbc.update("INSERT INTO locality_external_ids(village_id,provider,external_id,source_id) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",id,e.provider(),e.value(),sourceIds.get(e.source()));
        for(var a:allNames(r)) jdbc.update("INSERT INTO village_names(village_id,name,language_code,name_kind,source_id) SELECT ?,?,?,'ALTERNATIVE',? WHERE NOT EXISTS (SELECT 1 FROM village_names WHERE village_id=? AND name=? AND language_code=?)",id,a.name(),a.language(),sourceIds.get(a.source()),id,a.name(),a.language());
        if(plan.changes.contains("coordinates")) {
            var c=r.coordinates(); jdbc.update("UPDATE villages SET latitude=?,longitude=? WHERE id=? AND latitude IS NULL AND longitude IS NULL",c.latitude(),c.longitude(),id);
            jdbc.update("INSERT INTO village_location_sources(village_id,latitude,longitude,source_id,retrieved_on,verification_note,verified,location_kind) VALUES (?,?,?,?,?::date,?,true,?)",id,c.latitude(),c.longitude(),sourceIds.get(c.source()),sources.get(c.source()).retrievedOn(),c.note(),c.kind());
        }
        for(var p:list(r.population())) jdbc.update("INSERT INTO village_population(village_id,population_count,reference_year,source_id,notes,observation_type) VALUES (?,?,?,?,?,?) ON CONFLICT DO NOTHING",id,p.count(),p.year(),sourceIds.get(p.source()),p.notes(),p.type());
        for(var h:list(r.history())) jdbc.update("INSERT INTO village_history_events(village_id,event_year,title,description,source_id) SELECT ?,?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM village_history_events WHERE village_id=? AND event_year IS NOT DISTINCT FROM ? AND title=? AND description=? AND source_id=?)",id,h.year(),h.title(),h.description(),sourceIds.get(h.source()),id,h.year(),h.title(),h.description(),sourceIds.get(h.source()));
        for (var photo : list(r.photos())) if (plan.changes.contains("photo:" + photo.assetKey())) {
            jdbc.update("""
                    INSERT INTO village_photos(village_id,source_id,asset_key,title,author,original_url,license_url,
                    license,alt_text,caption,taken_when,photo_kind,display_order,verified_on)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?::date)
                    """, id,sourceIds.get(photo.source()),photo.assetKey(),photo.title(),photo.author(),photo.originalUrl(),
                    photo.licenseUrl(),photo.license(),photo.altText(),photo.caption(),photo.takenWhen(),
                    photo.photoKind(),photo.displayOrder(),r.verifiedOn());
        }
        for (var fact : list(r.facts())) if (plan.changes.contains("fact:" + fact.key()))
            fact.insert(jdbc, id, sourceIds.get(fact.source()));
        for(String key:usedSources(r)) {
            String context = r.geographicRegion()!=null && key.equals(r.classificationSource())
                    ? "Geographic region "+r.geographicRegion()+". " : "";
            jdbc.update("INSERT INTO village_sources(village_id,source_id,reference_note) VALUES (?,?,?) ON CONFLICT DO NOTHING",
                    id,sourceIds.get(key),context+"Import "+r.key()+"; retrieved "+sources.get(key).retrievedOn()+"; "+sources.get(key).license());
        }
    }

    private static ImportReport report(String hash,boolean applied,boolean schema,List<Plan> plans) {
        Function<String,Integer> count=a -> (int)plans.stream().filter(p->p.action.equals(a)).count();
        var valid=plans.stream().filter(p->!Set.of("INVALID","REVIEW").contains(p.action)).toList();
        Function<String,Integer> facts=prefix -> (int)valid.stream().flatMap(p->p.changes.stream()).filter(c->c.startsWith(prefix)).count();
        return new ImportReport(hash,applied,schema,plans.size(),count.apply("NEW"), (int)plans.stream().filter(p->p.id!=null).count(),count.apply("UPDATE"),count.apply("SKIP"),count.apply("REVIEW"),count.apply("INVALID"),facts.apply("population:"),facts.apply("coordinates"),facts.apply("reference:"),
            valid.stream().collect(Collectors.groupingBy(p->Objects.toString(p.row.localityType(),"UNKNOWN"),TreeMap::new,Collectors.counting())),
            valid.stream().collect(Collectors.groupingBy(p->p.row.historicalStatus(),TreeMap::new,Collectors.counting())),
            plans.stream().map(p->new ImportReport.Row(p.row==null?null:p.row.key(),p.row==null?null:p.row.nameAr(),p.action,p.id,List.copyOf(p.changes),List.copyOf(p.issues))).toList());
    }
    private boolean date(String value) { try { return value!=null && !LocalDate.parse(value).isAfter(today); } catch(Exception e) { return false; } }
    private static boolean httpUrl(String value) { try { URI u=URI.create(value); return Set.of("http","https").contains(u.getScheme()) && u.getHost()!=null && u.getUserInfo()==null && u.getFragment()==null; } catch(Exception e) { return false; } }
    private static boolean blank(String s) { return s==null || s.isBlank(); }
    private static boolean bounded(String s,int n) { return !blank(s) && s.length()<=n && s.codePoints().noneMatch(c->Character.isISOControl(c)); }
    private static boolean decimalEqual(Object value,java.math.BigDecimal other) { return value instanceof java.math.BigDecimal d && d.compareTo(other)==0; }
    private static <T> List<T> list(List<T> list) { return list==null ? List.of() : list; }
    private static String region(LocalityInput r) { return normalize(Objects.toString(r.governorate(),""))+"|"+normalize(Objects.toString(r.historicalDistrict(),"")); }
    private static List<Alias> allNames(LocalityInput r) {
        var names=new ArrayList<>(list(r.aliases())); names.add(new Alias(r.nameAr(),"ar",r.identitySource()));
        if(!blank(r.nameEn())) names.add(new Alias(r.nameEn(),"en",r.identitySource())); return names;
    }
    private static Set<String> usedSources(LocalityInput r) {
        var keys=new LinkedHashSet<String>(); keys.add(r.identitySource()); if(r.classificationSource()!=null) keys.add(r.classificationSource());
        for(var e:list(r.externalIds())) keys.add(e.source()); for(var a:list(r.aliases())) keys.add(a.source());
        if(r.coordinates()!=null) keys.add(r.coordinates().source()); for(var p:list(r.population())) keys.add(p.source()); for(var h:list(r.history())) keys.add(h.source());
        for (var photo : list(r.photos())) keys.add(photo.source());
        for (var fact : list(r.facts())) keys.add(fact.source());
        return keys;
    }
    private static class Plan {
        final LocalityInput row; final Long id; String action; final List<String> changes,issues;
        Plan(LocalityInput row,Long id,String action,List<String> changes,List<String> issues) { this.row=row;this.id=id;this.action=action;this.changes=changes;this.issues=issues; }
    }
}
