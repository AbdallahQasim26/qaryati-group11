package com.group11.qaryati.statistics;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.group11.qaryati.config.CacheConfig;

@Service
public class StatisticsService {
    private final JdbcTemplate jdbc;

    public StatisticsService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Cacheable(cacheNames = CacheConfig.STATISTICS_OVERVIEW, key = "'overview'", condition = "@cacheGuard.shouldCache()")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public StatisticsOverview overview() {
        // Independent subqueries avoid multiplying records through one-to-many joins.
        long[] totals = jdbc.queryForObject("""
                SELECT count(*) AS villages,
                  count(*) FILTER (WHERE latitude IS NOT NULL AND longitude IS NOT NULL) AS located,
                  (SELECT count(DISTINCT village_id) FROM village_population) AS populated,
                  (SELECT count(*) FROM village_population) AS population,
                  (SELECT count(*) FROM village_history_events) AS history,
                  (SELECT count(*) FROM village_landmarks) AS landmarks,
                  (SELECT count(*) FROM sources) AS sources,
                  (SELECT count(*) FROM village_sources) AS source_references,
                  (SELECT count(DISTINCT village_id) FROM village_history_events) AS with_history
                FROM villages
                """, (rs, row) -> new long[]{rs.getLong("villages"), rs.getLong("located"),
                    rs.getLong("populated"), rs.getLong("population"), rs.getLong("history"),
                    rs.getLong("landmarks"), rs.getLong("sources"), rs.getLong("source_references"), rs.getLong("with_history")});
        var governorates = jdbc.query("""
                SELECT governorate, count(*) AS villages,
                  count(*) FILTER (WHERE latitude IS NOT NULL AND longitude IS NOT NULL) AS located FROM villages
                GROUP BY governorate ORDER BY count(*) DESC, governorate
                """, (rs, row) -> new StatisticsDtos.GovernorateCount(
                    rs.getString("governorate"), rs.getLong("villages"), rs.getLong("located")));
        var years = jdbc.query("""
                SELECT reference_year, count(*) AS records, count(DISTINCT village_id) AS villages
                FROM village_population GROUP BY reference_year ORDER BY reference_year
                """, (rs, row) -> new StatisticsOverview.PopulationYearCount(
                    rs.getInt("reference_year"), rs.getLong("records"), rs.getLong("villages")));
        var trends = jdbc.query("""
                SELECT v.id, v.name_ar, v.name_en, count(DISTINCT p.reference_year) AS years
                FROM villages v JOIN village_population p ON p.village_id = v.id
                GROUP BY v.id, v.name_ar, v.name_en HAVING count(DISTINCT p.reference_year) >= ?
                ORDER BY v.name_ar, v.id
                """, (rs, row) -> new StatisticsDtos.PopulationTrendVillage(rs.getLong("id"),
                    rs.getString("name_ar"), rs.getString("name_en"), rs.getLong("years")), 2);
        return new StatisticsOverview(totals[0], totals[1], totals[2], totals[3], totals[4],
                totals[5], totals[6], totals[7], governorates.stream().map(g ->
                    new StatisticsOverview.GovernorateCount(g.governorate(), g.villages())).toList(), years,
                totals[8], governorates, trends,
                jdbc.query("SELECT coalesce(m.locality_type,'UNKNOWN'),count(*) FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id GROUP BY 1 ORDER BY 1",
                    (rs,i)->new StatisticsOverview.ClassificationCount(rs.getString(1),rs.getLong(2))),
                jdbc.query("SELECT coalesce(m.historical_status,'UNKNOWN'),count(*) FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id GROUP BY 1 ORDER BY 1",
                    (rs,i)->new StatisticsOverview.ClassificationCount(rs.getString(1),rs.getLong(2))),
                jdbc.queryForObject("SELECT count(*) FROM villages v JOIN village_location_sources l ON l.village_id=v.id AND l.latitude=v.latitude AND l.longitude=v.longitude WHERE l.verified",Long.class),
                jdbc.query("SELECT historical_district,count(*) FROM locality_metadata WHERE historical_district IS NOT NULL GROUP BY 1 ORDER BY 1",
                    (rs,i)->new StatisticsOverview.GovernorateCount(rs.getString(1),rs.getLong(2))),
                jdbc.query("SELECT p.reference_year,p.observation_type,s.title,s.url,count(*),count(DISTINCT p.village_id) FROM village_population p JOIN sources s ON s.id=p.source_id GROUP BY 1,2,3,4 ORDER BY 1,2,3",
                    (rs,i)->new StatisticsOverview.PopulationSourceCount(rs.getInt(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getLong(5),rs.getLong(6))));
    }
}
