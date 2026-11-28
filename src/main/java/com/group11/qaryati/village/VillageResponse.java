
package com.group11.qaryati.village;

public record VillageResponse(
        Long id,
        String nameAr,
        String nameEn,
        String governorate,
        String localityType,
        String historicalStatus,
        String historicalDistrict,
        String geographicRegion,
        java.time.LocalDate verifiedOn
) {
}
