package com.group11.qaryati.locality;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Strict offline validation and canonical serialization; never fetches citation URLs. */
public final class SharedDataCodec {
    public static final int MAX_BYTES=50_000_000;
    private final JsonMapper json=JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT).build();
    private static final Pattern SECRET=Pattern.compile("(?i)(-----BEGIN [A-Z ]*PRIVATE KEY-----|\\bBearer\\s+[A-Za-z0-9._~-]+|\\b(?:password|passwd|db_password|access_token|refresh_token|api_key|client_secret|qaryati_session)\\s*[=:]|jdbc:postgresql:|\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b|\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+)");
    public SharedDataset parse(byte[] bytes) {
        if(bytes.length>MAX_BYTES)throw bad("Shared dataset exceeds 50 MB");
        SharedDataset dataset=json.readValue(bytes,SharedDataset.class);validate(dataset);return dataset;
    }
    public byte[] encode(SharedDataset dataset) {
        validate(dataset);
        var rows=dataset.records().stream().map(row->new SharedDataset.Row(row.key(),row.entity(),values(SharedTables.get(row.entity()),row.values()),row.ancestors().stream().sorted().toList()))
            .sorted(Comparator.comparing((SharedDataset.Row row)->row.entity()).thenComparing(row->row.key())).toList();
        return (json.writerWithDefaultPrettyPrinter().writeValueAsString(new SharedDataset(dataset.schemaVersion(),"qaryati-public",rows)).replace("\r\n","\n")+"\n").getBytes(StandardCharsets.UTF_8);
    }
    String hash(Map<String,Object> values){
        var canonical=new TreeMap<>(values);
        // The V2 hash remains the common baseline for metadata with no explicit region.
        if(canonical.get("geographic_region")==null)canonical.remove("geographic_region");
        return LocalityImporter.sha256(json.writeValueAsBytes(canonical));
    }
    String json(Object value){return json.writeValueAsString(value);}
    static IllegalArgumentException bad(String text){return new IllegalArgumentException(text);}
    public void validate(SharedDataset dataset) {
        if(dataset==null || (dataset.schemaVersion()!=2 && dataset.schemaVersion()!=3) || !"qaryati-public".equals(dataset.kind()) || dataset.records()==null || dataset.records().size()>100000)
            throw bad("Unsupported public dataset envelope");
        Map<String,SharedDataset.Row> keys=new HashMap<>();
        for(var row:dataset.records()) {
            if(row==null || !uuid(row.key()) || keys.putIfAbsent(row.key(),row)!=null)throw bad("Duplicate or invalid portable key");
            var table=SharedTables.get(row.entity());values(table,row.values());
            if (table.name().equals("locality_metadata")
                    && row.values().containsKey("geographic_region") != (dataset.schemaVersion()==3))
                throw bad("Unexpected/missing geographic region field for this public snapshot version");
            if(row.ancestors()==null || row.ancestors().size()>256 || new HashSet<>(row.ancestors()).size()!=row.ancestors().size()
                || row.ancestors().stream().anyMatch(h->h==null||!h.matches("[a-f0-9]{64}")))throw bad("Invalid version ancestry");
        }
        Map<String,List<String>> externalByVillage=new HashMap<>();Map<String,String> districts=new HashMap<>();
        for(var row:dataset.records()){
            if(row.entity().equals("locality_external_ids"))externalByVillage.computeIfAbsent((String)row.values().get("village_id"),_ ->new ArrayList<>()).add(row.values().get("provider")+":"+row.values().get("external_id"));
            if(row.entity().equals("locality_metadata"))districts.put((String)row.values().get("village_id"),Objects.toString(row.values().get("historical_district"),""));
        }
        Set<String> external=new HashSet<>(),observations=new HashSet<>(),contents=new HashSet<>(),urls=new HashSet<>(),naturalKeys=new HashSet<>();
        for(var row:dataset.records()) {
            var table=SharedTables.get(row.entity());var values=values(table,row.values());
            Object identity=values;
            if(table.name().equals("villages")){
                var ids=externalByVillage.getOrDefault(row.key(),List.of()).stream().sorted().toList();
                var district=districts.getOrDefault(row.key(),"");
                identity=List.of(values,ids,district);
            } else {Map<String,Object> natural=new TreeMap<>();SharedTables.natural(table,values).forEach(c->natural.put(c,values.get(c)));if(!naturalKeys.add(row.entity()+"|"+json(natural)))throw bad("Duplicate relational identity");}
            if(!contents.add(row.entity()+"|"+json(identity)))throw bad("Duplicate public content under different portable keys");
            if(table.name().equals("sources")&&values.get("url")!=null&&!urls.add((String)values.get("url")))throw bad("Duplicate citation URL");
            table.references().forEach((column,parent)->{
                Object key=values.get(column);
                if(key!=null && (!keys.containsKey(key)||!keys.get(key).entity().equals(parent)))throw bad("Missing or wrong-kind foreign key in "+table.name());
            });
            if(table.name().equals("locality_external_ids") && !external.add(values.get("provider")+"|"+values.get("external_id")))throw bad("Duplicate external identity");
            if(table.name().equals("village_population") && !observations.add(values.get("village_id")+"|"+values.get("reference_year")+"|"+values.get("source_id")))throw bad("Duplicate source/year observation");
            if(table.name().equals("locality_external_ids") && values.get("provider").equals("WIKIDATA") && !values.get("external_id").toString().matches("Q[1-9][0-9]{0,18}"))throw bad("Invalid Wikidata identity");
            if(table.name().equals("village_names")&&"CURRENT".equals(values.get("name_kind"))&&"ar".equals(values.get("language_code"))
                && !Objects.equals(values.get("name"),keys.get(values.get("village_id")).values().get("name_ar")))throw bad("Canonical name disagrees with locality identity");
            if (table.name().equals("village_photos")) {
                String sourceUrl = (String)keys.get(values.get("source_id")).values().get("url");
                var photo = new ReviewedPhoto((String)values.get("asset_key"), (String)values.get("title"),
                        (String)values.get("author"), (String)values.get("original_url"), (String)values.get("license_url"),
                        (String)values.get("license"), (String)values.get("alt_text"), (String)values.get("caption"),
                        (String)values.get("taken_when"), (String)values.get("photo_kind"),
                        Math.toIntExact((Long)values.get("display_order")), null);
                if (!photo.valid(sourceUrl, LocalDate.now(java.time.ZoneId.of("Asia/Hebron")))
                        || !naturalKeys.add("photo-position|" + values.get("village_id") + "|" + photo.displayOrder())
                        || !naturalKeys.add("photo-original|" + photo.originalUrl())) throw bad("Invalid or duplicate photograph");
            }
        }
    }
    Map<String,Object> values(SharedTables.Table table,Map<String,Object> input) {
        var columns=new HashSet<>(table.columns());
        if(input!=null && table.name().equals("locality_metadata") && !input.containsKey("geographic_region"))
            columns.remove("geographic_region");
        if(input==null || !input.keySet().equals(columns))throw bad("Unexpected/missing public columns in "+table.name());
        Map<String,Object> result=new TreeMap<>();
        input.forEach((column,raw)->{
            Object value=raw;
            if(value instanceof java.sql.Date date)value=date.toLocalDate().toString();
            if(value instanceof LocalDate date)value=date.toString();
            if(value==null){if(table.required().contains(column))throw bad("Required public value in "+table.name());}
            else if(table.references().containsKey(column)){if(!(value instanceof String s)||!uuid(s))throw bad("Foreign keys must be portable UUIDs");}
            else if(column.equals("verified")){if(!(value instanceof Boolean))throw bad("Verification flag must be boolean");}
            else if(Set.of("latitude","longitude").contains(column)){
                if(!(value instanceof Number))throw bad("Coordinates must be numeric");
                var decimal=new BigDecimal(value.toString());int bound=column.equals("latitude")?90:180;
                if(decimal.stripTrailingZeros().scale()>6 || decimal.abs().compareTo(BigDecimal.valueOf(bound))>0)throw bad("Invalid coordinate precision/range");
                value=decimal.setScale(6);
            } else if(Set.of("population_count","published_year","reference_year","event_year","display_order").contains(column)){
                if(!(value instanceof Number))throw bad("Expected integer public value");
                try{value=new BigDecimal(value.toString()).longValueExact();}catch(ArithmeticException ex){throw bad("Invalid integer public value");}
                long n=(Long)value;
                if(column.equals("display_order") ? n<0||n>49 : column.equals("population_count")?n<0:column.equals("event_year")?(n<Integer.MIN_VALUE||n>LocalDate.now().getYear()):(n<1800||n>2200))throw bad("Invalid public count/year/order");
            } else {
                if(!(value instanceof String))throw bad("Expected public text value");
                String text=(String)value;
                if(column.equals("reference_note")&&text.matches("Published by contribution #[0-9]+"))text="Published contribution (private review excluded)";
                if(text.length()>maximum(table.name(),column) || SECRET.matcher(text).find() || text.codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\n'&&c!='\r'&&c!='\t'))throw bad("Sensitive/oversized/invalid text in "+table.name()+"."+column);
                if(table.required().contains(column)&&text.isBlank())throw bad("Blank public value");
                if(SharedTables.ENUMS.containsKey(column)&&!SharedTables.ENUMS.get(column).contains(text))throw bad("Unknown public classification");
                if(column.endsWith("_on")){try{if(LocalDate.parse(text).isAfter(LocalDate.now(java.time.ZoneId.of("Asia/Hebron"))))throw bad("Future provenance date");}catch(java.time.format.DateTimeParseException ex){throw bad("Invalid provenance date");}}
                if(column.equals("url"))url(text);
                value=text;
            }
            result.put(column,value);
        });
        if(table.name().equals("villages") && ((result.get("latitude")==null)!=(result.get("longitude")==null)))throw bad("Incomplete public coordinates");
        if(table.name().equals("village_population") && (Long)result.get("reference_year")>LocalDate.now().getYear() && !"PROJECTION".equals(result.get("observation_type")))throw bad("Future census is not a projection");
        return result;
    }
    private static int maximum(String table,String column){
        if(column.equals("url"))return 2000;if(column.equals("external_id"))return 120;
        if(column.equals("title")&&table.equals("village_history_events"))return 220;
        if(column.equals("name")&&table.equals("village_names"))return 180;
        return SharedTables.LENGTHS.getOrDefault(column,10000);
    }
    private static void url(String value){
        try{URI uri=URI.create(value);String query=uri.getRawQuery()==null?"":java.net.URLDecoder.decode(uri.getRawQuery(),StandardCharsets.UTF_8);
            if(!Set.of("http","https").contains(Objects.toString(uri.getScheme(),"").toLowerCase(Locale.ROOT))||uri.getHost()==null||uri.getUserInfo()!=null
                ||SECRET.matcher(query).find()||Pattern.compile("(?i)(token|password|secret|api[_-]?key|signature|credential)").matcher(query).find())throw bad("Unsafe citation URL");}
        catch(IllegalArgumentException ex){throw bad("Unsafe citation URL");}
    }
    static boolean uuid(String value){try{return value!=null&&UUID.fromString(value).toString().equals(value);}catch(IllegalArgumentException ex){return false;}}
}
