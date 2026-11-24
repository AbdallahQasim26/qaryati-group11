package com.group11.qaryati.village.spec;

import com.group11.qaryati.locality.LocalityMetadata;
import com.group11.qaryati.village.NameSearch;
import com.group11.qaryati.village.Village;
import com.group11.qaryati.village.details.VillageName;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

/**
 * Composable Spring Data JPA specifications for Village search and directory queries.
 * Replaces hardcoded JPQL search query strings with type-safe, reusable predicates.
 *
 * @author AliFoq
 */
public final class VillageSpecifications {

    private VillageSpecifications() {
    }

    /**
     * Matches village name against canonical Arabic name, English name,
     * or any alternative/transliteration name in {@link VillageName} using search normalization.
     */
    public static Specification<Village> withNormalizedName(String term, String matchMode) {
        // Validate match mode eagerly, preserving search contract
        NameSearch.pattern("", matchMode);
        return (root, query, cb) -> {
            if (term == null || term.isBlank()) {
                return cb.conjunction();
            }
            String pattern = NameSearch.pattern(term, matchMode);

            // Subquery for matching alternative / historical names in village_names
            Subquery<Long> aliasSubquery = query.subquery(Long.class);
            Root<VillageName> aliasRoot = aliasSubquery.from(VillageName.class);
            aliasSubquery.select(aliasRoot.get("village").get("id"))
                    .where(cb.like(
                            cb.function("qaryati_search_normalize", String.class, aliasRoot.get("name")),
                            pattern,
                            '!'
                    ));

            Predicate nameArPredicate = cb.like(
                    cb.function("qaryati_search_normalize", String.class, root.get("nameAr")),
                    pattern,
                    '!'
            );

            Predicate nameEnPredicate = cb.like(
                    cb.function("qaryati_search_normalize", String.class, root.get("nameEn")),
                    pattern,
                    '!'
            );

            Predicate aliasPredicate = root.get("id").in(aliasSubquery);

            return cb.or(nameArPredicate, nameEnPredicate, aliasPredicate);
        };
    }

    /**
     * Matches current administrative governorate using canonical region key comparison.
     */
    public static Specification<Village> withGovernorate(String governorate) {
        return (root, query, cb) -> {
            if (governorate == null || governorate.isBlank()) {
                return cb.conjunction();
            }
            return cb.equal(
                    cb.function("qaryati_region_key", String.class, root.get("governorate")),
                    cb.function("qaryati_region_key", String.class, cb.literal(governorate.trim()))
            );
        };
    }

    /**
     * Matches historical Mandate-era district using canonical region key comparison.
     */
    public static Specification<Village> withHistoricalDistrict(String district) {
        return (root, query, cb) -> {
            if (district == null || district.isBlank()) {
                return cb.conjunction();
            }
            Join<Village, LocalityMetadata> locality = getOrCreateLocalityJoin(root);
            return cb.equal(
                    cb.function("qaryati_region_key", String.class, locality.get("historicalDistrict")),
                    cb.function("qaryati_region_key", String.class, cb.literal(district.trim()))
            );
        };
    }

    /**
     * Filters by classification locality type (CITY, TOWN, VILLAGE, HAMLET, OTHER).
     */
    public static Specification<Village> withLocalityType(String type) {
        return (root, query, cb) -> {
            if (type == null || type.isBlank()) {
                return cb.conjunction();
            }
            Join<Village, LocalityMetadata> locality = getOrCreateLocalityJoin(root);
            return cb.equal(locality.get("localityType"), type.trim());
        };
    }

    /**
     * Filters by historical status (CURRENT, HISTORICAL, DEPOPULATED, DESTROYED, UNKNOWN).
     * Coalesces absent metadata to 'UNKNOWN' to preserve default classification contract.
     */
    public static Specification<Village> withHistoricalStatus(String status) {
        return (root, query, cb) -> {
            if (status == null || status.isBlank()) {
                return cb.conjunction();
            }
            Join<Village, LocalityMetadata> locality = getOrCreateLocalityJoin(root);
            return cb.equal(
                    cb.coalesce(locality.get("historicalStatus"), "UNKNOWN"),
                    status.trim()
            );
        };
    }

    @SuppressWarnings("unchecked")
    private static Join<Village, LocalityMetadata> getOrCreateLocalityJoin(Root<Village> root) {
        for (Join<Village, ?> join : root.getJoins()) {
            if ("locality".equals(join.getAttribute().getName())) {
                return (Join<Village, LocalityMetadata>) join;
            }
        }
        return root.join("locality", JoinType.LEFT);
    }
}
