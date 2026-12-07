package com.group11.qaryati.quality;

import com.group11.qaryati.quality.CompletenessDtos.CriterionCoverage;
import com.group11.qaryati.quality.CompletenessDtos.GovernorateCompleteness;
import com.group11.qaryati.quality.CompletenessDtos.SourceCategoryCoverage;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Set-based reads for completeness scores and source coverage. */
@Repository
class CompletenessRepository {
    private static final String SOURCE_REPORT = SourceProvenanceService.REPORT.substring("WITH ".length()).stripTrailing();

    /** All per-locality evidence is aggregated in SQL so page and summary reads never issue N+1 queries. */
    static final String SCORED = """
        WITH %s,
        population_counts AS (
          SELECT village_id, count(*) AS records FROM village_population GROUP BY village_id
        ),
        history_counts AS (
          SELECT village_id, count(*) AS records FROM village_history_events GROUP BY village_id
        ),
        heritage_counts AS (
          SELECT village_id, count(*) AS records FROM village_cultural_heritage GROUP BY village_id
        ),
        agriculture_counts AS (
          SELECT village_id, count(*) AS records FROM village_agriculture GROUP BY village_id
        ),
        facility_counts AS (
          SELECT village_id, count(*) AS records FROM village_facilities GROUP BY village_id
        ),
        legacy_photo_counts AS (
          SELECT p.village_id, count(*) AS records FROM village_photos p
          LEFT JOIN locality_photo_legacy_settings a ON a.photo_id=p.id
          WHERE NOT coalesce(a.archived,false) GROUP BY p.village_id
        ),
        managed_photo_counts AS (
          SELECT village_id, count(*) AS records FROM locality_photo_submissions
          WHERE status='APPROVED' GROUP BY village_id
        ),
        valid_documentary_sources AS (
          SELECT r.village_id, count(*) AS records
          FROM village_sources r JOIN report s ON s.id=r.source_id
          WHERE NOT (s.issues && ARRAY['NOT_TRACEABLE','INVALID_URL','INSECURE_URL']::text[])
          GROUP BY r.village_id
        ),
        facts AS (
          SELECT v.id AS village_id, v.name_ar, v.name_en, v.governorate,
            (nullif(btrim(v.name_ar),'') IS NOT NULL) AS arabic_name,
            (nullif(btrim(v.name_en),'') IS NOT NULL) AS english_name,
            (v.latitude IS NOT NULL AND v.longitude IS NOT NULL) AS coordinates,
            coalesce(p.records,0) AS population_records,
            (coalesce(p.records,0)>0) AS population,
            (coalesce(h.records,0) + CASE WHEN nullif(btrim(m.historical_overview),'') IS NULL THEN 0 ELSE 1 END) AS historical_evidence,
            (coalesce(h.records,0)>0 OR nullif(btrim(m.historical_overview),'') IS NOT NULL) AS historical_information,
            coalesce(ch.records,0) AS cultural_heritage_records,
            (coalesce(ch.records,0)>0) AS cultural_heritage,
            coalesce(a.records,0) AS agriculture_records,
            (coalesce(a.records,0)>0) AS agriculture,
            coalesce(f.records,0) AS facility_records,
            (coalesce(f.records,0)>0) AS public_facilities,
            (coalesce(lp.records,0) + coalesce(mp.records,0)) AS photograph_records,
            (coalesce(lp.records,0)>0 OR coalesce(mp.records,0)>0) AS photographs,
            coalesce(ds.records,0) AS valid_documentary_sources,
            (coalesce(ds.records,0)>0) AS documentary_sources,
            coalesce(m.historical_district,'') AS historical_district
          FROM villages v
          LEFT JOIN locality_metadata m ON m.village_id=v.id
          LEFT JOIN population_counts p ON p.village_id=v.id
          LEFT JOIN history_counts h ON h.village_id=v.id
          LEFT JOIN heritage_counts ch ON ch.village_id=v.id
          LEFT JOIN agriculture_counts a ON a.village_id=v.id
          LEFT JOIN facility_counts f ON f.village_id=v.id
          LEFT JOIN legacy_photo_counts lp ON lp.village_id=v.id
          LEFT JOIN managed_photo_counts mp ON mp.village_id=v.id
          LEFT JOIN valid_documentary_sources ds ON ds.village_id=v.id
        ), scored AS (
          SELECT facts.*,
            (CASE WHEN arabic_name THEN 10 ELSE 0 END
             + CASE WHEN english_name THEN 10 ELSE 0 END
             + CASE WHEN coordinates THEN 10 ELSE 0 END
             + CASE WHEN population THEN 10 ELSE 0 END
             + CASE WHEN historical_information THEN 10 ELSE 0 END
             + CASE WHEN cultural_heritage THEN 10 ELSE 0 END
             + CASE WHEN agriculture THEN 10 ELSE 0 END
             + CASE WHEN public_facilities THEN 10 ELSE 0 END
             + CASE WHEN photographs THEN 10 ELSE 0 END
             + CASE WHEN documentary_sources THEN 10 ELSE 0 END)::integer AS score
          FROM facts
        )
        """.formatted(SOURCE_REPORT);

    private static final String SOURCE_REFERENCES = """
        WITH %s,
        refs AS (
          SELECT village_id, 'ALTERNATIVE_NAME'::text AS category, source_id, true AS context_valid, false AS direct_valid FROM village_names
          UNION ALL SELECT village_id, 'POPULATION', source_id, true, false FROM village_population
          UNION ALL SELECT village_id, 'HISTORY', source_id, true, false FROM village_history_events
          UNION ALL SELECT village_id, 'LANDMARK', source_id, true, false FROM village_landmarks
          UNION ALL SELECT village_id, 'AGRICULTURE', source_id, true, false FROM village_agriculture
          UNION ALL SELECT village_id, 'FACILITY', source_id, true, false FROM village_facilities
          UNION ALL SELECT village_id, 'CULTURAL_HERITAGE', source_id, true, false FROM village_cultural_heritage
          UNION ALL SELECT village_id, 'DOCUMENTARY_SOURCE', source_id, true, false FROM village_sources
          UNION ALL SELECT v.id, 'LOCATION', l.source_id,
            (l.village_id IS NOT NULL AND l.latitude=v.latitude AND l.longitude=v.longitude), false
            FROM villages v LEFT JOIN village_location_sources l ON l.village_id=v.id
            WHERE v.latitude IS NOT NULL OR v.longitude IS NOT NULL
          UNION ALL SELECT village_id, 'LOCALITY_IDENTITY', identity_source_id, true, false FROM locality_metadata
          UNION ALL SELECT village_id, 'LOCALITY_CLASSIFICATION', classification_source_id, true, false
            FROM locality_metadata WHERE classification_source_id IS NOT NULL
          UNION ALL SELECT village_id, 'EXTERNAL_ID', source_id, true, false FROM locality_external_ids
          UNION ALL SELECT p.village_id, 'PHOTOGRAPH', p.source_id, true, false FROM village_photos p
            LEFT JOIN locality_photo_legacy_settings a ON a.photo_id=p.id WHERE NOT coalesce(a.archived,false)
          UNION ALL SELECT village_id, 'PHOTOGRAPH', NULL::bigint, true,
            CASE
              WHEN metadata->>'rights'='OWN_WORK' THEN true
              WHEN metadata->>'rights'='PERMISSION' AND nullif(btrim(metadata->>'rightsEvidence'),'') IS NOT NULL THEN true
              WHEN metadata->>'rights'='LICENSED_SOURCE' AND metadata->>'sourceUrl' ~* '^https://[^/@[:space:]]+' THEN true
              ELSE false
            END
            FROM locality_photo_submissions WHERE status='APPROVED'
        ), checked AS (
          SELECT refs.village_id, refs.category,
            (NOT refs.context_valid
             OR (refs.source_id IS NULL AND NOT refs.direct_valid)
             OR (refs.source_id IS NOT NULL AND (report.id IS NULL
                 OR report.issues && ARRAY['NOT_TRACEABLE','INVALID_URL','INSECURE_URL']::text[]))) AS unresolved
          FROM refs LEFT JOIN report ON report.id=refs.source_id
        )
        """.formatted(SOURCE_REPORT);

    private static final String CRITERIA = """
        CROSS JOIN LATERAL (VALUES
          (1,'ARABIC_NAME'::text,s.arabic_name),(2,'ENGLISH_NAME',s.english_name),
          (3,'COORDINATES',s.coordinates),(4,'POPULATION',s.population),
          (5,'HISTORICAL_INFORMATION',s.historical_information),(6,'CULTURAL_HERITAGE',s.cultural_heritage),
          (7,'AGRICULTURE',s.agriculture),(8,'PUBLIC_FACILITIES',s.public_facilities),
          (9,'PHOTOGRAPHS',s.photographs),(10,'DOCUMENTARY_SOURCES',s.documentary_sources)
        ) AS c(position,code,complete)
        """;

    private final JdbcTemplate jdbc;

    CompletenessRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    Optional<Row> find(long villageId) {
        return jdbc.query(SCORED + " SELECT * FROM scored WHERE village_id=?", CompletenessRepository::row, villageId)
                .stream().findFirst();
    }

    long count(int minScore, int maxScore) {
        Long total = jdbc.queryForObject(SCORED + " SELECT count(*) FROM scored WHERE score BETWEEN ? AND ?",
                Long.class, minScore, maxScore);
        return total == null ? 0 : total;
    }

    List<Row> page(int minScore, int maxScore, int size, long offset) {
        return jdbc.query(SCORED + " SELECT * FROM scored WHERE score BETWEEN ? AND ? ORDER BY score DESC, village_id ASC LIMIT ? OFFSET ?",
                CompletenessRepository::row, minScore, maxScore, size, offset);
    }

    CatalogTotals totals() {
        return jdbc.queryForObject(SCORED + """
            SELECT count(*) AS localities, coalesce(round(avg(score),1),0)::numeric AS average_score,
              count(*) FILTER (WHERE score=100) AS complete_localities,
              count(*) FILTER (WHERE score<100) AS incomplete_localities
            FROM scored
            """, (rs, _) -> new CatalogTotals(rs.getLong("localities"), rs.getBigDecimal("average_score"),
                rs.getLong("complete_localities"), rs.getLong("incomplete_localities")));
    }

    List<CriterionCoverage> criteria() {
        return jdbc.query(SCORED + """
            SELECT c.code, count(*) FILTER (WHERE c.complete) AS complete_localities,
              count(*) FILTER (WHERE NOT c.complete) AS missing_localities,
              coalesce(round(100.0 * count(*) FILTER (WHERE c.complete) / nullif(count(*),0),1),0)::numeric AS coverage_percent
            FROM scored s
            """ + CRITERIA + " GROUP BY c.position,c.code ORDER BY c.position",
                (rs, _) -> new CriterionCoverage(rs.getString("code"), CompletenessService.label(rs.getString("code")),
                        rs.getLong("complete_localities"), rs.getLong("missing_localities"), rs.getBigDecimal("coverage_percent")));
    }

    List<GovernorateCompleteness> byGovernorate() {
        return jdbc.query(SCORED + """
            SELECT coalesce(nullif(btrim(governorate),''),nullif(btrim(historical_district),''),'Unspecified') AS governorate,
              count(*) AS localities, round(avg(score),1)::numeric AS average_score,
              count(*) FILTER (WHERE score=100) AS complete_localities
            FROM scored GROUP BY coalesce(nullif(btrim(governorate),''),nullif(btrim(historical_district),''),'Unspecified')
            ORDER BY governorate
            """, (rs, _) -> new GovernorateCompleteness(rs.getString("governorate"), rs.getLong("localities"),
                rs.getBigDecimal("average_score"), rs.getLong("complete_localities")));
    }

    List<SourceCategoryCoverage> sourceCoverage(Long villageId) {
        String filter = villageId == null ? "" : " WHERE village_id=?";
        String sql = SOURCE_REFERENCES + """
            SELECT category, count(*) AS reference_count,
              count(*) FILTER (WHERE unresolved) AS without_valid_source
            FROM checked
            """ + filter + " GROUP BY category ORDER BY category";
        var mapper = (org.springframework.jdbc.core.RowMapper<SourceCategoryCoverage>) (rs, _) ->
                new SourceCategoryCoverage(rs.getString("category"), rs.getLong("reference_count"), rs.getLong("without_valid_source"));
        return villageId == null ? jdbc.query(sql, mapper) : jdbc.query(sql, mapper, villageId);
    }

    private static Row row(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new Row(rs.getLong("village_id"), rs.getString("name_ar"), rs.getString("name_en"),
                rs.getString("governorate"), rs.getString("historical_district"),
                rs.getBoolean("arabic_name"), rs.getBoolean("english_name"), rs.getBoolean("coordinates"),
                rs.getLong("population_records"), rs.getBoolean("population"), rs.getLong("historical_evidence"),
                rs.getBoolean("historical_information"), rs.getLong("cultural_heritage_records"),
                rs.getBoolean("cultural_heritage"), rs.getLong("agriculture_records"), rs.getBoolean("agriculture"),
                rs.getLong("facility_records"), rs.getBoolean("public_facilities"), rs.getLong("photograph_records"),
                rs.getBoolean("photographs"), rs.getLong("valid_documentary_sources"),
                rs.getBoolean("documentary_sources"), rs.getInt("score"));
    }

    record Row(long villageId, String nameAr, String nameEn, String governorate, String historicalDistrict,
            boolean arabicName, boolean englishName, boolean coordinates, long populationRecords, boolean population,
            long historicalEvidence, boolean historicalInformation, long culturalHeritageRecords, boolean culturalHeritage,
            long agricultureRecords, boolean agriculture, long facilityRecords, boolean publicFacilities,
            long photographRecords, boolean photographs, long validDocumentarySources, boolean documentarySources,
            int score) { }

    record CatalogTotals(long localities, BigDecimal averageScore, long completeLocalities, long incompleteLocalities) { }
}
