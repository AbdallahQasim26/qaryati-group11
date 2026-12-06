package com.group11.qaryati.village.spec;

import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.locality.LocalityMetadata;
import com.group11.qaryati.village.Village;
import com.group11.qaryati.village.details.VillageName;
import jakarta.persistence.criteria.*;
import jakarta.persistence.metamodel.Attribute;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.hibernate.query.criteria.JpaFunction;
import org.hibernate.query.criteria.JpaPredicate;
import org.hibernate.query.criteria.JpaSubQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.jpa.domain.Specification;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for VillageSpecifications verifying criteria predicate construction and validation contracts.
 *
 * @author AliFoq
 */
class VillageSpecificationsTests {

    @Test
    @DisplayName("withNormalizedName returns conjunction predicate for blank or null terms")
    void normalizedNameReturnsConjunctionForBlankTerm() {
        Specification<Village> specNull = VillageSpecifications.withNormalizedName(null, "CONTAINS");
        Specification<Village> specBlank = VillageSpecifications.withNormalizedName("   ", "EXACT");

        assertThat(specNull).isNotNull();
        assertThat(specBlank).isNotNull();

        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Predicate conj = mock(Predicate.class);
        Root<Village> root = mock();
        CriteriaQuery<?> query = mock();
        when(cb.conjunction()).thenReturn(conj);

        assertThat(specNull.toPredicate(root, query, cb)).isSameAs(conj);
        assertThat(specBlank.toPredicate(root, query, cb)).isSameAs(conj);
    }

    @Test
    void normalizedNameUsesFalsePredicateForRemovedMarks() {
        CriteriaBuilder builder = mock(CriteriaBuilder.class);
        Predicate noMatch = mock(Predicate.class);
        when(builder.disjunction()).thenReturn(noMatch);
        Root<Village> root = mock();
        CriteriaQuery<?> query = mock();

        for (String mode : java.util.List.of("EXACT", "PREFIX", "CONTAINS")) {
            var spec = VillageSpecifications.withNormalizedName("\u200f\u064e", mode);
            assertThat(spec.toPredicate(root, query, builder)).isSameAs(noMatch);
        }
        verifyNoInteractions(root, query);
    }

    @Test
    @DisplayName("withNormalizedName rejects invalid match mode eagerly")
    void normalizedNameRejectsInvalidMatchMode() {
        assertThatThrownBy(() -> VillageSpecifications.withNormalizedName("Term", "FUZZY"))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Invalid match mode");
    }

    @Test
    @DisplayName("withNormalizedName matches candidate IDs from canonical and alternative names")
    void normalizedNameConstructsCompoundPredicate() {
        Specification<Village> spec = VillageSpecifications.withNormalizedName("Salfit historical", "CONTAINS");
        assertThat(spec).isNotNull();

        Root<Village> root = mock();
        CriteriaQuery<?> query = mock();
        HibernateCriteriaBuilder cb = mock(HibernateCriteriaBuilder.class);
        Subquery<Long> subquery = mock();
        Subquery<Long> canonical = mock();
        JpaSubQuery<Long> union = mock();
        Root<VillageName> aliasRoot = mock();
        Path<String> nameArPath = mock();
        Path<String> nameEnPath = mock();
        Path<Long> idPath = mock();
        Path<Village> villagePath = mock();
        Path<Long> villageIdPath = mock();
        Path<String> aliasNamePath = mock();
        JpaFunction<String> funcExpr = mock();
        JpaPredicate likePred = mock(JpaPredicate.class);
        Predicate inPred = mock(Predicate.class);
        when(query.subquery(Long.class)).thenReturn(subquery).thenReturn(canonical);
        when(subquery.from(VillageName.class)).thenReturn(aliasRoot);
        when(subquery.select(any())).thenReturn(subquery);
        when(subquery.where(any(Predicate.class))).thenReturn(subquery);

        when(aliasRoot.<Village>get("village")).thenReturn(villagePath);
        when(villagePath.<Long>get("id")).thenReturn(villageIdPath);
        when(aliasRoot.<String>get("name")).thenReturn(aliasNamePath);

        when(root.<String>get("nameAr")).thenReturn(nameArPath);
        when(root.<String>get("nameEn")).thenReturn(nameEnPath);
        when(root.<Long>get("id")).thenReturn(idPath);
        when(canonical.from(Village.class)).thenReturn(root);
        when(canonical.select(any())).thenReturn(canonical);
        when(canonical.where(any(Predicate.class))).thenReturn(canonical);
        when(cb.union(false, canonical, canonical, subquery)).thenReturn(union);
        when(idPath.in(eq(union))).thenReturn(inPred);

        when(cb.function(eq("qaryati_search_normalize"), eq(String.class), any())).thenReturn(funcExpr);
        when(cb.like(any(), anyString(), eq('!'))).thenReturn(likePred);
        Predicate result = spec.toPredicate(root, query, cb);
        assertThat(result).isSameAs(inPred);
        verify(cb).union(false, canonical, canonical, subquery);
        verify(cb, times(3)).like(funcExpr, "%salfit historical%", '!');
    }

    @Test
    @DisplayName("withGovernorate returns conjunction predicate for blank governorate")
    void governorateReturnsConjunctionForBlank() {
        Specification<Village> spec = VillageSpecifications.withGovernorate("   ");
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Predicate conj = mock(Predicate.class);
        Root<Village> root = mock();
        CriteriaQuery<?> query = mock();
        when(cb.conjunction()).thenReturn(conj);

        assertThat(spec.toPredicate(root, query, cb)).isSameAs(conj);
    }

    @Test
    @DisplayName("withGovernorate constructs region key equality predicate")
    void governorateConstructsRegionKeyPredicate() {
        Specification<Village> spec = VillageSpecifications.withGovernorate("Nablus");
        Root<Village> root = mock();
        CriteriaQuery<?> query = mock();
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Path<String> govPath = mock();
        Expression<String> governorateLiteral = mock();
        Expression<String> funcExpr1 = mock();
        Expression<String> funcExpr2 = mock();
        Predicate eqPred = mock(Predicate.class);

        when(root.<String>get("governorate")).thenReturn(govPath);
        when(cb.literal("Nablus")).thenReturn(governorateLiteral);
        when(cb.function("qaryati_region_key", String.class, govPath)).thenReturn(funcExpr1);
        when(cb.function("qaryati_region_key", String.class, governorateLiteral)).thenReturn(funcExpr2);
        when(cb.equal(funcExpr1, funcExpr2)).thenReturn(eqPred);

        Predicate result = spec.toPredicate(root, query, cb);
        assertThat(result).isSameAs(eqPred);
    }

    @Test
    @DisplayName("withHistoricalDistrict constructs locality join and region key predicate")
    void historicalDistrictConstructsLocalityJoinPredicate() {
        Specification<Village> spec = VillageSpecifications.withHistoricalDistrict("Ramle");
        Root<Village> root = mock();
        CriteriaQuery<?> query = mock();
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Join<Village, LocalityMetadata> localityJoin = mock();
        Path<String> districtPath = mock();
        Expression<String> districtLiteral = mock();
        Expression<String> districtKey = mock();
        Expression<String> expectedKey = mock();
        Predicate eqPred = mock(Predicate.class);

        when(root.getJoins()).thenReturn(Set.of());
        when(root.<Village, LocalityMetadata>join("locality", JoinType.LEFT)).thenReturn(localityJoin);
        when(localityJoin.<String>get("historicalDistrict")).thenReturn(districtPath);
        when(cb.literal("Ramle")).thenReturn(districtLiteral);
        when(cb.function("qaryati_region_key", String.class, districtPath)).thenReturn(districtKey);
        when(cb.function("qaryati_region_key", String.class, districtLiteral)).thenReturn(expectedKey);
        when(cb.equal(districtKey, expectedKey)).thenReturn(eqPred);

        Predicate result = spec.toPredicate(root, query, cb);
        assertThat(result).isSameAs(eqPred);
    }

    @Test
    @DisplayName("withLocalityType constructs equality predicate and reuses existing join")
    void localityTypeReusesExistingJoin() {
        Specification<Village> spec = VillageSpecifications.withLocalityType("VILLAGE");
        Root<Village> root = mock();
        CriteriaQuery<?> query = mock();
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Join<Village, LocalityMetadata> existingJoin = mock();
        Attribute<Village, LocalityMetadata> attr = mock();
        when(attr.getName()).thenReturn("locality");
        Mockito.<Attribute<? super Village, ?>>when(existingJoin.getAttribute()).thenReturn(attr);
        when(root.getJoins()).thenReturn(Set.of(existingJoin));

        Path<String> typePath = mock();
        when(existingJoin.<String>get("localityType")).thenReturn(typePath);
        Predicate eqPred = mock(Predicate.class);
        when(cb.equal(typePath, "VILLAGE")).thenReturn(eqPred);

        Predicate result = spec.toPredicate(root, query, cb);
        assertThat(result).isSameAs(eqPred);
        verify(root, never()).join(anyString(), any(JoinType.class));
    }

    @Test
    @DisplayName("withHistoricalStatus coalesces null metadata to UNKNOWN")
    void historicalStatusCoalescesToUnknown() {
        Specification<Village> spec = VillageSpecifications.withHistoricalStatus("DEPOPULATED");
        Root<Village> root = mock();
        CriteriaQuery<?> query = mock();
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Join<Village, LocalityMetadata> localityJoin = mock();
        Path<String> statusPath = mock();
        Expression<String> coalesceExpr = mock();
        Predicate eqPred = mock(Predicate.class);

        when(root.getJoins()).thenReturn(Set.of());
        when(root.<Village, LocalityMetadata>join("locality", JoinType.LEFT)).thenReturn(localityJoin);
        when(localityJoin.<String>get("historicalStatus")).thenReturn(statusPath);
        when(cb.coalesce(statusPath, "UNKNOWN")).thenReturn(coalesceExpr);
        when(cb.equal(coalesceExpr, "DEPOPULATED")).thenReturn(eqPred);

        Predicate result = spec.toPredicate(root, query, cb);
        assertThat(result).isSameAs(eqPred);
        verify(cb).coalesce(statusPath, "UNKNOWN");
    }
}
