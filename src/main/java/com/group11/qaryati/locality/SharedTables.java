package com.group11.qaryati.locality;

import java.util.*;

/** Server-owned SQL identifiers and fields. Private tables cannot enter this protocol. */
final class SharedTables {
    record Table(String name,List<String> keys,List<String> columns,Map<String,String> references,Set<String> required) { }
    static final List<Table> ALL=List.of(
        table("sources","id","title publisher url published_year","","title"),
        table("villages","id","name_ar name_en governorate latitude longitude location_description name_origin","","name_ar"),
        table("source_metadata","source_id","source_id retrieved_on license","source_id:sources","source_id retrieved_on license"),
        table("locality_metadata","village_id","village_id locality_type historical_status historical_district verified_on identity_source_id classification_source_id geographic_region",
            "village_id:villages identity_source_id:sources classification_source_id:sources","village_id historical_status verified_on identity_source_id"),
        table("locality_external_ids","provider external_id","village_id provider external_id source_id","village_id:villages source_id:sources","village_id provider external_id source_id"),
        table("village_location_sources","village_id","village_id latitude longitude source_id retrieved_on verification_note verified location_kind","village_id:villages source_id:sources","village_id latitude longitude source_id retrieved_on verified location_kind"),
        table("village_names","id","village_id name language_code name_kind source_id","village_id:villages source_id:sources","village_id name language_code name_kind"),
        table("village_population","id","village_id population_count reference_year source_id notes observation_type","village_id:villages source_id:sources","village_id population_count reference_year source_id observation_type"),
        table("village_history_events","id","village_id event_year title description source_id","village_id:villages source_id:sources","village_id title source_id"),
        table("village_landmarks","id","village_id name category description source_id","village_id:villages source_id:sources","village_id name category"),
        table("village_sources","id","village_id source_id reference_note","village_id:villages source_id:sources","village_id source_id"),
        table("village_agriculture","id","village_id item_name description source_id","village_id:villages source_id:sources","village_id item_name"),
        table("village_facilities","id","village_id facility_name facility_type description source_id","village_id:villages source_id:sources","village_id facility_name"),
        table("village_photos", "id", "village_id source_id asset_key title author original_url license_url license alt_text caption taken_when photo_kind display_order verified_on",
            "village_id:villages source_id:sources",
            "village_id source_id asset_key title author original_url license_url license alt_text caption photo_kind display_order verified_on")
    );
    private static List<String> words(String s){return s.isEmpty()?List.of():List.of(s.split(" "));}
    private static Table table(String name,String keys,String columns,String refs,String required){
        Map<String,String> references=new LinkedHashMap<>();for(String ref:words(refs)){String[] pair=ref.split(":");references.put(pair[0],pair[1]);}
        return new Table(name,words(keys),words(columns),references,new HashSet<>(words(required)));
    }
    static Table get(String name){return ALL.stream().filter(t->t.name().equals(name)).findFirst().orElseThrow(()->new IllegalArgumentException("Unsupported public entity"));}
    static String names(){return String.join(",",ALL.stream().map(table->table.name()).toList());}
    static List<String> natural(Table table,Map<String,Object> values){return switch(table.name()){
        case "sources"->values.get("url")!=null?List.of("url"):List.of("title","publisher","published_year");
        case "village_names"->List.of("village_id","name","language_code","name_kind");
        case "village_population"->List.of("village_id","source_id","reference_year");
        case "village_history_events"->List.of("village_id","source_id","event_year","title");
        case "village_landmarks"->List.of("village_id","source_id","name");
        case "village_sources"->List.of("village_id","source_id");
        case "village_agriculture"->List.of("village_id","source_id","item_name");
        case "village_facilities"->List.of("village_id","source_id","facility_name");
        case "village_photos"->List.of("asset_key");
        case "locality_external_ids"->List.of("provider","external_id");
        default->table.keys();
    };}
    static final Map<String,Integer> LENGTHS=Map.ofEntries(Map.entry("name_ar",150),Map.entry("name_en",150),Map.entry("governorate",100),Map.entry("title",250),Map.entry("publisher",180),Map.entry("name",200),Map.entry("language_code",10),Map.entry("historical_district",100),Map.entry("license",100),Map.entry("item_name",150),Map.entry("facility_name",180),Map.entry("facility_type",90),Map.entry("category",80));
    static final Map<String,Set<String>> ENUMS=Map.of(
        "locality_type",Set.of("CITY","TOWN","VILLAGE","HAMLET","CAMP","OTHER"),
        "geographic_region",Set.of("WEST_BANK","GAZA_STRIP","PALESTINE_1948"),
        "historical_status",Set.of("CURRENT","HISTORICAL","DEPOPULATED","DESTROYED","UNKNOWN"),
        "name_kind",Set.of("CURRENT","FORMER","ALTERNATIVE","TRANSLITERATION"),
        "observation_type",Set.of("CENSUS","ESTIMATE","PROJECTION","UNKNOWN"),
        "location_kind",Set.of("CURRENT","HISTORICAL","UNKNOWN"),
        "provider",Set.of("PCBS","WIKIDATA","OSM_NODE","OSM_WAY","OSM_RELATION","PALQUEST"));
    private SharedTables() { }
}
