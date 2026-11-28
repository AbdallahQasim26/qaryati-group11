package com.group11.qaryati.village.map;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class VillageMapDtos {
    private VillageMapDtos() { }

    public record LocationSource(String title, String publisher, String url,
            LocalDate retrievedOn, String note, boolean verified, String kind) { }

    /** Latitude and longitude are both null unless locationAvailable is true. */
    public record MapVillage(Long id, String nameAr, String nameEn, String governorate,
            boolean locationAvailable, BigDecimal latitude, BigDecimal longitude,
            String profileUrl, LocationSource locationSource,
            String localityType, String historicalStatus, String historicalDistrict,
            String geographicRegion, LocalDate verifiedOn) { }

    public record MapResponse(List<MapVillage> villages, int total, int locatedCount,
            List<String> governorates, boolean truncated, int offset, int limit) { }

    public record NearbyVillage(Long id, String nameAr, String nameEn, String governorate,
            BigDecimal latitude, BigDecimal longitude, String profileUrl, double distanceKm) { }

    public record NearbyResponse(MapVillage origin, double radiusKm, boolean locationAvailable,
            List<NearbyVillage> villages) { }
}
