package com.group11.qaryati.statistics;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StatisticsService {
    private final JdbcTemplate jdbc;

    public StatisticsService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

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
                  (SELECT count(*) FROM village_sources) AS source_references
                FROM villages
                """, (rs, row) -> new long[]{rs.getLong("villages"), rs.getLong("located"),
                    rs.getLong("populated"), rs.getLong("population"), rs.getLong("history"),
                    rs.getLong("landmarks"), rs.getLong("sources"), rs.getLong("source_references")});
        var governorates = jdbc.query("""
                SELECT governorate, count(*) AS villages FROM villages
                GROUP BY governorate ORDER BY count(*) DESC, governorate
                """, (rs, row) -> new StatisticsOverview.GovernorateCount(
                    rs.getString("governorate"), rs.getLong("villages")));
        var years = jdbc.query("""
                SELECT reference_year, count(*) AS records, count(DISTINCT village_id) AS villages
                FROM village_population GROUP BY reference_year ORDER BY reference_year
                """, (rs, row) -> new StatisticsOverview.PopulationYearCount(
                    rs.getInt("reference_year"), rs.getLong("records"), rs.getLong("villages")));
        return new StatisticsOverview(totals[0], totals[1], totals[2], totals[3], totals[4],
                totals[5], totals[6], totals[7], governorates, years);
    }
}
