package com.group11.qaryati.locality;

import java.math.BigDecimal;
import java.util.List;

/** Versioned, offline input contract. No network requests are made during import. */
public record ImportDataset(int schemaVersion, String title, List<SourceInput> sources,
                            List<LocalityInput> localities) {
    public record SourceInput(String key, String title, String publisher, String url,
                              String retrievedOn, String license) { }
    public record ExternalId(String provider, String value, String source) { }
    public record Alias(String name, String language, String source) { }
    public record Coordinates(BigDecimal latitude, BigDecimal longitude, String source,
                              boolean verified, String kind, String note) { }
    public record Population(Long count, Integer year, String type, String source, String notes) { }
    public record History(Integer year, String title, String description, String source) { }
    public record LocalityInput(String key, String nameAr, String nameEn, String governorate,
            String historicalDistrict, String localityType, String historicalStatus,
            String verifiedOn, String identitySource, String classificationSource,
            List<ExternalId> externalIds, List<Alias> aliases, Coordinates coordinates,
            List<Population> population, List<History> history, String geographicRegion,
            String locationDescription, List<ReviewedPhoto> photos, List<ReviewedProfileFact> facts) { }
}
