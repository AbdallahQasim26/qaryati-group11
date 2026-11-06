package com.group11.qaryati.locality;

import com.group11.qaryati.village.NameSearch;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Discovery of published identities only; a name match never selects or merges a locality. */
@Service
public class LocalityIdentityService {
    private final JdbcTemplate jdbc;
    public LocalityIdentityService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Candidates candidates(String name,String governorate,int limit) {
        String term=NameSearch.normalize(NameSearch.clean(name,180,"name"));
        String region=NameSearch.clean(governorate,100,"governorate");
        if (term.isEmpty() || limit<1 || limit>20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A name and limit between 1 and 20 are required");
        }
        var rows=jdbc.queryForList("""
            SELECT v.id,v.name_ar,v.name_en,v.governorate,v.latitude,v.longitude,
                m.locality_type,coalesce(m.historical_status,'UNKNOWN') AS historical_status,m.historical_district,
                s.title AS source_title,s.url AS source_url,
                CASE WHEN qaryati_search_normalize(v.name_ar)=? OR qaryati_search_normalize(v.name_en)=?
                    THEN 'CANONICAL' ELSE 'ALTERNATIVE_NAME' END AS match_kind
            FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id
            LEFT JOIN sources s ON s.id=m.identity_source_id
            WHERE v.id IN (
                SELECT id FROM villages WHERE qaryati_search_normalize(name_ar)=?
                UNION SELECT id FROM villages WHERE qaryati_search_normalize(name_en)=?
                UNION SELECT village_id FROM village_names WHERE qaryati_search_normalize(name)=?)
              AND (?='' OR qaryati_region_key(v.governorate)=qaryati_region_key(?))
            ORDER BY v.id LIMIT ?
            """,term,term,term,term,term,region,region,limit+1);
        boolean more=rows.size()>limit;
        if (more) rows=rows.subList(0,limit);
        Map<Long,List<ExternalId>> external=new HashMap<>();
        if (!rows.isEmpty()) {
            Object[] ids=rows.stream().map(row->row.get("id")).toArray();
            String placeholders=String.join(",",java.util.Collections.nCopies(ids.length,"?"));
            jdbc.query("SELECT e.village_id,e.provider,e.external_id,s.title,s.url FROM locality_external_ids e JOIN sources s ON s.id=e.source_id WHERE e.village_id IN ("
                +placeholders+") ORDER BY e.village_id,e.provider",rs->{
                    external.computeIfAbsent(rs.getLong(1),ignoredVillageId -> new ArrayList<>())
                        .add(new ExternalId(rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5)));
                },ids);
        }
        List<Candidate> candidates=new ArrayList<>();
        for (var row:rows) {
            long id=(Long)row.get("id");
            candidates.add(new Candidate(id,(String)row.get("name_ar"),(String)row.get("name_en"),
                (String)row.get("governorate"),(String)row.get("locality_type"),(String)row.get("historical_status"),
                (String)row.get("historical_district"),(BigDecimal)row.get("latitude"),(BigDecimal)row.get("longitude"),
                (String)row.get("match_kind"),(String)row.get("source_title"),(String)row.get("source_url"),
                List.copyOf(external.getOrDefault(id,List.of()))));
        }
        return new Candidates(name,true,more,List.copyOf(candidates));
    }

    public record Candidates(String query,boolean requiresHumanReview,boolean hasMore,List<Candidate> candidates) { }
    public record ExternalId(String provider,String value,String sourceTitle,String sourceUrl) { }
    public record Candidate(long id,String nameAr,String nameEn,String governorate,String localityType,
        String historicalStatus,String historicalDistrict,BigDecimal latitude,BigDecimal longitude,String matchKind,
        String identitySourceTitle,String identitySourceUrl,List<ExternalId> externalIds) { }
}
