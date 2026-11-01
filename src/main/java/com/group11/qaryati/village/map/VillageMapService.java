package com.group11.qaryati.village.map;

import com.group11.qaryati.village.map.VillageMapDtos.LocationSource;
import com.group11.qaryati.village.map.VillageMapDtos.MapResponse;
import com.group11.qaryati.village.map.VillageMapDtos.MapVillage;
import com.group11.qaryati.village.map.VillageMapDtos.NearbyResponse;
import com.group11.qaryati.village.map.VillageMapDtos.NearbyVillage;
import java.math.BigDecimal;
import java.sql.Date;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class VillageMapService {
    static final double MAX_RADIUS_KM = 200;

    // Unifies alef forms, alef maqsura and ta marbuta, so دير إستيا finds دير استيا.
    private static final String ARABIC_FORMS = "'أإآىة', 'ااايه'";

    // A citation applies only while the published coordinates still equal the cited ones.
    private static final String SELECT_VILLAGES = """
            SELECT v.id, v.name_ar, v.name_en, v.governorate, v.latitude, v.longitude,
                   s.title, s.publisher, s.url, l.retrieved_on, l.verification_note
            FROM villages v
            LEFT JOIN village_location_sources l ON l.village_id = v.id
                 AND l.latitude = v.latitude AND l.longitude = v.longitude
            LEFT JOIN sources s ON s.id = l.source_id
            """;

    private final JdbcTemplate jdbc;

    public VillageMapService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public MapResponse getMapVillages(String name, String governorate) {
        String search = clean(name);
        String pattern = "%" + search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String filter = clean(governorate);
        List<MapVillage> villages = jdbc.query(SELECT_VILLAGES + """
                WHERE (? = ''
                    OR translate(lower(v.name_ar), %1$s) LIKE translate(lower(?), %1$s) ESCAPE '\\'
                    OR translate(lower(v.name_en), %1$s) LIKE translate(lower(?), %1$s) ESCAPE '\\')
                AND (? = '' OR lower(v.governorate) = lower(?))
                ORDER BY v.name_ar, v.id
                """.formatted(ARABIC_FORMS), VILLAGE_MAPPER, search, pattern, pattern, filter, filter);
        // Always the complete list, so narrowing a search cannot remove a filter option.
        List<String> governorates = jdbc.queryForList(
                "SELECT DISTINCT governorate FROM villages ORDER BY governorate", String.class);
        int located = (int) villages.stream().filter(MapVillage::locationAvailable).count();
        return new MapResponse(villages, villages.size(), located, governorates);
    }

    public NearbyResponse getNearbyVillages(Long villageId, double radiusKm) {
        // Written so that NaN, which fails every comparison, is rejected too.
        if (!(radiusKm > 0 && radiusKm <= MAX_RADIUS_KM)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "radiusKm must be greater than 0 and at most 200");
        }
        MapVillage origin = jdbc.query(SELECT_VILLAGES + " WHERE v.id = ?", VILLAGE_MAPPER, villageId)
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Village not found"));
        if (!origin.locationAvailable()) {
            return new NearbyResponse(origin, radiusKm, false, List.of());
        }
        double latitude = origin.latitude().doubleValue();
        double longitude = origin.longitude().doubleValue();
        List<MapVillage> others = jdbc.query(SELECT_VILLAGES
                + " WHERE v.id <> ? AND v.latitude IS NOT NULL AND v.longitude IS NOT NULL",
                VILLAGE_MAPPER, villageId);
        record Candidate(MapVillage village, double distanceKm) { }
        List<NearbyVillage> nearby = others.stream()
                .map(v -> new Candidate(v, GeoDistance.haversineKm(latitude, longitude,
                        v.latitude().doubleValue(), v.longitude().doubleValue())))
                .filter(c -> c.distanceKm() <= radiusKm)
                .sorted(Comparator.comparingDouble(Candidate::distanceKm)
                        .thenComparing(c -> c.village().id()))
                .map(c -> new NearbyVillage(c.village().id(), c.village().nameAr(),
                        c.village().nameEn(), c.village().governorate(), c.village().latitude(),
                        c.village().longitude(), c.village().profileUrl(),
                        Math.round(c.distanceKm() * 100) / 100.0))
                .toList();
        return new NearbyResponse(origin, radiusKm, true, nearby);
    }

    public Optional<LocationSource> getLocationSource(Long villageId) {
        return jdbc.query(SELECT_VILLAGES + " WHERE v.id = ?", VILLAGE_MAPPER, villageId).stream()
                .findFirst().map(MapVillage::locationSource);
    }

    /** PostgreSQL rejects NUL in text parameters; it can never match a stored value anyway. */
    private static String clean(String value) {
        return value == null ? "" : value.replace("\u0000", "").trim();
    }

    private static final RowMapper<MapVillage> VILLAGE_MAPPER = (rs, i) -> {
        long id = rs.getLong("id");
        BigDecimal latitude = rs.getBigDecimal("latitude");
        BigDecimal longitude = rs.getBigDecimal("longitude");
        // The review form accepts each coordinate separately. Half a location is not a location.
        boolean located = latitude != null && longitude != null;
        Date retrievedOn = rs.getDate("retrieved_on");
        LocationSource source = rs.getString("title") == null ? null : new LocationSource(
                rs.getString("title"), rs.getString("publisher"), rs.getString("url"),
                retrievedOn == null ? null : retrievedOn.toLocalDate(), rs.getString("verification_note"));
        return new MapVillage(id, rs.getString("name_ar"), rs.getString("name_en"),
                rs.getString("governorate"), located, located ? latitude : null,
                located ? longitude : null, "/village.html?id=" + id, source);
    };
}
