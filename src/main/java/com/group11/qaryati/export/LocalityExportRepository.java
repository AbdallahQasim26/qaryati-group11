package com.group11.qaryati.export;

import com.group11.qaryati.common.exception.ValidationException;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class LocalityExportRepository {
    private static final int FETCH_SIZE = 250;

    public record LocalityRow(long id, String nameAr, String nameEn, String governorate,
            String localityType, String historicalStatus, String historicalDistrict,
            String geographicRegion, BigDecimal latitude, BigDecimal longitude,
            LocalityExportDtos.LocationSource locationSource) { }
    public record NameRow(long villageId, LocalityExportDtos.Name value) { }
    public record PopulationRow(long villageId, LocalityExportDtos.Population value) { }
    public record HistoryRow(long villageId, LocalityExportDtos.History value) { }
    public record SourceRow(long villageId, LocalityExportDtos.Source value) { }

    private final JdbcTemplate jdbc;

    public LocalityExportRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<LocalityRow> findLocalities(String governorate, String namePattern, int take, int offset) {
        StringBuilder sql = new StringBuilder("""
                SELECT v.id, v.name_ar, v.name_en, v.governorate, m.locality_type,
                       COALESCE(m.historical_status, 'UNKNOWN') AS historical_status,
                       m.historical_district,
                       COALESCE(m.geographic_region, qaryati_geographic_region(v.governorate, NULL, v.id)) AS geographic_region,
                       CASE WHEN l.verified IS TRUE AND ls.id IS NOT NULL THEN v.latitude END AS latitude,
                       CASE WHEN l.verified IS TRUE AND ls.id IS NOT NULL THEN v.longitude END AS longitude,
                       ls.title AS location_source_title, ls.publisher AS location_source_publisher,
                       ls.url AS location_source_url
                FROM villages v
                LEFT JOIN locality_metadata m ON m.village_id = v.id
                LEFT JOIN village_location_sources l ON l.village_id = v.id
                     AND l.latitude = v.latitude AND l.longitude = v.longitude AND l.verified IS TRUE
                LEFT JOIN sources ls ON ls.id = l.source_id
                WHERE TRUE
                """);
        List<Object> arguments = new ArrayList<>();
        if (governorate != null) {
            sql.append(" AND qaryati_region_key(v.governorate) = qaryati_region_key(?)");
            arguments.add(governorate);
        }
        if (namePattern != null) {
            sql.append("""
                     AND (
                         qaryati_search_normalize(v.name_ar) LIKE ? ESCAPE '!'
                         OR qaryati_search_normalize(v.name_en) LIKE ? ESCAPE '!'
                         OR EXISTS (
                             SELECT 1 FROM village_names n
                             WHERE n.village_id = v.id
                               AND qaryati_search_normalize(n.name) LIKE ? ESCAPE '!'
                         )
                     )
                    """);
            arguments.add(namePattern);
            arguments.add(namePattern);
            arguments.add(namePattern);
        }
        sql.append(" ORDER BY v.id ASC LIMIT ? OFFSET ?");
        arguments.add(take);
        arguments.add(offset);
        return jdbc.query(sql.toString(), (rs, _) -> {
            String sourceTitle = rs.getString("location_source_title");
            LocalityExportDtos.LocationSource source = sourceTitle == null ? null
                    : new LocalityExportDtos.LocationSource(sourceTitle,
                            rs.getString("location_source_publisher"), rs.getString("location_source_url"));
            BigDecimal latitude = rs.getBigDecimal("latitude");
            BigDecimal longitude = rs.getBigDecimal("longitude");
            return new LocalityRow(rs.getLong("id"), rs.getString("name_ar"), rs.getString("name_en"),
                    rs.getString("governorate"), rs.getString("locality_type"),
                    rs.getString("historical_status"), rs.getString("historical_district"),
                    rs.getString("geographic_region"), latitude, longitude,
                    latitude == null || longitude == null ? null : source);
        }, arguments.toArray());
    }

    public List<NameRow> findNames(List<Long> ids, int maximum) {
        String sql = """
                SELECT n.village_id, n.id, n.name, n.language_code, n.name_kind, s.title, s.url
                FROM village_names n LEFT JOIN sources s ON s.id = n.source_id
                WHERE n.village_id IN (%s) ORDER BY n.village_id, n.id LIMIT ?
                """.formatted(placeholders(ids.size()));
        return queryChildren(sql, ids, maximum, (rs, _) -> new NameRow(rs.getLong(1),
                new LocalityExportDtos.Name(rs.getLong(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7))));
    }

    public List<PopulationRow> findPopulation(List<Long> ids, int maximum) {
        String sql = """
                SELECT p.village_id, p.id, p.population_count, p.reference_year, p.observation_type,
                       p.notes, s.title, s.publisher, s.url
                FROM village_population p JOIN sources s ON s.id = p.source_id
                WHERE p.village_id IN (%s)
                ORDER BY p.village_id, p.reference_year DESC, p.id DESC LIMIT ?
                """.formatted(placeholders(ids.size()));
        return queryChildren(sql, ids, maximum, (rs, _) -> new PopulationRow(rs.getLong(1),
                new LocalityExportDtos.Population(rs.getLong(2), rs.getLong(3), rs.getInt(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9))));
    }

    public List<HistoryRow> findHistory(List<Long> ids, int maximum) {
        String sql = """
                SELECT h.village_id, h.id, h.event_year, h.title, h.description,
                       s.title, s.publisher, s.url
                FROM village_history_events h JOIN sources s ON s.id = h.source_id
                WHERE h.village_id IN (%s) ORDER BY h.village_id, h.id DESC LIMIT ?
                """.formatted(placeholders(ids.size()));
        return queryChildren(sql, ids, maximum, (rs, _) -> new HistoryRow(rs.getLong(1),
                new LocalityExportDtos.History(rs.getLong(2), (Integer) rs.getObject(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8))));
    }

    public List<SourceRow> findSources(List<Long> ids, int maximum) {
        String sql = """
                SELECT r.village_id, s.title, s.publisher, s.url, r.reference_note
                FROM village_sources r JOIN sources s ON s.id = r.source_id
                WHERE r.village_id IN (%s) ORDER BY r.village_id, r.id LIMIT ?
                """.formatted(placeholders(ids.size()));
        return queryChildren(sql, ids, maximum, (rs, _) -> new SourceRow(rs.getLong(1),
                new LocalityExportDtos.Source(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5))));
    }

    private <T> List<T> queryChildren(String sql, List<Long> ids, int maximum, RowMapper<T> mapper) {
        return jdbc.query(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql);
            statement.setFetchSize(FETCH_SIZE);
            int index = 1;
            for (Long id : ids) statement.setLong(index++, id);
            statement.setInt(index, maximum + 1);
            return statement;
        }, resultSet -> {
            List<T> rows = new ArrayList<>();
            while (resultSet.next()) {
                if (rows.size() == maximum) {
                    throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                            "Export exceeds the maximum number of related records");
                }
                rows.add(mapper.mapRow(resultSet, rows.size()));
            }
            return rows;
        });
    }

    private static String placeholders(int count) {
        if (count == 0) throw new ValidationException("At least one locality is required");
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }
}
