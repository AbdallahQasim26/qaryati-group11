package com.group11.qaryati.locality;

import java.util.Map;

/** Item-level provenance for institutional derivatives reviewed for the photo pipeline. */
public final class ReviewedArchive {
    public enum Context {
        HISTORICAL_PHOTOGRAPH(true), HISTORICAL_DETAIL(false), HISTORICAL_AERIAL(false), CONFLICT_DOCUMENTATION(false);

        private final boolean coverEligible;
        Context(boolean coverEligible) { this.coverEligible = coverEligible; }
        public boolean coverEligible() { return coverEligible; }
    }

    public record Item(String originalUrl, String rights, String rightsUrl, Context context) {}

    private static final String MATSON = "https://hdl.loc.gov/loc.pnp/res.258.mats";
    private static final String AWM = "https://www.awm.gov.au/about/organisation/corporate/copyright";
    private static final Map<String, Item> ITEMS = Map.ofEntries(
            loc("2019711521", "20755", Context.HISTORICAL_PHOTOGRAPH),
            loc("2019711524", "20758", Context.HISTORICAL_DETAIL),
            loc("2019711531", "20765", Context.HISTORICAL_DETAIL),
            loc("2019711527", "20761", Context.HISTORICAL_DETAIL),
            Map.entry("https://hdl.loc.gov/loc.pnp/matpc.15365",
                    new Item("https://cdn.loc.gov/service/pnp/matpc/15300/15365v.jpg",
                            "No known restrictions (LoC)", MATSON, Context.HISTORICAL_PHOTOGRAPH)),
            loc("2019698250", "06869", Context.HISTORICAL_PHOTOGRAPH),
            loc("2019692864", "01376", Context.HISTORICAL_PHOTOGRAPH),
            loc("2019692865", "01377", Context.HISTORICAL_DETAIL),
            loc("2019698681", "07348", Context.HISTORICAL_DETAIL),
            loc("2019696880", "05712", Context.HISTORICAL_DETAIL),
            loc("2019708988", "18218", Context.HISTORICAL_DETAIL),
            awm("C971269", "B01739", "4048951", Context.HISTORICAL_PHOTOGRAPH),
            awm("C986430", "B02386A", "4070948", Context.HISTORICAL_DETAIL),
            awm("C976011", "B01980", "4051148", Context.HISTORICAL_AERIAL),
            awm("C976007", "B01976", "4114405", Context.HISTORICAL_AERIAL),
            awm("C976624", "B02095", "4280254", Context.HISTORICAL_AERIAL),
            awm("C320518", "H10583", "4223552", Context.CONFLICT_DOCUMENTATION));

    private ReviewedArchive() {}

    public static Item item(String source) {
        return source == null ? null : ITEMS.get(source);
    }

    public static java.util.List<String> galleryOnlySources() {
        return ITEMS.entrySet().stream().filter(entry -> !entry.getValue().context().coverEligible())
                .map(Map.Entry::getKey).sorted().toList();
    }

    private static Map.Entry<String, Item> loc(String lccn, String digitalId, Context context) {
        return Map.entry("https://www.loc.gov/pictures/item/" + lccn + "/",
                new Item("https://cdn.loc.gov/service/pnp/matpc/" + digitalId.substring(0, 3) + "00/" + digitalId + "v.jpg",
                        "No known restrictions (LoC)", MATSON, context));
    }

    private static Map.Entry<String, Item> awm(String id, String accession, String file, Context context) {
        return Map.entry("https://www.awm.gov.au/collection/" + id,
                new Item("https://s3-ap-southeast-2.amazonaws.com/awm-media/collection/" + accession + "/screen/" + file + ".JPG",
                        "Public domain (AWM)", AWM, context));
    }
}
