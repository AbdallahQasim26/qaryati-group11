package com.group11.qaryati.village.details;

import com.group11.qaryati.village.map.VillageMapDtos.LocationSource;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * Single-purpose read query repository for village profiles and detail sections,
 * avoiding duplicate village checks and JPA lazy-loading N+1 queries.
 */
@Repository
public class VillageProfileQueryRepository {

    public record BaseProfileRow(
            Long id,
            String nameAr,
            String nameEn,
            String governorate,
            BigDecimal latitude,
            BigDecimal longitude,
            String locationDescription,
            String nameOrigin,
            String revision,
            LocationSource locationSource,
            String localityType,
            String historicalStatus,
            String historicalDistrict,
            LocalDate verifiedOn,
            VillageProfileResponse.LocalitySources localitySources,
            String historicalOverview,
            String municipalAffiliation,
            String subDistrict,
            String topography,
            Integer elevationMeters,
            BigDecimal landAreaDunums) {
    }

    record LatestPopulationLookup(VillageProfileResponse.PopulationItem population) { }

    private final JdbcTemplate jdbc;

    public VillageProfileQueryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean villageExistsById(Long villageId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM villages WHERE id = ?)",
                Boolean.class, villageId));
    }

    public Optional<BaseProfileRow> findBaseProfile(Long villageId) {
        return jdbc.query("""
                SELECT v.id, v.name_ar, v.name_en, v.governorate,
                       v.latitude, v.longitude, v.location_description, v.name_origin,
                       md5(to_jsonb(v)::text) AS revision,
                       ls.title AS loc_title, ls.publisher AS loc_publisher, ls.url AS loc_url,
                       l.retrieved_on, l.verification_note, l.verified, l.location_kind,
                       m.locality_type, coalesce(m.historical_status, 'UNKNOWN') AS historical_status,
                       m.historical_district, m.verified_on,
                       m.historical_overview, m.municipal_affiliation, m.sub_district,
                       m.topography, m.elevation_meters, m.land_area_dunums,
                       isrc.title AS id_title, isrc.url AS id_url,
                       csrc.title AS cls_title, csrc.url AS cls_url
                FROM villages v
                LEFT JOIN locality_metadata m ON m.village_id = v.id
                LEFT JOIN village_location_sources l ON l.village_id = v.id
                     AND l.latitude = v.latitude AND l.longitude = v.longitude
                LEFT JOIN sources ls ON ls.id = l.source_id
                LEFT JOIN sources isrc ON isrc.id = m.identity_source_id
                LEFT JOIN sources csrc ON csrc.id = m.classification_source_id
                WHERE v.id = ?
                """, (rs, rowNum) -> {
            BigDecimal lat = rs.getBigDecimal("latitude");
            BigDecimal lon = rs.getBigDecimal("longitude");
            Date retrievedOn = rs.getDate("retrieved_on");
            LocationSource locationSource = rs.getString("loc_title") == null ? null : new LocationSource(
                    rs.getString("loc_title"),
                    rs.getString("loc_publisher"),
                    rs.getString("loc_url"),
                    retrievedOn == null ? null : retrievedOn.toLocalDate(),
                    rs.getString("verification_note"),
                    rs.getBoolean("verified"),
                    rs.getString("location_kind"));

            String idTitle = rs.getString("id_title");
            String clsTitle = rs.getString("cls_title");
            VillageProfileResponse.LocalitySources localitySources = idTitle == null ? null
                    : new VillageProfileResponse.LocalitySources(
                            new VillageProfileResponse.FactSource(idTitle, rs.getString("id_url")),
                            clsTitle == null ? null
                                    : new VillageProfileResponse.FactSource(clsTitle, rs.getString("cls_url")));

            Date verifiedOnDate = rs.getDate("verified_on");
            return new BaseProfileRow(
                    rs.getLong("id"),
                    rs.getString("name_ar"),
                    rs.getString("name_en"),
                    rs.getString("governorate"),
                    lat,
                    lon,
                    rs.getString("location_description"),
                    rs.getString("name_origin"),
                    rs.getString("revision"),
                    locationSource,
                    rs.getString("locality_type"),
                    rs.getString("historical_status"),
                    rs.getString("historical_district"),
                    verifiedOnDate == null ? null : verifiedOnDate.toLocalDate(),
                    localitySources,
                    rs.getString("historical_overview"),
                    rs.getString("municipal_affiliation"),
                    rs.getString("sub_district"),
                    rs.getString("topography"),
                    rs.getObject("elevation_meters", Integer.class),
                    rs.getBigDecimal("land_area_dunums"));
        }, villageId).stream().findFirst();
    }

    public List<VillageProfileResponse.NameItem> findNames(Long villageId) {
        return findNames(villageId, null, 0);
    }

    public List<VillageProfileResponse.NameItem> findNames(Long villageId, Integer limit, int offset) {
        return findPage("""
                SELECT n.id, n.name, n.language_code, n.name_kind, s.title, s.url
                FROM village_names n LEFT JOIN sources s ON s.id = n.source_id
                WHERE n.village_id = ? ORDER BY n.id
                """, (rs, i) -> new VillageProfileResponse.NameItem(
                rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6)), villageId, limit, offset);
    }

    public List<VillageProfileResponse.PopulationItem> findPopulation(Long villageId) {
        return findPopulation(villageId, null, 0);
    }

    public List<VillageProfileResponse.PopulationItem> findPopulation(Long villageId, Integer limit, int offset) {
        return findPage("""
                SELECT p.id, p.population_count, p.reference_year, s.title, s.url, p.notes, p.observation_type
                FROM village_population p JOIN sources s ON s.id = p.source_id
                WHERE p.village_id = ? ORDER BY p.reference_year DESC, p.id DESC
                """, (rs, i) -> new VillageProfileResponse.PopulationItem(
                rs.getLong(1), rs.getLong(2), rs.getObject(3, Integer.class),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7)), villageId, limit, offset);
    }

    /** Finds the latest population while preserving the distinction between a missing village and no records. */
    public Optional<LatestPopulationLookup> findLatestPopulation(Long villageId) {
        return jdbc.query("""
                SELECT latest.id AS population_id, latest.population_count, latest.reference_year,
                       latest.source_title, latest.source_url, latest.notes, latest.observation_type
                FROM villages v
                LEFT JOIN LATERAL (
                    SELECT p.id, p.population_count, p.reference_year, s.title AS source_title,
                           s.url AS source_url, p.notes, p.observation_type
                    FROM village_population p JOIN sources s ON s.id = p.source_id
                    WHERE p.village_id = v.id
                    ORDER BY p.reference_year DESC, p.id DESC LIMIT 1
                ) latest ON TRUE
                WHERE v.id = ?
                """, (rs, i) -> {
            Long populationId = rs.getObject("population_id", Long.class);
            VillageProfileResponse.PopulationItem population = populationId == null ? null
                    : new VillageProfileResponse.PopulationItem(
                            populationId, rs.getLong("population_count"), rs.getObject("reference_year", Integer.class),
                            rs.getString("source_title"), rs.getString("source_url"), rs.getString("notes"),
                            rs.getString("observation_type"));
            return new LatestPopulationLookup(population);
        }, villageId)
                .stream().findFirst();
    }

    public List<VillageProfileResponse.HistoryItem> findHistory(Long villageId) {
        return findHistory(villageId, null, 0);
    }

    public List<VillageProfileResponse.HistoryItem> findHistory(Long villageId, Integer limit, int offset) {
        return findPage("""
                SELECT h.id, h.event_year, h.title, h.description, s.title AS source_title, s.url AS source_url
                FROM village_history_events h JOIN sources s ON s.id = h.source_id
                WHERE h.village_id = ? ORDER BY h.id DESC
                """, (rs, i) -> new VillageProfileResponse.HistoryItem(
                rs.getLong(1), rs.getObject(2, Integer.class), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6)), villageId, limit, offset);
    }

    public List<VillageProfileResponse.LandmarkItem> findLandmarks(Long villageId) {
        return findLandmarks(villageId, null, 0);
    }

    public List<VillageProfileResponse.LandmarkItem> findLandmarks(Long villageId, Integer limit, int offset) {
        return findPage("""
                SELECT l.id, l.name, l.category, l.description, s.title, s.url
                FROM village_landmarks l LEFT JOIN sources s ON s.id = l.source_id
                WHERE l.village_id = ? ORDER BY l.id ASC
                """, (rs, i) -> new VillageProfileResponse.LandmarkItem(
                rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6)), villageId, limit, offset);
    }

    public List<VillageProfileResponse.SourceItem> findSources(Long villageId) {
        return findSources(villageId, null, 0);
    }

    public List<VillageProfileResponse.SourceItem> findSources(Long villageId, Integer limit, int offset) {
        return findPage("""
                SELECT s.id, s.title, s.publisher, s.url, r.reference_note
                FROM village_sources r JOIN sources s ON s.id = r.source_id
                WHERE r.village_id = ? ORDER BY r.id ASC
                """, (rs, i) -> new VillageProfileResponse.SourceItem(
                rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5)), villageId, limit, offset);
    }

    public List<VillageProfileResponse.AgricultureItem> findAgriculture(Long villageId) {
        return findAgriculture(villageId, null, 0);
    }

    public List<VillageProfileResponse.AgricultureItem> findAgriculture(Long villageId, Integer limit, int offset) {
        return findPage("""
                SELECT a.id, a.item_name, a.description, s.title, s.url
                FROM village_agriculture a LEFT JOIN sources s ON s.id = a.source_id
                WHERE a.village_id = ? ORDER BY a.id
                """, (rs, i) -> new VillageProfileResponse.AgricultureItem(
                rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5)), villageId, limit, offset);
    }

    public List<VillageProfileResponse.FacilityItem> findFacilities(Long villageId) {
        return findFacilities(villageId, null, 0);
    }

    public List<VillageProfileResponse.FacilityItem> findFacilities(Long villageId, Integer limit, int offset) {
        return findPage("""
                SELECT f.id, f.facility_name, f.facility_type, f.description, s.title, s.url
                FROM village_facilities f LEFT JOIN sources s ON s.id = f.source_id
                WHERE f.village_id = ? ORDER BY f.id
                """, (rs, i) -> new VillageProfileResponse.FacilityItem(
                rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6)), villageId, limit, offset);
    }

    public List<VillageProfileResponse.CulturalHeritageItem> findCulturalHeritage(Long villageId) {
        return findCulturalHeritage(villageId, null, 0);
    }

    public List<VillageProfileResponse.CulturalHeritageItem> findCulturalHeritage(Long villageId, Integer limit, int offset) {
        return findPage("""
                SELECT ch.id, ch.heritage_type, ch.name, ch.description, s.title, s.url
                FROM village_cultural_heritage ch LEFT JOIN sources s ON s.id = ch.source_id
                WHERE ch.village_id = ? ORDER BY ch.id
                """, (rs, i) -> new VillageProfileResponse.CulturalHeritageItem(
                rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6)), villageId, limit, offset);
    }

    public List<VillageProfileResponse.ExternalId> findExternalIds(Long villageId) {
        return jdbc.query("""
                SELECT e.provider, e.external_id, s.title, s.url
                FROM locality_external_ids e JOIN sources s ON s.id = e.source_id
                WHERE e.village_id = ? ORDER BY e.provider
                """, (rs, i) -> new VillageProfileResponse.ExternalId(
                rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)), villageId);
    }

    private <T> List<T> findPage(String sql, RowMapper<T> mapper, Long villageId, Integer limit, int offset) {
        if (limit == null && offset == 0) {
            return jdbc.query(sql, mapper, villageId);
        }
        String pagedSql = sql + " LIMIT " + (limit == null ? "ALL" : "?") + " OFFSET ?";
        Object[] arguments = limit == null
                ? new Object[]{villageId, offset}
                : new Object[]{villageId, limit, offset};
        return jdbc.query(pagedSql, mapper, arguments);
    }
}
