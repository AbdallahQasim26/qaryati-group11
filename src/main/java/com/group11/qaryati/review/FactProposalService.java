package com.group11.qaryati.review;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import com.group11.qaryati.review.EditDtos.*;

/** 
 * Typed relational proposal adapters. All SQL identifiers below are server-owned constants.
 * @author AliFoq
 */
@Service
public class FactProposalService {
    private final JdbcTemplate jdbc;
    private final JsonMapper json = JsonMapper.builder().build();
    private final List<Definition> definitions = List.of(
        new Definition("POPULATION", "village_population", "edit_population_proposals",
            List.of("population_count","reference_year","observation_type","notes"), List.of("reference_year","source_id"),
            PopulationDraft.class, d -> { var p=(PopulationDraft)d; return Arrays.asList(p.populationCount(),p.referenceYear(),p.observationType(),clean(p.notes())); },
            (rs,i) -> new PopulationDraft(rs.getLong("population_count"),rs.getInt("reference_year"),rs.getString("observation_type"),rs.getString("notes"))),
        new Definition("HISTORY", "village_history_events", "edit_history_proposals",
            List.of("event_year","title","description"), List.of("event_year","title","source_id"),
            HistoryDraft.class, d -> { var h=(HistoryDraft)d; return Arrays.asList(h.eventYear(),clean(h.title()),clean(h.description())); },
            (rs,i) -> new HistoryDraft(rs.getObject("event_year",Integer.class),rs.getString("title"),rs.getString("description"))),
        new Definition("LANDMARK", "village_landmarks", "edit_landmark_proposals",
            List.of("name","category","description"), List.of("name","source_id"),
            LandmarkDraft.class, d -> { var l=(LandmarkDraft)d; return Arrays.asList(clean(l.name()),clean(l.landmarkCategory()),clean(l.description())); },
            (rs,i) -> new LandmarkDraft(rs.getString("name"),rs.getString("category"),rs.getString("description"))),
        new Definition("ALTERNATIVE_NAME", "village_names", "edit_name_proposals",
            List.of("name","language_code","name_kind"), List.of("name","language_code"),
            NameDraft.class, d -> { var n=(NameDraft)d; return Arrays.asList(clean(n.name()),n.languageCode(),n.nameKind()); },
            (rs,i) -> new NameDraft(rs.getString("name"),rs.getString("language_code"),rs.getString("name_kind"))),
        new Definition("AGRICULTURE", "village_agriculture", "edit_agriculture_proposals",
            List.of("item_name","description"), List.of("item_name","source_id"),
            AgricultureDraft.class, d -> { var a=(AgricultureDraft)d; return Arrays.asList(clean(a.itemName()),clean(a.description())); },
            (rs,i) -> new AgricultureDraft(rs.getString("item_name"),rs.getString("description"))),
        new Definition("FACILITY", "village_facilities", "edit_facility_proposals",
            List.of("facility_name","facility_type","description"), List.of("facility_name","facility_type","source_id"),
            FacilityDraft.class, d -> { var f=(FacilityDraft)d; return Arrays.asList(clean(f.facilityName()),clean(f.facilityType()),clean(f.description())); },
            (rs,i) -> new FacilityDraft(rs.getString("facility_name"),rs.getString("facility_type"),rs.getString("description")))
    );

    public FactProposalService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    @org.springframework.transaction.annotation.Transactional(readOnly=true,
        isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public PublishedFact inspect(Long village,String category,Long record) {
        Definition d=definition(category.trim().toUpperCase(Locale.ROOT));
        var rows=jdbc.query("SELECT t.*,md5(to_jsonb(t)::text) AS baseline FROM "+d.table()+" t WHERE village_id=? AND id=?",
            (rs,row)->new PublishedFact(village,d.category(),record,rs.getObject("source_id",Long.class),
                d.mapper().mapRow(rs,row),rs.getString("baseline")),village,record);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Published fact not found in target village");
        return rows.getFirst();
    }
    private static String clean(String s) { return EvidenceService.clean(s); }
    private Definition definition(FactDraft draft) {
        return definitions.stream().filter(d -> d.type().isInstance(draft)).findFirst()
            .orElseThrow(() -> EvidenceService.bad("Unsupported fact category"));
    }
    private Definition definition(String category) {
        return definitions.stream().filter(d -> d.category().equals(category)).findFirst()
            .orElseThrow(() -> EvidenceService.bad("Unsupported fact category"));
    }

    public void lockVillage(Long village) {
        if (village == null) throw EvidenceService.bad("A fact requires an exact villageId");
        if (jdbc.queryForList("SELECT id FROM villages WHERE id=? FOR UPDATE",Long.class,village).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Village not found");
    }

    public Prepared prepare(SubmitRequest body, Long source) {
        Definition d=definition(body.fact());
        validatePeriod(body.fact());
        Long target=body.targetRecordId();
        if (body.draft()!=null) throw EvidenceService.bad("Supply fact or village draft, not both");
        String type=body.changeType().trim().toUpperCase(Locale.ROOT);
        if (!(type.equals("ADD_FACT") || type.equals("CORRECT_FACT")))
            throw EvidenceService.bad("Facts support ADD_FACT or CORRECT_FACT");
        if (type.equals("ADD_FACT") && (target!=null || body.baseHash()!=null))
            throw EvidenceService.bad("ADD_FACT cannot specify targetRecordId or baseHash");
        if (type.equals("CORRECT_FACT") && target==null)
            throw EvidenceService.bad("CORRECT_FACT requires targetRecordId");
        String before=target==null?null:snapshot(d,body.villageId(),target);
        String hash=target==null?null:hash(d,body.villageId(),target);
        if (target!=null && body.baseHash()!=null && !body.baseHash().equals(hash))
            throw conflict("Published fact changed before submission");
        protectCanonicalName(d,body.villageId(),target,body.fact());
        checkDuplicate(d,body.villageId(),target,body.fact(),source);
        if (target!=null && sameValues(d,body.fact(),source,current(d,body.villageId(),target)))
            throw conflict("Correction does not change the published fact");
        String key=sha256(json.writeValueAsString(Arrays.asList(body.villageId(),d.category(),target,source,d.values().apply(body.fact()))));
        return new Prepared(d.category(),hash,key,before);
    }

    public void store(Long request, SubmitRequest body) {
        Definition d=definition(body.fact());
        List<Object> values=new ArrayList<>(); values.add(request);values.add(body.targetRecordId());values.addAll(d.values().apply(body.fact()));
        jdbc.update("INSERT INTO "+d.proposalTable()+"(request_id,target_id,"+String.join(",",d.columns())+") VALUES ("+placeholders(values.size())+")",values.toArray());
    }

    public FactDraft proposed(Long request, String category) {
        Definition d=definition(category);
        return jdbc.queryForObject("SELECT * FROM "+d.proposalTable()+" WHERE request_id=?",d.mapper(),request);
    }
    public Long target(Long request,String category) {
        return jdbc.queryForObject("SELECT target_id FROM "+definition(category).proposalTable()+" WHERE request_id=?",Long.class,request);
    }
    public Map<String,Object> current(String category,Long village,Long target) {
        return target==null?null:current(definition(category),village,target);
    }
    private Map<String,Object> current(Definition d,Long village,Long target) {
        var rows=jdbc.queryForList("SELECT * FROM "+d.table()+" WHERE id=? AND village_id=?",target,village);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Published fact not found in target village");
        return rows.getFirst();
    }
    public boolean stale(Long request,String category,Long village,String baseline) {
        Long target=target(request,category);
        if(target==null) return false;
        var hashes=jdbc.queryForList("SELECT md5(to_jsonb(t)::text) FROM "+definition(category).table()+" t WHERE id=? AND village_id=?",String.class,target,village);
        return hashes.isEmpty() || !Objects.equals(baseline,hashes.getFirst());
    }
    private String hash(Definition d,Long village,Long target) {
        var hashes=jdbc.queryForList("SELECT md5(to_jsonb(t)::text) FROM "+d.table()+" t WHERE id=? AND village_id=? FOR UPDATE",String.class,target,village);
        if (hashes.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Published fact not found in target village");
        return hashes.getFirst();
    }
    private String snapshot(Definition d,Long village,Long target) {
        var rows=jdbc.queryForList("SELECT to_jsonb(t)::text FROM "+d.table()+" t WHERE id=? AND village_id=?",String.class,target,village);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Published fact not found in target village");
        return rows.getFirst();
    }

    public Published publish(Long request,String category,Long village,Long source,String baseline) {
        Definition d=definition(category);
        FactDraft draft=proposed(request,category);
        validatePeriod(draft);
        Long target=target(request,category);
        String before=null;
        if (target!=null) {
            if (!Objects.equals(baseline,hash(d,village,target))) throw conflict("Published fact changed after submission");
            before=snapshot(d,village,target);
        }
        protectCanonicalName(d,village,target,draft);
        checkDuplicate(d,village,target,draft,source);
        List<Object> values=new ArrayList<>(d.values().apply(draft));values.add(source);
        Long record;
        if (target==null) {
            values.add(village);
            record=jdbc.queryForObject("INSERT INTO "+d.table()+"("+String.join(",",d.columns())+",source_id,village_id) VALUES ("+placeholders(values.size())+") RETURNING id",Long.class,values.toArray());
        } else {
            String set=String.join(",",d.columns().stream().map(c->c+"=?").toList())+",source_id=?";
            values.add(target);values.add(village);
            int changed=jdbc.update("UPDATE "+d.table()+" SET "+set+" WHERE id=? AND village_id=?",values.toArray());
            if (changed!=1) throw conflict("Published fact no longer exists");
            record=target;
        }
        return new Published(record,before,snapshot(d,village,record));
    }

    private void protectCanonicalName(Definition d,Long village,Long target,FactDraft draft) {
        if (!(draft instanceof NameDraft name)) return;
        if (target!=null && "CURRENT".equals(current(d,village,target).get("name_kind")))
            throw EvidenceService.bad("Canonical names require a VILLAGE identity proposal");
        String column="ar".equals(name.languageCode())?"name_ar":"name_en";
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT qaryati_normalize("+column+")=qaryati_normalize(?) FROM villages WHERE id=?",Boolean.class,name.name(),village)))
            throw conflict("Name already matches this locality's canonical name");
    }

    private void validatePeriod(FactDraft draft) {
        int currentYear=java.time.Year.now(java.time.ZoneOffset.UTC).getValue();
        if(draft instanceof PopulationDraft p && p.referenceYear()>currentYear && !"PROJECTION".equals(p.observationType()))
            throw EvidenceService.bad("Future population observations must be marked PROJECTION");
        if(draft instanceof HistoryDraft h && h.eventYear()!=null && h.eventYear()>currentYear)
            throw EvidenceService.bad("Historical events cannot have a future year");
    }

    private void checkDuplicate(Definition d,Long village,Long target,FactDraft draft,Long source) {
        var values=d.values().apply(draft);
        List<Object> args=new ArrayList<>();args.add(village);
        List<String> clauses=new ArrayList<>();
        for(String column:d.keyColumns()) {
            Object value=column.equals("source_id")?source:values.get(d.columns().indexOf(column));
            if(column.equals("name") || column.equals("title") || column.equals("item_name") || column.equals("facility_name")) {
                clauses.add("qaryati_normalize("+column+")=qaryati_normalize(?)");
            } else clauses.add(column+" IS NOT DISTINCT FROM ?");
            args.add(value);
        }
        if(target!=null) { clauses.add("id<>?");args.add(target); }
        var existing=jdbc.queryForList("SELECT * FROM "+d.table()+" WHERE village_id=? AND "+String.join(" AND ",clauses),args.toArray());
        if(!existing.isEmpty()) throw conflict(sameValues(d,draft,source,existing.getFirst())
            ? "Fact is already published" : "Conflicting fact exists for this source and observation; propose a correction");
    }
    private boolean sameValues(Definition d,FactDraft draft,Long source,Map<String,Object> current) {
        var values=d.values().apply(draft);
        for(int i=0;i<d.columns().size();i++) if(!Objects.equals(values.get(i),current.get(d.columns().get(i)))) return false;
        return Objects.equals(source,current.get("source_id"));
    }
    private static String placeholders(int n) { return String.join(",",Collections.nCopies(n,"?")); }
    static String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    private static ResponseStatusException conflict(String reason) { return new ResponseStatusException(HttpStatus.CONFLICT,reason); }
    private record Definition(String category,String table,String proposalTable,List<String> columns,List<String> keyColumns,
        Class<? extends FactDraft> type,Function<FactDraft,List<Object>> values,RowMapper<FactDraft> mapper) { }
    public record Prepared(String category,String baseline,String key,String before) { }
    public record Published(Long recordId,String before,String after) { }
    public record PublishedFact(Long villageId,String category,Long recordId,Long sourceId,FactDraft fact,String baseline) { }
}
