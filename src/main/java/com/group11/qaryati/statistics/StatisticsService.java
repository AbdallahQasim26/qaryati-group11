package com.group11.qaryati.statistics;

import com.group11.qaryati.statistics.StatisticsDtos.GovernorateCount;
import com.group11.qaryati.statistics.StatisticsDtos.Overview;
import com.group11.qaryati.statistics.StatisticsDtos.PopulationTrendVillage;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StatisticsService {
    private static final int MIN_TREND_YEARS = 2;

    private final JdbcTemplate jdbc;

    public StatisticsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // One snapshot, so the totals and the governorate breakdown always agree.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Overview getOverview() {
        // A village counts as located only with both coordinates, as on the map.
        List<GovernorateCount> governorates = jdbc.query("""
                SELECT governorate, count(*) AS villages,
                       count(*) FILTER (WHERE latitude IS NOT NULL AND longitude IS NOT NULL) AS located
                FROM villages GROUP BY governorate ORDER BY villages DESC, governorate
                """, (rs, i) -> new GovernorateCount(rs.getString("governorate"),
                rs.getLong("villages"), rs.getLong("located")));
        List<PopulationTrendVillage> trends = jdbc.query("""
                SELECT v.id, v.name_ar, v.name_en, count(DISTINCT p.reference_year) AS years
                FROM villages v JOIN village_population p ON p.village_id = v.id
                GROUP BY v.id, v.name_ar, v.name_en
                HAVING count(DISTINCT p.reference_year) >= ?
                ORDER BY v.name_ar, v.id
                """, (rs, i) -> new PopulationTrendVillage(rs.getLong("id"), rs.getString("name_ar"),
                rs.getString("name_en"), rs.getLong("years")), MIN_TREND_YEARS);
        return jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM villages) AS total,
                       (SELECT count(*) FROM villages
                         WHERE latitude IS NOT NULL AND longitude IS NOT NULL) AS located,
                       (SELECT count(DISTINCT village_id) FROM village_history_events) AS with_history,
                       (SELECT count(DISTINCT village_id) FROM village_population) AS with_population,
                       (SELECT count(*) FROM village_history_events) AS history_events,
                       (SELECT count(*) FROM village_population) AS population_records,
                       (SELECT count(*) FROM village_landmarks) AS landmarks,
                       (SELECT count(*) FROM sources) AS sources
                """, (rs, i) -> new Overview(rs.getLong("total"), rs.getLong("located"),
                rs.getLong("with_history"), rs.getLong("with_population"),
                rs.getLong("history_events"), rs.getLong("population_records"),
                rs.getLong("landmarks"), rs.getLong("sources"), governorates, trends));
    }
}
