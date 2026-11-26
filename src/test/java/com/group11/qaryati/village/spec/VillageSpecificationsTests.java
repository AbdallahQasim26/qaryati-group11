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
import org.springframework.data.jpa.domain.Specification;

import java.util.Collections;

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
        when(cb.conjunction()).thenReturn(conj);

        assertThat(specNull.toPredicate(mock(Root.class), mock(CriteriaQuery.class), cb)).isSameAs(conj);
        assertThat(specBlank.toPredicate(mock(Root.class), mock(CriteriaQuery.class), cb)).isSameAs(conj);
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
    @SuppressWarnings("unchecked")
    void normalizedNameConstructsCompoundPredicate() {
        Specification<Village> spec = VillageSpecifications.withNormalizedName("Salfit historical", "CONTAINS");
        assertThat(spec).isNotNull();

        Root<Village> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        HibernateCriteriaBuilder cb = mock(HibernateCriteriaBuilder.class);
        Subquery<Long> subquery = mock(Subquery.class);
        Subquery<Long> canonical = mock(Subquery.class);
        JpaSubQuery<Long> union = mock(JpaSubQuery.class);
        Root<VillageName> aliasRoot = mock(Root.class);
        Path<Object> nameArPath = mock(Path.class);
        Path<Object> nameEnPath = mock(Path.class);
        Path<Object> idPath = mock(Path.class);
        Path<Object> villagePath = mock(Path.class);
        Path<Object> villageIdPath = mock(Path.class);
        Path<Object> aliasNamePath = mock(Path.class);
        JpaFunction<String> funcExpr = mock(JpaFunction.class);
        JpaPredicate likePred = mock(JpaPredicate.class);
        Predicate inPred = mock(Predicate.class);
        when(query.subquery(Long.class)).thenReturn(subquery, canonical, canonical);
        when(subquery.from(VillageName.class)).thenReturn(aliasRoot);
        when(subquery.select(any())).thenReturn(subquery);
        when(subquery.where(any(Predicate.class))).thenReturn(subquery);

        when(aliasRoot.get("village")).thenReturn((Path) villagePath);
        when(villagePath.get("id")).thenReturn((Path) villageIdPath);
        when(aliasRoot.get("name")).thenReturn((Path) aliasNamePath);

        when(root.get("nameAr")).thenReturn((Path) nameArPath);
        when(root.get("nameEn")).thenReturn((Path) nameEnPath);
        when(root.get("id")).thenReturn((Path) idPath);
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
        when(cb.conjunction()).thenReturn(conj);

        assertThat(spec.toPredicate(mock(Root.class), mock(CriteriaQuery.class), cb)).isSameAs(conj);
    }

    @Test
    @DisplayName("withGovernorate constructs region key equality predicate")
    @SuppressWarnings("unchecked")
    void governorateConstructsRegionKeyPredicate() {
        Specification<Village> spec = VillageSpecifications.withGovernorate("Nablus");
        Root<Village> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Path<Object> govPath = mock(Path.class);
        Expression<String> funcExpr1 = mock(Expression.class);
        Expression<String> funcExpr2 = mock(Expression.class);
        Predicate eqPred = mock(Predicate.class);

        when(root.get("governorate")).thenReturn((Path) govPath);
        when(cb.literal("Nablus")).thenReturn(mock(Expression.class));
        when(cb.function(eq("qaryati_region_key"), eq(String.class), any())).thenReturn(funcExpr1, funcExpr2);
        when(cb.equal(funcExpr1, funcExpr2)).thenReturn(eqPred);

        Predicate result = spec.toPredicate(root, query, cb);
        assertThat(result).isSameAs(eqPred);
    }

    @Test
    @DisplayName("withHistoricalDistrict constructs locality join and region key predicate")
    @SuppressWarnings("unchecked")
    void historicalDistrictConstructsLocalityJoinPredicate() {
        Specification<Village> spec = VillageSpecifications.withHistoricalDistrict("Ramle");
        Root<Village> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Join<Village, LocalityMetadata> localityJoin = mock(Join.class);
        Path<Object> districtPath = mock(Path.class);
        Expression<String> funcExpr = mock(Expression.class);
        Predicate eqPred = mock(Predicate.class);

        when(root.getJoins()).thenReturn(Collections.emptySet());
        when(root.<Village, LocalityMetadata>join(eq("locality"), eq(JoinType.LEFT))).thenReturn(localityJoin);
        when(localityJoin.get("historicalDistrict")).thenReturn((Path) districtPath);
        when(cb.literal("Ramle")).thenReturn(mock(Expression.class));
        when(cb.function(eq("qaryati_region_key"), eq(String.class), any())).thenReturn(funcExpr);
        when(cb.equal(any(), any())).thenReturn(eqPred);

        Predicate result = spec.toPredicate(root, query, cb);
        assertThat(result).isSameAs(eqPred);
    }

    @Test
    @DisplayName("withLocalityType constructs equality predicate and reuses existing join")
    @SuppressWarnings("unchecked")
    void localityTypeReusesExistingJoin() {
        Specification<Village> spec = VillageSpecifications.withLocalityType("VILLAGE");
        Root<Village> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Join<Village, LocalityMetadata> existingJoin = mock(Join.class);
        Attribute attr = mock(Attribute.class);
        when(attr.getName()).thenReturn("locality");
        when(existingJoin.getAttribute()).thenReturn(attr);
        when(root.getJoins()).thenReturn((java.util.Set) Collections.singleton(existingJoin));

        Path<Object> typePath = mock(Path.class);
        when(existingJoin.get("localityType")).thenReturn((Path) typePath);
        Predicate eqPred = mock(Predicate.class);
        when(cb.equal(typePath, "VILLAGE")).thenReturn(eqPred);

        Predicate result = spec.toPredicate(root, query, cb);
        assertThat(result).isSameAs(eqPred);
        verify(root, never()).join(anyString(), any(JoinType.class));
    }

    @Test
    @DisplayName("withHistoricalStatus coalesces null metadata to UNKNOWN")
    @SuppressWarnings("unchecked")
    void historicalStatusCoalescesToUnknown() {
        Specification<Village> spec = VillageSpecifications.withHistoricalStatus("DEPOPULATED");
        Root<Village> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Join<Village, LocalityMetadata> localityJoin = mock(Join.class);
        Path<Object> statusPath = mock(Path.class);
        Expression<String> coalesceExpr = mock(Expression.class);
        Predicate eqPred = mock(Predicate.class);

        when(root.getJoins()).thenReturn(Collections.emptySet());
        when(root.<Village, LocalityMetadata>join(eq("locality"), eq(JoinType.LEFT))).thenReturn(localityJoin);
        when(localityJoin.get("historicalStatus")).thenReturn((Path) statusPath);
        when(cb.coalesce(any(), eq("UNKNOWN"))).thenReturn(coalesceExpr);
        when(cb.equal(coalesceExpr, "DEPOPULATED")).thenReturn(eqPred);

        Predicate result = spec.toPredicate(root, query, cb);
        assertThat(result).isSameAs(eqPred);
        verify(cb).coalesce(statusPath, "UNKNOWN");
    }
}
