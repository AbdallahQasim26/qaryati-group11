package com.group11.qaryati.export;

import com.group11.qaryati.export.LocalityExportDtos.ExportPage;
import com.group11.qaryati.export.LocalityExportDtos.Locality;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

final class LocalityExportCsvWriter {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    void write(ExportPage page, OutputStream output) throws IOException {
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

        Writer csv = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
        csv.write('\uFEFF');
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
        csv.flush();
    }

    private record JsonCell(Object value) { }

    private static JsonCell json(Object value) {
        return new JsonCell(value);
    }

    private static String safe(String value) {
        if (value == null) return "";
        String leadingTrimmed = value.stripLeading();
        if (!leadingTrimmed.isEmpty() && "=+-@".indexOf(leadingTrimmed.charAt(0)) >= 0) {
            return "'" + value;
        }
        return value;
    }

    private static void appendRow(Writer csv, List<?> values) throws IOException {
        var quoted = new CsvCellWriter(csv);
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) csv.write(',');
            Object value = values.get(index);
            csv.write('"');
            if (value instanceof JsonCell cell) {
                if (cell.value() != null) JSON.writeValue(quoted, cell.value());
            } else if (value != null) {
                quoted.write(value.toString());
            }
            csv.write('"');
        }
        csv.write("\r\n");
    }

    /** Quotes JSON as it is serialized, without building a second in-memory copy of a cell. */
    private static final class CsvCellWriter extends Writer {
        private final Writer csv;

        private CsvCellWriter(Writer csv) {
            this.csv = csv;
        }

        @Override
        public void write(char[] chars, int offset, int length) throws IOException {
            int start = offset;
            for (int i = offset; i < offset + length; i++) {
                if (chars[i] == '"') {
                    csv.write(chars, start, i - start + 1);
                    csv.write('"');
                    start = i + 1;
                }
            }
            csv.write(chars, start, offset + length - start);
        }

        @Override
        public void flush() { }

        @Override
        public void close() { }
    }
}
