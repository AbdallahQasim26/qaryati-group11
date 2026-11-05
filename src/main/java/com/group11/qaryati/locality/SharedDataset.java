package com.group11.qaryati.locality;

import java.util.List;
import java.util.Map;

/** Portable public rows; foreign keys are UUID references, never local database IDs. */
public record SharedDataset(int schemaVersion,String kind,List<Row> records) {
    public record Row(String key,String entity,Map<String,Object> values,List<String> ancestors) { }
    public record Change(String entity,String key,String action,String reason) { }
    public record Report(String datasetSha256,boolean applied,boolean ready,List<Change> changes) { }
}
