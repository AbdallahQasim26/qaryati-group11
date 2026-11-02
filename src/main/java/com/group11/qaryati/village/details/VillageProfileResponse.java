package com.group11.qaryati.village.details;

import java.util.List;

public record VillageProfileResponse(
        Long id,
        String nameAr,
        String nameEn,
        String governorate,
        List<NameItem> names,
        List<PopulationItem> population,
        List<HistoryItem> history,
        List<LandmarkItem> landmarks,
        List<SourceItem> sources,
        java.math.BigDecimal latitude, java.math.BigDecimal longitude,
        String locationDescription, String nameOrigin,
        List<AgricultureItem> agriculture, List<FacilityItem> facilities, String revision,
        com.group11.qaryati.village.map.VillageMapDtos.LocationSource locationSource,
        String localityType, String historicalStatus, String historicalDistrict,
        java.time.LocalDate verifiedOn, List<ExternalId> externalIds, LocalitySources localitySources) {

    public record ExternalId(String provider, String value, String sourceTitle, String sourceUrl) { }
    public record FactSource(String title,String url) { }
    public record LocalitySources(FactSource identity,FactSource classification) { }

    public record AgricultureItem(Long id, String itemName, String description,
                                  String sourceTitle, String sourceUrl) { }

    public record FacilityItem(Long id, String facilityName, String facilityType,
                               String description, String sourceTitle, String sourceUrl) { }

    public record NameItem(Long id, String name, String languageCode, String nameKind,
                           String sourceTitle,String sourceUrl) { }

    public record PopulationItem(Long id, Long populationCount, Integer referenceYear,
                                 String sourceTitle, String sourceUrl, String notes, String observationType) { }

    public record HistoryItem(Long id, Integer eventYear, String title, String description,
                              String sourceTitle, String sourceUrl) { }

    public record LandmarkItem(Long id, String name, String category, String description,
                               String sourceTitle, String sourceUrl) { }

    public record SourceItem(Long id, String title, String publisher,
                             String url, String referenceNote) { }
}
