package com.group11.qaryati.locality;

import java.util.List;
import java.util.Map;

public record ImportReport(String datasetSha256, boolean applied, boolean schemaReady,
        int processed, int newLocalities, int matchedLocalities, int updatedRecords,
        int skippedRecords, int ambiguousMatches, int validationErrors,
        int populationRecords, int geographicRecords, int sourceReferences,
        Map<String, Long> types, Map<String, Long> statuses, List<Row> rows) {
    public boolean ready() { return validationErrors == 0 && ambiguousMatches == 0; }
    public record Row(String key, String nameAr, String action, Long existingId,
                      List<String> changes, List<String> issues) { }
}
