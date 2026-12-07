package com.group11.qaryati.export;

import java.math.BigDecimal;
import java.util.List;

public final class LocalityExportDtos {
    private LocalityExportDtos() { }

    public record ExportPage(int count, int limit, int offset, boolean hasMore,
            List<String> categories, List<Locality> data) { }

    public record Locality(long id, String nameAr, String nameEn, String governorate,
            String localityType, String historicalStatus, String historicalDistrict,
            String geographicRegion, boolean locationAvailable, BigDecimal latitude,
            BigDecimal longitude, LocationSource locationSource, List<Name> names,
            List<Population> population, List<History> history, List<Source> sources) { }

    public record LocationSource(String title, String publisher, String url) { }
    public record Name(long id, String name, String languageCode, String nameKind,
            String sourceTitle, String sourceUrl) { }
    public record Population(long id, long populationCount, int referenceYear, String observationType,
            String notes, String sourceTitle, String sourcePublisher, String sourceUrl) { }
    public record History(long id, Integer eventYear, String title, String description,
            String sourceTitle, String sourcePublisher, String sourceUrl) { }
    public record Source(String title, String publisher, String url, String referenceNote) { }
}
