package com.group11.qaryati.village.map;

import com.group11.qaryati.locality.GeographicRegion;
import com.group11.qaryati.common.InputSanitizer;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.config.CacheConfig;
import com.group11.qaryati.village.NameSearch;
import com.group11.qaryati.village.map.VillageMapDtos.LocationSource;
import com.group11.qaryati.village.map.VillageMapDtos.MapResponse;
import com.group11.qaryati.village.map.VillageMapDtos.MapVillage;
import com.group11.qaryati.village.map.VillageMapDtos.NearbyResponse;
import com.group11.qaryati.village.map.VillageMapDtos.NearbyVillage;
import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class VillageMapService {
    private static final String REGION_SQL =
            "COALESCE(m.geographic_region, qaryati_geographic_region(v.governorate, NULL, v.id))";
    private static final String LOCATION_JOIN = """
            LEFT JOIN village_location_sources l ON l.village_id = v.id
                 AND l.latitude = v.latitude AND l.longitude = v.longitude
            """;

    public record Coverage(long total, long located, List<String> governorates, List<String> historicalDistricts) { }

    public Coverage coverage(String geographicRegion) {
        String region = GeographicRegion.filter(geographicRegion);
        String sql = """
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE v.latitude IS NOT NULL AND v.longitude IS NOT NULL) AS located,
                       array_agg(DISTINCT v.governorate ORDER BY v.governorate)
                           FILTER (WHERE nullif(trim(v.governorate),'') IS NOT NULL) AS governors,
                       array_agg(DISTINCT m.historical_district ORDER BY m.historical_district)
                           FILTER (WHERE nullif(trim(m.historical_district),'') IS NOT NULL) AS districts
                FROM villages v LEFT JOIN locality_metadata m ON m.village_id = v.id
                """;
        if (!region.isEmpty()) sql += " WHERE " + REGION_SQL + " = ?";
        return jdbc.queryForObject(sql, (rs, _) -> new Coverage(rs.getLong("total"), rs.getLong("located"),
                textArray(rs.getArray("governors")), textArray(rs.getArray("districts"))),
                region.isEmpty() ? new Object[0] : new Object[]{region});
    }

    private static List<String> textArray(java.sql.Array values) throws java.sql.SQLException {
        if (values == null) return List.of();
        try { return List.of((String[]) values.getArray()); }
        finally { values.free(); }
    }
    static final double MAX_RADIUS_KM = 200;

    // A citation applies only while the published coordinates still equal the cited ones.
    private static final String SELECT_VILLAGES = """
            SELECT v.id, v.name_ar, v.name_en, v.governorate, v.latitude, v.longitude,
                   s.title, s.publisher, s.url, l.retrieved_on, l.verification_note, l.verified, l.location_kind,
                   m.locality_type, coalesce(m.historical_status,'UNKNOWN') AS historical_status,
                   m.historical_district, m.verified_on, %s AS geographic_region
            FROM villages v
            LEFT JOIN locality_metadata m ON m.village_id=v.id
            %s
            LEFT JOIN sources s ON s.id = l.source_id
            """.formatted(REGION_SQL, LOCATION_JOIN);

    private final JdbcTemplate jdbc;

    public VillageMapService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public MapResponse getMapVillages(String name, String governorate) {
        return getMapVillages(name, governorate, "", "", "", 1000, 0, null, null, null, null);
    }

    public MapResponse getMapVillages(String name, String governorate, String localityType,
            String historicalStatus, String historicalDistrict, int limit, int offset) {
        return getMapVillages(name, governorate, localityType, historicalStatus, historicalDistrict,
                limit, offset, null, null, null, null);
    }

    @Cacheable(
            cacheNames = CacheConfig.MAP_DEFAULT,
            key = "'default'",
            condition = "@cacheGuard.shouldCache()"
                    + " && (#name == null || #name.isEmpty())"
                    + " && (#governorate == null || #governorate.isEmpty())"
                    + " && (#localityType == null || #localityType.isEmpty())"
                    + " && (#historicalStatus == null || #historicalStatus.isEmpty())"
                    + " && (#historicalDistrict == null || #historicalDistrict.isEmpty())"
                    + " && #minLat == null && #maxLat == null && #minLon == null && #maxLon == null"
                    + " && #limit == 1000 && #offset == 0")
    public MapResponse getMapVillages(String name, String governorate, String localityType,
            String historicalStatus, String historicalDistrict, int limit, int offset,
            Double minLat, Double maxLat, Double minLon, Double maxLon) {
        return getMapVillages(name, governorate, localityType, historicalStatus, historicalDistrict,
                limit, offset, minLat, maxLat, minLon, maxLon, "");
    }

    public MapResponse getMapVillages(String name, String governorate, String localityType,
            String historicalStatus, String historicalDistrict, int limit, int offset,
            Double minLat, Double maxLat, Double minLon, Double maxLon, String geographicRegion) {
        String coverage = GeographicRegion.filter(geographicRegion);
        localityType = clean(localityType).toUpperCase(java.util.Locale.ROOT);
        historicalStatus = clean(historicalStatus).toUpperCase(java.util.Locale.ROOT);
        com.group11.qaryati.village.VillageService.validateClassification(localityType, historicalStatus);
        if (limit < 1 || limit > 1000 || offset < 0) {
            throw new ValidationException("Invalid map pagination");
        }
        validateBoundingBox(minLat, maxLat, minLon, maxLon);

        String search = NameSearch.cleanDiscoveryFilter(name, 180, "name");
        String filter = NameSearch.cleanDiscoveryFilter(governorate, 100, "governorate");
        String district = NameSearch.cleanDiscoveryFilter(historicalDistrict, 100, "historicalDistrict");
        String normalized = NameSearch.normalize(search);
        if (!search.isEmpty() && normalized.isEmpty()) {
            return new MapResponse(List.of(), 0, 0, listGovernorates(), false, offset, limit);
        }

        StringBuilder where = new StringBuilder("""
                WHERE 1=1
                """);
        List<Object> args = new ArrayList<>();
        if (!coverage.isEmpty()) {
            where.append(" AND ").append(REGION_SQL).append(" = ?");
            args.add(coverage);
        }
        if (!search.isEmpty()) {
            String pattern = "%" + normalized.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            where.append(' ').append("""
                    AND v.id IN (
                        SELECT id FROM villages WHERE qaryati_search_normalize(name_ar) LIKE ? ESCAPE '\\'
                        UNION
                        SELECT id FROM villages WHERE qaryati_search_normalize(name_en) LIKE ? ESCAPE '\\'
                        UNION
                        SELECT village_id FROM village_names WHERE qaryati_search_normalize(name) LIKE ? ESCAPE '\\'
                    )
                    """);
            args.add(pattern);
            args.add(pattern);
            args.add(pattern);
        }
        if (!filter.isEmpty()) {
            where.append(" AND qaryati_region_key(v.governorate) = qaryati_region_key(?)");
            args.add(filter);
        }
        if (!localityType.isEmpty()) {
            where.append(" AND m.locality_type = ?");
            args.add(localityType);
        }
        if (!historicalStatus.isEmpty()) {
            where.append(" AND coalesce(m.historical_status, 'UNKNOWN') = ?");
            args.add(historicalStatus);
        }
        if (!district.isEmpty()) {
            where.append(" AND qaryati_region_key(m.historical_district) = qaryati_region_key(?)");
            args.add(district);
        }
        if (minLat != null && maxLat != null) {
            where.append(" AND l.verified IS TRUE AND v.latitude BETWEEN ? AND ?");
            args.add(minLat);
            args.add(maxLat);
        }
        if (minLon != null && maxLon != null) {
            where.append(" AND l.verified IS TRUE AND v.longitude BETWEEN ? AND ?");
            args.add(minLon);
            args.add(maxLon);
        }

        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(limit);
        pageArgs.add(offset);
        List<MapVillage> villages = jdbc.query(
                SELECT_VILLAGES + where + " ORDER BY v.name_ar, v.id LIMIT ? OFFSET ?",
                VILLAGE_MAPPER,
                pageArgs.toArray());
        int[] counts = jdbc.queryForObject(
                "SELECT count(*) AS total, count(*) FILTER (WHERE l.verified IS TRUE) AS located "
                        + "FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id "
                        + LOCATION_JOIN + where,
                (rs, i) -> new int[]{rs.getInt(1), rs.getInt(2)},
                args.toArray());
        return new MapResponse(villages, counts[0], counts[1], listGovernorates(),
                offset + villages.size() < counts[0], offset, limit);
    }

    private List<String> listGovernorates() {
        // Always the complete list, so narrowing a search cannot remove a filter option.
        return jdbc.queryForList(
                "SELECT DISTINCT governorate FROM villages WHERE governorate IS NOT NULL ORDER BY governorate", String.class);
    }

    public NearbyResponse getNearbyVillages(Long villageId, double radiusKm) {
        // Written so that NaN, which fails every comparison, is rejected too.
        if (!(radiusKm > 0 && radiusKm <= MAX_RADIUS_KM)) {
            throw new ValidationException("radiusKm must be greater than 0 and at most 200");
        }
        MapVillage origin = jdbc.query(SELECT_VILLAGES + " WHERE v.id = ?", VILLAGE_MAPPER, villageId)
                .stream().findFirst().orElseThrow(() ->
                        new ResourceNotFoundException("Village not found"));
        if (!origin.locationAvailable()) {
            return new NearbyResponse(origin, radiusKm, false, List.of());
        }
        double latitude = origin.latitude().doubleValue();
        double longitude = origin.longitude().doubleValue();
        double minLat = Math.max(-90.0, latitude - radiusKm / 110.0);
        double maxLat = Math.min(90.0, latitude + radiusKm / 110.0);
        double lonRange = Math.min(180.0, radiusKm / (111.0 * Math.max(0.001, Math.cos(Math.toRadians(latitude)))));

        String lonPredicate;
        double lonBoundA;
        double lonBoundB;
        if (longitude - lonRange < -180.0) {
            lonPredicate = "(v.longitude >= ? OR v.longitude <= ?)";
            lonBoundA = longitude - lonRange + 360.0;
            lonBoundB = longitude + lonRange;
        } else if (longitude + lonRange > 180.0) {
            lonPredicate = "(v.longitude >= ? OR v.longitude <= ?)";
            lonBoundA = longitude - lonRange;
            lonBoundB = longitude + lonRange - 360.0;
        } else {
            // Plain BETWEEN allows PostgreSQL to use idx_locality_coordinates cleanly.
            lonPredicate = "v.longitude BETWEEN ? AND ?";
            lonBoundA = longitude - lonRange;
            lonBoundB = longitude + lonRange;
        }

        String sql = """
                SELECT * FROM (
                    SELECT v.id, v.name_ar, v.name_en, v.governorate, v.latitude, v.longitude,
                           s.title, s.publisher, s.url, l.retrieved_on, l.verification_note, l.verified, l.location_kind,
                           m.locality_type, coalesce(m.historical_status,'UNKNOWN') AS historical_status, m.historical_district,
                           6371.0088 * 2 * asin(sqrt(least(1.0,
                               power(sin(radians(v.latitude - ?) / 2), 2)
                               + cos(radians(?)) * cos(radians(v.latitude)) * power(sin(radians(v.longitude - ?) / 2), 2)))) AS distance_km
                    FROM villages v
                    LEFT JOIN locality_metadata m ON m.village_id = v.id
                    LEFT JOIN village_location_sources l ON l.village_id = v.id
                         AND l.latitude = v.latitude AND l.longitude = v.longitude
                    LEFT JOIN sources s ON s.id = l.source_id
                    WHERE v.id <> ?
                      AND l.verified IS TRUE
                      AND v.latitude BETWEEN ? AND ?
                      AND\s""" + lonPredicate + """
                ) candidates
                WHERE candidates.distance_km <= ?
                ORDER BY candidates.distance_km, candidates.id
                LIMIT 200
                """;

        List<NearbyVillage> nearby = jdbc.query(sql, (rs, i) -> {
            long id = rs.getLong("id");
            BigDecimal lat = rs.getBigDecimal("latitude");
            BigDecimal lon = rs.getBigDecimal("longitude");
            double roundedKm = Math.round(rs.getDouble("distance_km") * 100.0) / 100.0;
            return new NearbyVillage(id, rs.getString("name_ar"), rs.getString("name_en"),
                    rs.getString("governorate"), lat, lon, "/village.html?id=" + id, roundedKm);
        }, latitude, latitude, longitude, villageId, minLat, maxLat, lonBoundA, lonBoundB, radiusKm);

        return new NearbyResponse(origin, radiusKm, true, nearby);
    }

    public Optional<LocationSource> getLocationSource(Long villageId) {
        return jdbc.query(SELECT_VILLAGES + " WHERE v.id = ?", (row, _) -> readLocationSource(row), villageId)
                .stream().filter(java.util.Objects::nonNull).findFirst();
    }

    private static void validateBoundingBox(Double minLat, Double maxLat, Double minLon, Double maxLon) {
        if ((minLat == null) != (maxLat == null) || (minLon == null) != (maxLon == null)) {
            throw new ValidationException("Both minimum and maximum coordinate bounds are required");
        }
        if (minLat != null) {
            if (!Double.isFinite(minLat) || !Double.isFinite(maxLat)
                    || minLat < -90.0 || maxLat > 90.0 || minLat > maxLat) {
                throw new ValidationException("Invalid latitude bounds");
            }
        }
        if (minLon != null) {
            if (!Double.isFinite(minLon) || !Double.isFinite(maxLon)
                    || minLon < -180.0 || maxLon > 180.0 || minLon > maxLon) {
                throw new ValidationException("Invalid longitude bounds");
            }
        }
    }

    private static String clean(String value) {
        return InputSanitizer.trimOrEmpty(value);
    }

    private static final RowMapper<MapVillage> VILLAGE_MAPPER = (rs, _) -> {
        long id = rs.getLong("id");
        BigDecimal latitude = rs.getBigDecimal("latitude");
        BigDecimal longitude = rs.getBigDecimal("longitude");
        LocationSource source = readLocationSource(rs);
        boolean located = latitude != null && longitude != null && source != null && source.verified();
        Date verifiedOn = rs.getDate("verified_on");
        return new MapVillage(id, rs.getString("name_ar"), rs.getString("name_en"),
                rs.getString("governorate"), located, located ? latitude : null,
                located ? longitude : null, "/village.html?id=" + id, located ? source : null,
                rs.getString("locality_type"), rs.getString("historical_status"), rs.getString("historical_district"),
                rs.getString("geographic_region"), verifiedOn == null ? null : verifiedOn.toLocalDate());
    };

    private static LocationSource readLocationSource(java.sql.ResultSet row) throws java.sql.SQLException {
        if (row.getString("title") == null) return null;
        Date retrievedOn = row.getDate("retrieved_on");
        return new LocationSource(row.getString("title"), row.getString("publisher"), row.getString("url"),
                retrievedOn == null ? null : retrievedOn.toLocalDate(), row.getString("verification_note"),
                row.getBoolean("verified"), row.getString("location_kind"));
    }
}
