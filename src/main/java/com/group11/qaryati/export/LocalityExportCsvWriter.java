package com.group11.qaryati.export;

import com.group11.qaryati.export.LocalityExportDtos.ExportPage;
import com.group11.qaryati.export.LocalityExportDtos.Locality;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

final class LocalityExportCsvWriter {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    byte[] write(ExportPage page) {
        List<String> columns = new ArrayList<>(List.of("id", "name_ar", "name_en", "governorate",
                "locality_type", "historical_status", "historical_district", "geographic_region",
                "location_available", "latitude", "longitude", "location_source"));
        for (String category : page.categories()) {
            switch (category) {
                case "names" -> columns.add("names");
                case "population" -> columns.add("population");
                case "history" -> columns.add("history");
                case "sources" -> columns.add("sources");
                default -> { }
            }
        }

        StringBuilder csv = new StringBuilder("\uFEFF");
        appendRow(csv, columns);
        for (Locality locality : page.data()) {
            List<Object> values = new ArrayList<>(List.of(locality.id(), safe(locality.nameAr()),
                    safe(locality.nameEn()), safe(locality.governorate()), safe(locality.localityType()),
                    safe(locality.historicalStatus()), safe(locality.historicalDistrict()),
                    safe(locality.geographicRegion()), locality.locationAvailable(),
                    locality.latitude() == null ? "" : locality.latitude(),
                    locality.longitude() == null ? "" : locality.longitude(),
                    json(locality.locationSource())));
            for (String category : page.categories()) {
                switch (category) {
                    case "names" -> values.add(json(locality.names()));
                    case "population" -> values.add(json(locality.population()));
                    case "history" -> values.add(json(locality.history()));
                    case "sources" -> values.add(json(locality.sources()));
                    default -> { }
                }
            }
            appendRow(csv, values);
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String json(Object value) {
        if (value == null) return "";
        try {
            return JSON.writeValueAsString(value);
        } catch (RuntimeException ex) {
            throw new IllegalStateException("Could not serialize CSV export field", ex);
        }
    }

    private static String safe(String value) {
        if (value == null) return "";
        String leadingTrimmed = value.stripLeading();
        if (!leadingTrimmed.isEmpty() && "=+-@".indexOf(leadingTrimmed.charAt(0)) >= 0) {
            return "'" + value;
        }
        return value;
    }

    private static void appendRow(StringBuilder csv, List<?> values) {
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) csv.append(',');
            Object value = values.get(index);
            csv.append('"').append(value == null ? "" : value.toString().replace("\"", "\"\""))
                    .append('"');
        }
        csv.append("\r\n");
    }
}
