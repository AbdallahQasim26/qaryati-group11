package com.group11.qaryati.locality;

import java.nio.charset.StandardCharsets;
import java.sql.Array;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit offline extension of the locality tools, never a bean/startup hook or HTTP route. */
public final class SharedDataService {
    private final JdbcTemplate jdbc;
    private final SharedDataCodec codec=new SharedDataCodec();
    private record Local(SharedTables.Table table,String localKey,String key,List<String> known,Map<String,Object> raw,boolean deleted) { }
    private record Plan(SharedDataset.Row row,Local local,String action,String reason) { }
    public SharedDataService(JdbcTemplate jdbc){this.jdbc=jdbc;}

    public byte[] exportData(SharedDataset previous) {
        return transaction(false,()->{
            requireSchema();
            List<SharedTables.Table> available = availableTables();
            locks(false, available);
            Map<String,List<Local>> tables=load(available);
            Map<String,String> portable=new HashMap<>();List<SharedDataset.Row> rows=new ArrayList<>();
            Map<String,Local> owners=new HashMap<>();
            for(var table:available)for(var local:tables.get(table.name())){
                var values=project(local,portable);
                String key=local.known().isEmpty()?initialKey(local,values,tables):local.key();
                if(owners.putIfAbsent(key,local)!=null)throw SharedDataCodec.bad("Ambiguous identical public rows; resolve their identity before export");
                portable.put(table.name()+"|"+local.localKey(),key);
                String hash=codec.hash(values);
                rows.add(new SharedDataset.Row(key,table.name(),values,local.known().stream().filter(h->!h.equals(hash)).sorted().toList()));
            }
            var dataset=new SharedDataset(3,"qaryati-public",rows);codec.validate(dataset);
            Map<String,SharedDataset.Row> exported=new HashMap<>();rows.forEach(row->exported.put(row.key(),row));
            if(previous!=null)for(var old:previous.records()){
                var now=exported.get(old.key());
                if(now==null)throw SharedDataCodec.bad("Shared file contains absent/local-deleted data; import after Git Pull before exporting");
                String oldHash=codec.hash(codec.values(SharedTables.get(old.entity()),old.values()));
                String newHash=codec.hash(now.values());
                if(!oldHash.equals(newHash)&&!owners.get(now.key()).known().contains(oldHash))throw SharedDataCodec.bad("Shared file and local data diverge; import preview required before export");
            }
            byte[] bytes=codec.encode(dataset);
            if(bytes.length>SharedDataCodec.MAX_BYTES)throw SharedDataCodec.bad("Shared export exceeds 50 MB; no file was written");
            for(var row:rows){var local=owners.get(row.key());checkpoint(local.table(),local.localKey(),row.key(),history(row));}
            audit("EXPORT",LocalityImporter.sha256(bytes),new SharedDataset.Report(LocalityImporter.sha256(bytes),false,true,List.of()));
            return bytes;
        });
    }

    public SharedDataset.Report importData(byte[] bytes,boolean apply,String approval) {
        return importData(bytes,apply,approval,false);
    }

    public SharedDataset.Report importPhotos(byte[] bytes,boolean apply,String approval) {
        return importData(bytes,apply,approval,true);
    }

    private SharedDataset.Report importData(byte[] bytes,boolean apply,String approval,boolean photoOnly) {
        SharedDataset dataset=codec.parse(bytes);String checksum=LocalityImporter.sha256(bytes);
        if(photoOnly) requirePhotoDelta(dataset);
        if(apply&&!checksum.equals(approval))throw SharedDataCodec.bad("Apply requires the reviewed dataset SHA-256");
        return transaction(!apply,()->{
            requireSchema();
            List<SharedTables.Table> available = availableTables();
            if (dataset.records().stream().anyMatch(row -> row.entity().equals("village_photos"))
                    && available.stream().noneMatch(table -> table.name().equals("village_photos")))
                throw new IllegalStateException("Flyway V22 is required for photographs");
            if(apply)locks(true, available);
            Map<String,List<Local>> tables=load(available);Map<String,Local> byKey=new HashMap<>(),byNative=new HashMap<>();Map<String,String> nativeKeys=new HashMap<>();
            tables.forEach((kind,rows)->rows.forEach(local->{byNative.put(kind+"|"+local.localKey(),local);if(Set.of("sources","villages").contains(kind))nativeKeys.put(kind+"|"+local.localKey(),local.key());}));
            // Keep deletion tombstones: an old file must not silently restore a local deletion.
            jdbc.query("SELECT entity_type,local_key,share_id::text,known_hashes,deleted FROM shared_data_keys",rs->{
                String kind=rs.getString(1),localKey=rs.getString(2);var table=SharedTables.get(kind);
                Local existing=byNative.get(kind+"|"+localKey);
                byKey.put(rs.getString(3),existing!=null?existing:new Local(table,localKey,rs.getString(3),hashes(rs.getArray(4)),Map.of(),true));
            });
            List<SharedDataset.Row> ordered=ordered(dataset);Map<String,Local> resolved=new HashMap<>();List<Plan> plans=new ArrayList<>();Set<String> used=new HashSet<>();
            for(var row:ordered){
                var table=SharedTables.get(row.entity());Local local=byKey.get(row.key());String reason="";String action="NEW";
                if(local!=null && (!local.table().name().equals(row.entity())||local.deleted())){action="CONFLICT";reason="Deleted or wrong-kind portable identity";}
                else {
                    if(local==null){var candidates=candidates(row,tables,nativeKeys,dataset);
                        if(candidates.size()>1){action="CONFLICT";reason="Ambiguous locality/relational identity";}
                        else if(candidates.size()==1)local=candidates.getFirst();
                    }
                    if(local!=null && !action.equals("CONFLICT")){
                        if(!used.add(local.table().name()+"|"+local.localKey())){action="CONFLICT";reason="Multiple shared rows target one local record";}
                        else {
                            var currentValues=project(local,nativeKeys);
                            if (dataset.schemaVersion()==2 && table.name().equals("locality_metadata"))
                                currentValues.remove("geographic_region");
                            String current=codec.hash(currentValues);String incoming=codec.hash(codec.values(table,row.values()));
                            if(current.equals(incoming)){
                                action=local.key().equals(row.key())?"UNCHANGED":"ADOPT";
                                if(action.equals("ADOPT")&&!local.known().isEmpty()){action="CONFLICT";reason="A separately shared identity already exists; manual reconciliation required";}
                            } else if(local.key().equals(row.key()) && row.ancestors().contains(current)){
                                action="UPDATE";
                                if(table.references().containsKey("village_id")&&!Objects.equals(project(local,nativeKeys).get("village_id"),row.values().get("village_id"))){action="CONFLICT";reason="Moving a record to another locality is forbidden";}
                                else if(pending(local)){action="CONFLICT";reason="A pending local review must be resolved first";}
                            } else {action="CONFLICT";reason="Newer/divergent local public data; no common current baseline";}
                        }
                    }
                }
                if(photoOnly && !action.equals("CONFLICT")) {
                    String conflict = photoConflict(row, action, resolved);
                    if (conflict != null) { action="CONFLICT"; reason=conflict; }
                }
                plans.add(new Plan(row,local,action,reason));resolved.put(row.key(),local);
                if(local!=null&&!action.equals("CONFLICT")&&Set.of("sources","villages").contains(table.name()))nativeKeys.put(table.name()+"|"+local.localKey(),row.key());
            }
            boolean ready=plans.stream().noneMatch(p->p.action().equals("CONFLICT"));
            var report=report(checksum,apply&&ready,ready,plans);
            if(apply&&ready){
                for(var plan:plans){
                    if(photoOnly && plan.action().equals("UNCHANGED")) continue;
                    var table=SharedTables.get(plan.row().entity());Local local=plan.local();
                    if(plan.action().equals("NEW"))local=insert(plan.row(),resolved);
                    else if(plan.action().equals("UPDATE"))local=update(plan.row(),local,resolved);
                    resolved.put(plan.row().key(),local);
                    checkpoint(table,local.localKey(),plan.row().key(),union(local.known(),history(plan.row())));
                }
                if(!photoOnly || plans.stream().anyMatch(p->p.action().equals("NEW"))) audit("IMPORT",checksum,report);
            }
            return report;
        });
    }

    private static void requirePhotoDelta(SharedDataset dataset) {
        var photos = dataset.records().stream().filter(row -> row.entity().equals("village_photos")).toList();
        if(dataset.schemaVersion()!=3 || photos.isEmpty()) throw SharedDataCodec.bad("A V3 photo delta is required");
        var villages = photos.stream().map(row -> row.values().get("village_id")).collect(java.util.stream.Collectors.toSet());
        var sources = photos.stream().map(row -> row.values().get("source_id")).collect(java.util.stream.Collectors.toSet());
        for(var row:dataset.records()) {
            boolean referenced = switch(row.entity()) {
                case "villages" -> villages.contains(row.key());
                case "sources" -> sources.contains(row.key());
                case "source_metadata" -> sources.contains(row.values().get("source_id"));
                case "village_photos" -> true;
                default -> false;
            };
            if(!referenced) throw SharedDataCodec.bad("Photo delta includes unrelated public data");
        }
    }

    private String photoConflict(SharedDataset.Row row, String action, Map<String,Local> resolved) {
        if(action.equals("UNCHANGED")) return null;
        if(!action.equals("NEW") || row.entity().equals("villages"))
            return "Photo deltas require unchanged locality anchors and never update existing rows";
        if(row.entity().equals("sources") && Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM sources WHERE url=?)", Boolean.class, row.values().get("url"))))
            return "Photo source conflicts with an existing citation";
        if(row.entity().equals("village_photos")) {
            var village = resolved.get(row.values().get("village_id"));
            if(village==null) return "Missing unchanged locality anchor";
            if(Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM village_photos WHERE original_url=?
                      OR (village_id=? AND display_order=?))
                    """, Boolean.class, row.values().get("original_url"), village.raw().get("id"), row.values().get("display_order"))))
                return "Photograph original or display order already exists";
        }
        return null;
    }

    private void requireSchema(){if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regprocedure('qaryati_geographic_region(text,text,bigint)') IS NOT NULL",Boolean.class)))throw new IllegalStateException("V21 is required; migrate with the normal application setup first");}
    private <T>T transaction(boolean readOnly,java.util.function.Supplier<T> work){
        var tx=new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource())));
        tx.setReadOnly(readOnly);tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        return tx.execute(_->work.get());
    }
    private List<SharedTables.Table> availableTables() {
        boolean photos = Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regclass('village_photos') IS NOT NULL", Boolean.class));
        return photos ? SharedTables.ALL : SharedTables.ALL.stream().filter(table -> !table.name().equals("village_photos")).toList();
    }
    private void locks(boolean importing, List<SharedTables.Table> available){
        jdbc.execute("SET LOCAL lock_timeout='5s'");jdbc.execute("SET LOCAL statement_timeout='60s'");
        jdbc.execute("SELECT pg_advisory_xact_lock(71511009)"); // Cooperate with the existing locality importer.
        jdbc.execute("LOCK TABLE "+String.join(",", available.stream().map(SharedTables.Table::name).toList())+" IN "+(importing?"SHARE ROW EXCLUSIVE":"SHARE")+" MODE");
        jdbc.execute("LOCK TABLE shared_data_keys IN SHARE ROW EXCLUSIVE MODE");
        if(importing)jdbc.execute("LOCK TABLE edit_requests IN SHARE ROW EXCLUSIVE MODE");
    }
    private Map<String,List<Local>> load(List<SharedTables.Table> available){
        Map<String,List<Local>> result=new LinkedHashMap<>();
        String publicSources=String.join(" UNION ",available.stream().filter(t->!t.name().equals("source_metadata"))
            .flatMap(t->t.references().entrySet().stream().filter(e->e.getValue().equals("sources")).map(e->"SELECT "+e.getKey()+" FROM "+t.name()+" WHERE "+e.getKey()+" IS NOT NULL")).toList());
        for(var table:available){
            var columns=new LinkedHashSet<>(table.columns());columns.addAll(table.keys());
            String key=keySql(table,"t.");String where=table.name().equals("sources")?" WHERE t.id IN ("+publicSources+")":table.name().equals("source_metadata")?" WHERE t.source_id IN ("+publicSources+")":"";
            var rows=jdbc.query("SELECT "+String.join(",",columns.stream().map(c->"t."+c).toList())+","+key+" AS local_key,k.share_id::text,k.known_hashes FROM "+table.name()+" t JOIN shared_data_keys k ON k.entity_type=? AND k.local_key="+key+" AND NOT k.deleted"+where+" ORDER BY "+key,
                (rs,_)->{Map<String,Object> data=new LinkedHashMap<>();for(String column:columns)data.put(column,rs.getObject(column));return new Local(table,rs.getString("local_key"),rs.getString("share_id"),hashes(rs.getArray("known_hashes")),data,false);},table.name());
            Long expected=jdbc.queryForObject("SELECT count(*) FROM "+table.name()+" t"+where,Long.class);
            if(expected==null||expected!=rows.size())throw new IllegalStateException("Missing public identity registry entries; repair schema before sharing");
            result.put(table.name(),rows);
        }
        return result;
    }
    private static List<String> hashes(Array array)throws java.sql.SQLException{return array==null?List.of():List.of((String[])array.getArray());}
    private Map<String,Object> project(Local local,Map<String,String> portableKeys){
        Map<String,Object> values=new TreeMap<>();
        for(String column:local.table().columns()){
            Object value=local.raw().get(column);String parent=local.table().references().get(column);
            if(value!=null&&parent!=null){String key="["+value+"]";String portable=portableKeys.get(parent+"|"+key);
                if(portable==null)throw new IllegalStateException("Missing referenced public identity");
                value=portable;
            }
            values.put(column,value);
        }
        return codec.values(local.table(),values);
    }
    private String initialKey(Local local,Map<String,Object> values,Map<String,List<Local>> tables){
        Object identity=values;
        if(local.table().name().equals("sources")&&values.get("url")!=null)identity=values.get("url");
        if(!local.table().keys().equals(List.of("id"))){Map<String,Object> keys=new TreeMap<>();local.table().keys().forEach(k->keys.put(k,values.get(k)));identity=keys;}
        if(local.table().name().equals("villages")){
            var external=tables.get("locality_external_ids").stream().filter(r->Objects.equals(r.raw().get("village_id"),local.raw().get("id"))).map(r->r.raw().get("provider")+":"+r.raw().get("external_id")).sorted().toList();
            Object district=tables.get("locality_metadata").stream().filter(r->Objects.equals(r.raw().get("village_id"),local.raw().get("id"))).map(r->Objects.toString(r.raw().get("historical_district"),"")).findFirst().orElse("");
            identity=external.isEmpty()?List.of(values,district):external;
        }
        return UUID.nameUUIDFromBytes(("qaryati-public-v2|"+local.table().name()+"|"+codec.json(identity)).getBytes(StandardCharsets.UTF_8)).toString();
    }
    private List<SharedDataset.Row> ordered(SharedDataset data){List<SharedDataset.Row> rows=new ArrayList<>();for(var table:SharedTables.ALL)data.records().stream().filter(r->r.entity().equals(table.name())).sorted(Comparator.comparing((SharedDataset.Row row)->row.key())).forEach(rows::add);return rows;}

    private List<Local> candidates(SharedDataset.Row row,Map<String,List<Local>> tables,Map<String,String> nativeKeys,SharedDataset data){
        var table=SharedTables.get(row.entity());var values=codec.values(table,row.values());List<Local> all=tables.get(table.name());
        if(table.name().equals("villages")){
            Set<Object> ids=new HashSet<>();
            for(var external:data.records())if(external.entity().equals("locality_external_ids")&&row.key().equals(external.values().get("village_id")))
                tables.get("locality_external_ids").stream().filter(r->Objects.equals(r.raw().get("provider"),external.values().get("provider"))&&Objects.equals(r.raw().get("external_id"),external.values().get("external_id"))).forEach(r->ids.add(r.raw().get("village_id")));
            if(!ids.isEmpty())return all.stream().filter(r->ids.contains(r.raw().get("id"))).toList();
            var names=all.stream().filter(r->LocalityImporter.normalize((String)r.raw().get("name_ar")).equals(LocalityImporter.normalize((String)values.get("name_ar")))
                && LocalityImporter.normalize((String)r.raw().get("governorate")).equals(LocalityImporter.normalize((String)values.get("governorate")))).toList();
            if(values.get("governorate")==null){
                String district=data.records().stream().filter(r->r.entity().equals("locality_metadata")&&row.key().equals(r.values().get("village_id"))).map(r->Objects.toString(r.values().get("historical_district"),"")).findFirst().orElse("");
                return names.stream().filter(local->{String localDistrict=tables.get("locality_metadata").stream().filter(r->Objects.equals(r.raw().get("village_id"),local.raw().get("id"))).map(r->Objects.toString(r.raw().get("historical_district"),"")).findFirst().orElse("");
                    if(localDistrict.isBlank()||district.isBlank())throw SharedDataCodec.bad("Historical identity without a qualified district requires manual review");
                    return LocalityImporter.normalize(localDistrict).equals(LocalityImporter.normalize(district));}).toList();
            }
            return names;
        }
        List<String> identity=SharedTables.natural(table,values);
        var matches=all.stream().filter(local->{var projected=project(local,nativeKeys);return identity.stream().allMatch(key->Objects.equals(projected.get(key),values.get(key)));}).toList();
        if(matches.isEmpty()&&table.name().equals("locality_external_ids"))return all.stream().filter(local->{var projected=project(local,nativeKeys);return Objects.equals(projected.get("village_id"),values.get("village_id"))&&Objects.equals(projected.get("provider"),values.get("provider"));}).toList();
        return matches;
    }
    private boolean pending(Local local){
        if(local.table().name().equals("sources"))return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM edit_requests WHERE status='PENDING' AND evidence_source_id=?)",Boolean.class,local.raw().get("id")));
        Object village=local.table().name().equals("villages")?local.raw().get("id"):local.raw().get("village_id");
        return village!=null&&Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM edit_requests WHERE status='PENDING' AND village_id=?)",Boolean.class,village));
    }
    private Map<String,Object> databaseValues(SharedDataset.Row row,Map<String,Local> resolved){
        var table=SharedTables.get(row.entity());Map<String,Object> values=new LinkedHashMap<>(codec.values(table,row.values()));
        table.references().forEach((column,parent)->{Object key=values.get(column);if(key!=null){Local local=resolved.get(key);if(local==null||!local.table().name().equals(parent))throw new IllegalStateException("Unresolved portable foreign key");values.put(column,local.raw().get("id"));}});
        // Date parameters are explicitly typed through casts in SQL.
        return values;
    }
    private Local insert(SharedDataset.Row row,Map<String,Local> resolved){
        var table=SharedTables.get(row.entity());var values=databaseValues(row,resolved);
        var keys=jdbc.queryForMap("INSERT INTO "+table.name()+"("+String.join(",",table.columns())+") VALUES ("+parameters(table)+") RETURNING "+String.join(",",table.keys()),table.columns().stream().map(values::get).toArray());
        return read(table,keys);
    }
    private Local update(SharedDataset.Row row,Local local,Map<String,Local> resolved){
        var table=local.table();var values=databaseValues(row,resolved);List<Object> args=new ArrayList<>();values.values().forEach(args::add);table.keys().forEach(k->args.add(local.raw().get(k)));
        String assignments=String.join(",",values.keySet().stream().map(c->c+"="+parameter(c)).toList());
        if(jdbc.update("UPDATE "+table.name()+" SET "+assignments+" WHERE "+where(table),args.toArray())!=1)throw new IllegalStateException("Public row changed during import");
        Map<String,Object> keys=new LinkedHashMap<>();table.keys().forEach(k->keys.put(k,values.containsKey(k)?values.get(k):local.raw().get(k)));return read(table,keys);
    }
    private Local read(SharedTables.Table table,Map<String,Object> keys){
        Map<String,Object> raw=jdbc.queryForMap("SELECT *,"+keySql(table,"")+" AS _key FROM "+table.name()+" WHERE "+where(table),table.keys().stream().map(keys::get).toArray());
        String localKey=(String)raw.remove("_key");var registry=jdbc.queryForMap("SELECT share_id::text,known_hashes FROM shared_data_keys WHERE entity_type=? AND local_key=?",table.name(),localKey);
        try{return new Local(table,localKey,(String)registry.get("share_id"),hashes((Array)registry.get("known_hashes")),raw,false);}catch(java.sql.SQLException ex){throw new IllegalStateException("Cannot read synchronization history");}
    }
    private void checkpoint(SharedTables.Table table,String localKey,String key,List<String> history){
        if(history.size()>256)throw SharedDataCodec.bad("Version history needs explicit archival/reconciliation before further sharing");
        jdbc.update("UPDATE shared_data_keys SET share_id=CAST(? AS UUID),known_hashes=CAST(? AS TEXT[]) WHERE entity_type=? AND local_key=? AND NOT deleted",key,"{"+String.join(",",history)+"}",table.name(),localKey);
    }
    private List<String> history(SharedDataset.Row row){return union(row.ancestors(),List.of(codec.hash(codec.values(SharedTables.get(row.entity()),row.values()))));}
    private static List<String> union(List<String> first,List<String> second){var set=new TreeSet<>(first);set.addAll(second);return List.copyOf(set);}
    private void audit(String direction,String hash,SharedDataset.Report report){jdbc.update("INSERT INTO shared_data_runs(direction,dataset_sha256,report) VALUES (?,?,CAST(? AS JSONB))",direction,hash,codec.json(report));}
    private static String keySql(SharedTables.Table table,String prefix){return "jsonb_build_array("+String.join(",",table.keys().stream().map(k->prefix+k).toList())+")::text";}
    private static String where(SharedTables.Table table){return String.join(" AND ",table.keys().stream().map(k->k+" IS NOT DISTINCT FROM ?").toList());}
    private static String parameter(String column){return column.endsWith("_on")?"CAST(? AS DATE)":"?";}
    private static String parameters(SharedTables.Table table){return String.join(",",table.columns().stream().map(SharedDataService::parameter).toList());}
    private static SharedDataset.Report report(String hash,boolean applied,boolean ready,List<Plan> plans){return new SharedDataset.Report(hash,applied,ready,plans.stream().map(p->new SharedDataset.Change(p.row().entity(),p.row().key(),p.action(),p.reason())).toList());}
}
