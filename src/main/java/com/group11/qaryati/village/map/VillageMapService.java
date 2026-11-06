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

    // A citation applies only while the published coordinates still equal the cited ones.
    private static final String SELECT_VILLAGES = """
            SELECT v.id, v.name_ar, v.name_en, v.governorate, v.latitude, v.longitude,
                   s.title, s.publisher, s.url, l.retrieved_on, l.verification_note, l.verified, l.location_kind,
                   m.locality_type, coalesce(m.historical_status,'UNKNOWN') AS historical_status, m.historical_district
            FROM villages v
            LEFT JOIN locality_metadata m ON m.village_id=v.id
            LEFT JOIN village_location_sources l ON l.village_id = v.id
                 AND l.latitude = v.latitude AND l.longitude = v.longitude
            LEFT JOIN sources s ON s.id = l.source_id
            """;

    private final JdbcTemplate jdbc;

    public VillageMapService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public MapResponse getMapVillages(String name, String governorate) {
        return getMapVillages(name,governorate,"","","",1000,0);
    }

    public MapResponse getMapVillages(String name, String governorate, String localityType,
            String historicalStatus, String historicalDistrict, int limit, int offset) {
        localityType=clean(localityType).toUpperCase(java.util.Locale.ROOT);
        historicalStatus=clean(historicalStatus).toUpperCase(java.util.Locale.ROOT);
        com.group11.qaryati.village.VillageService.validateClassification(localityType,historicalStatus);
        if(limit<1 || limit>1000 || offset<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid map pagination");
        String search = com.group11.qaryati.village.NameSearch.clean(name,180,"name");
        String normalized=com.group11.qaryati.village.NameSearch.normalize(search);
        if(!search.isEmpty() && normalized.isEmpty()) normalized="\uFFFF";
        String pattern = "%" + normalized.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String filter = com.group11.qaryati.village.NameSearch.clean(governorate,100,"governorate");
        String district = com.group11.qaryati.village.NameSearch.clean(historicalDistrict,100,"historicalDistrict");
        String where = """
                WHERE (? = ''
                    OR qaryati_search_normalize(v.name_ar) LIKE ? ESCAPE '\\'
                    OR qaryati_search_normalize(v.name_en) LIKE ? ESCAPE '\\'
                    OR EXISTS (SELECT 1 FROM village_names n WHERE n.village_id=v.id AND qaryati_search_normalize(n.name) LIKE ? ESCAPE '\\'))
                AND (? = '' OR qaryati_region_key(v.governorate) = qaryati_region_key(?))
                AND (? = '' OR m.locality_type=?)
                AND (? = '' OR coalesce(m.historical_status,'UNKNOWN')=?)
                AND (? = '' OR qaryati_region_key(m.historical_district)=qaryati_region_key(?))
                """;
        Object[] args={search,pattern,pattern,pattern,filter,filter,clean(localityType),clean(localityType),clean(historicalStatus),clean(historicalStatus),district,district};
        var parameters=new java.util.ArrayList<Object>(java.util.Arrays.asList(args)); parameters.add(limit); parameters.add(offset);
        List<MapVillage> villages = jdbc.query(SELECT_VILLAGES+where+" ORDER BY v.name_ar,v.id LIMIT ? OFFSET ?",VILLAGE_MAPPER,parameters.toArray());
        int[] counts=jdbc.queryForObject("SELECT count(*) AS total,count(*) FILTER (WHERE v.latitude IS NOT NULL AND v.longitude IS NOT NULL) AS located FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id "+where,
                (rs,i)->new int[]{rs.getInt(1),rs.getInt(2)},args);
        // Always the complete list, so narrowing a search cannot remove a filter option.
        List<String> governorates = jdbc.queryForList(
                "SELECT DISTINCT governorate FROM villages WHERE governorate IS NOT NULL ORDER BY governorate", String.class);
        return new MapResponse(villages, counts[0], counts[1], governorates,offset+villages.size()<counts[0],offset,limit);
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
        // Bound candidates in SQL and calculate the radius in PostgreSQL; never load every place.
        double latRange=radiusKm/110.0;
        double lonRange=Math.min(180,radiusKm/(111.0*Math.max(0.001,Math.cos(Math.toRadians(latitude)))));
        List<MapVillage> others = jdbc.query(SELECT_VILLAGES + """
                WHERE v.id <> ? AND v.latitude BETWEEN ? AND ?
                  AND (abs(v.longitude-?)<=? OR 360-abs(v.longitude-?)<=?)
                  AND 6371.0088*2*asin(sqrt(least(1.0,
                    power(sin(radians(v.latitude-?)/2),2)+cos(radians(?))*cos(radians(v.latitude))*power(sin(radians(v.longitude-?)/2),2)))) <= ?
                ORDER BY power(v.latitude-?,2)+power((v.longitude-?)*cos(radians(?)),2),v.id LIMIT 200
                """, VILLAGE_MAPPER,villageId,latitude-latRange,latitude+latRange,longitude,lonRange,longitude,lonRange,latitude,latitude,longitude,radiusKm,latitude,longitude,latitude);
        record Candidate(MapVillage village, double distanceKm) { }
        List<NearbyVillage> nearby = others.stream()
                .map(v -> new Candidate(v, GeoDistance.haversineKm(latitude, longitude,
                        v.latitude().doubleValue(), v.longitude().doubleValue())))
                .filter(c -> c.distanceKm() <= radiusKm)
                .sorted(Comparator.comparingDouble((Candidate candidate) -> candidate.distanceKm())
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
                .findFirst().map(village -> village.locationSource());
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
                retrievedOn == null ? null : retrievedOn.toLocalDate(), rs.getString("verification_note"),rs.getBoolean("verified"),rs.getString("location_kind"));
        return new MapVillage(id, rs.getString("name_ar"), rs.getString("name_en"),
                rs.getString("governorate"), located, located ? latitude : null,
                located ? longitude : null, "/village.html?id=" + id, source,
                rs.getString("locality_type"),rs.getString("historical_status"),rs.getString("historical_district"));
    };
}
