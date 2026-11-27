package com.group11.qaryati.village.spec;

import com.group11.qaryati.village.NameSearch;
import com.group11.qaryati.village.Village;
import com.group11.qaryati.village.details.VillageName;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.Collection;
import org.springframework.data.jpa.domain.Specification;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;

/**
 * Composable Spring Data JPA specifications for Village search and directory queries.
 * Aligns EXACT matches with equality predicates for B-tree index usage and supports
 * candidate-ID narrowing from UNION index lookups.
 *
 * @author AliFoq
 */
public final class VillageSpecifications {

    private VillageSpecifications() {
    }

    /** Restricts results to a pre-resolved collection of locality IDs. */
    public static Specification<Village> withIds(Collection<Long> ids) {
        return (root, query, cb) -> (ids == null || ids.isEmpty())
                ? cb.disjunction()
                : root.get("id").in(ids);
    }

    /**
     * Matches village name against canonical Arabic name, English name,
     * or any alternative/transliteration name in {@link VillageName} using search normalization.
     */
    public static Specification<Village> withNormalizedName(String term, String matchMode) {
        // Validate match mode eagerly, preserving search contract
        NameSearch.pattern("", matchMode);
        String normalized = term == null ? "" : NameSearch.normalize(term);
        // Common short substrings can match most of the catalog. Avoid materializing
        // three large candidate lists for those pages and their count queries.
        boolean useCandidateUnion = !"CONTAINS".equals(matchMode)
                || normalized.codePoints().filter(c -> c != ' ').count() >= 12;
        return (root, query, cb) -> {
            if (term == null || term.isBlank()) {
                return cb.conjunction();
            }
            if ("EXACT".equals(matchMode)) {
                String exact = NameSearch.normalize(term);
                if (!term.isEmpty() && exact.isEmpty()) {
                    exact = "\uFFFF";
                }
                Subquery<Long> aliasSubquery = query.subquery(Long.class);
                Root<VillageName> aliasRoot = aliasSubquery.from(VillageName.class);
                aliasSubquery.select(aliasRoot.get("village").get("id"))
                        .where(cb.equal(normalizeExpr(cb, aliasRoot.get("name")), exact));
                return cb.or(
                        cb.equal(normalizeExpr(cb, root.get("nameAr")), exact),
                        cb.equal(normalizeExpr(cb, root.get("nameEn")), exact),
                        root.get("id").in(aliasSubquery)
                );
            }

            String pattern = NameSearch.pattern(term, matchMode);

            Subquery<Long> aliasSubquery = query.subquery(Long.class);
            Root<VillageName> aliasRoot = aliasSubquery.from(VillageName.class);
            aliasSubquery.select(aliasRoot.get("village").get("id"))
<<<<<<< HEAD
                    .where(cb.like(normalizeExpr(cb, aliasRoot.get("name")), pattern, '!'));

            Predicate nameArPredicate = cb.like(normalizeExpr(cb, root.get("nameAr")), pattern, '!');
            Predicate nameEnPredicate = cb.like(normalizeExpr(cb, root.get("nameEn")), pattern, '!');
            Predicate aliasPredicate = root.get("id").in(aliasSubquery);

            return cb.or(nameArPredicate, nameEnPredicate, aliasPredicate);
        };
    }

    private static Expression<String> normalizeExpr(jakarta.persistence.criteria.CriteriaBuilder cb,
            jakarta.persistence.criteria.Path<String> path) {
        return cb.function("qaryati_search_normalize", String.class, path);
=======
                    .where(cb.like(cb.function("qaryati_search_normalize", String.class, aliasRoot.get("name")), pattern, '!'));

            if (!useCandidateUnion) {
                return cb.or(cb.like(cb.function("qaryati_search_normalize", String.class, root.get("nameAr")), pattern, '!'),
                        cb.like(cb.function("qaryati_search_normalize", String.class, root.get("nameEn")), pattern, '!'),
                        root.get("id").in(aliasSubquery));
            }

            // Independent branches let PostgreSQL choose a name index for each column.
            // IN is a semi-join: a locality matching multiple names still appears once.
            var hibernate = (HibernateCriteriaBuilder) cb;
            return root.get("id").in(hibernate.union(false,
                    canonicalMatches(query, cb, "nameAr", pattern),
                    canonicalMatches(query, cb, "nameEn", pattern), aliasSubquery));
        };
    }

    private static Subquery<Long> canonicalMatches(CriteriaQuery<?> query, CriteriaBuilder cb, String field, String pattern) {
        Subquery<Long> ids = query.subquery(Long.class);
        Root<Village> village = ids.from(Village.class);
        return ids.select(village.get("id"))
                .where(cb.like(cb.function("qaryati_search_normalize", String.class, village.get(field)), pattern, '!'));
>>>>>>> refs/remotes/origin/main
    }

    /**
     * Matches current administrative governorate using canonical region key comparison.
     */
    public static Specification<Village> withGovernorate(String governorate) {
        return (root, _, cb) -> {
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
        return (root, _, cb) -> {
            if (district == null || district.isBlank()) {
                return cb.conjunction();
            }
            Join<Village, ?> locality = getOrCreateLocalityJoin(root);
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
        return (root, _, cb) -> {
            if (type == null || type.isBlank()) {
                return cb.conjunction();
            }
            Join<Village, ?> locality = getOrCreateLocalityJoin(root);
            return cb.equal(locality.get("localityType"), type.trim());
        };
    }

    /**
     * Filters by historical status (CURRENT, HISTORICAL, DEPOPULATED, DESTROYED, UNKNOWN).
     * Coalesces absent metadata to 'UNKNOWN' to preserve default classification contract.
     */
    public static Specification<Village> withHistoricalStatus(String status) {
        return (root, _, cb) -> {
            if (status == null || status.isBlank()) {
                return cb.conjunction();
            }
            Join<Village, ?> locality = getOrCreateLocalityJoin(root);
            return cb.equal(
                    cb.coalesce(locality.get("historicalStatus"), "UNKNOWN"),
                    status.trim()
            );
        };
    }

    private static Join<Village, ?> getOrCreateLocalityJoin(Root<Village> root) {
        for (Join<Village, ?> join : root.getJoins()) {
            if ("locality".equals(join.getAttribute().getName())) {
                return join;
            }
        }
        return root.join("locality", JoinType.LEFT);
    }
}
