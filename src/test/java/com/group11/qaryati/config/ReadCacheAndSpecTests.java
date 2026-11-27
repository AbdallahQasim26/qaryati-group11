package com.group11.qaryati.config;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import com.group11.qaryati.locality.LocalityPublishedEvent;
import com.group11.qaryati.village.Village;
import com.group11.qaryati.village.spec.VillageSpecifications;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;
import com.group11.qaryati.village.details.VillageName;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReadCacheAndSpecTests {

    @Test
    void boundedTtlCacheEvictsExpiredAndPublishesEvictOnLocalityEvent() throws Exception {
        CacheConfig.BoundedTtlCacheManager manager = new CacheConfig.BoundedTtlCacheManager(
                java.util.List.of(CacheConfig.STATISTICS_OVERVIEW, CacheConfig.VILLAGE_PROFILES,
                        CacheConfig.MAP_DEFAULT, CacheConfig.VILLAGES_LIST),
                Duration.ofMillis(80),
                32);

        Cache profiles = manager.getCache(CacheConfig.VILLAGE_PROFILES);
        Cache stats = manager.getCache(CacheConfig.STATISTICS_OVERVIEW);
        assertThat(profiles).isNotNull();
        assertThat(stats).isNotNull();

        profiles.put(1L, "profile-1");
        profiles.put(2L, "profile-2");
        stats.put("overview", "overview-v1");

        assertThat(profiles.get(1L, String.class)).isEqualTo("profile-1");
        assertThat(stats.get("overview", String.class)).isEqualTo("overview-v1");

        // Targeted village publication evicts village 1 and overview while keeping unrelated village 2
        LocalityCacheEvictionListener listener = new LocalityCacheEvictionListener(manager);
        listener.onLocalityPublished(new LocalityPublishedEvent(1L));

        assertThat(profiles.get(1L)).isNull();
        assertThat(profiles.get(2L, String.class)).isEqualTo("profile-2");
        assertThat(stats.get("overview")).isNull();

        // TTL expiry clears remaining entries
        Thread.sleep(100);
        assertThat(profiles.get(2L)).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void exactSpecificationUsesEqualityPredicateInsteadOfLike() {
        Specification<Village> spec = VillageSpecifications.withNormalizedName("Battir", "EXACT");
        Root<Village> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Subquery<Long> subquery = mock(Subquery.class);
        Root<VillageName> aliasRoot = mock(Root.class);
        Path<Object> nameAr = mock(Path.class);
        Path<Object> nameEn = mock(Path.class);
        Path<Object> idPath = mock(Path.class);
        Path<Object> villagePath = mock(Path.class);
        Path<Object> villageIdPath = mock(Path.class);
        Path<Object> aliasName = mock(Path.class);
        Expression<String> normExpr = mock(Expression.class);
        Predicate eqPred = mock(Predicate.class);
        Predicate inPred = mock(Predicate.class);
        Predicate orPred = mock(Predicate.class);

        when(query.subquery(Long.class)).thenReturn(subquery);
        when(subquery.from(VillageName.class)).thenReturn(aliasRoot);
        when(subquery.select(any())).thenReturn(subquery);
        when(subquery.where(any(Predicate.class))).thenReturn(subquery);
        when(aliasRoot.get("village")).thenReturn((Path) villagePath);
        when(villagePath.get("id")).thenReturn((Path) villageIdPath);
        when(aliasRoot.get("name")).thenReturn((Path) aliasName);
        when(root.get("nameAr")).thenReturn((Path) nameAr);
        when(root.get("nameEn")).thenReturn((Path) nameEn);
        when(root.get("id")).thenReturn((Path) idPath);
        when(idPath.in(eq(subquery))).thenReturn(inPred);
        when(cb.function(eq("qaryati_search_normalize"), eq(String.class), any())).thenReturn(normExpr);
        when(cb.equal(eq(normExpr), eq("battir"))).thenReturn(eqPred);
        when(cb.or(any(), any(), any())).thenReturn(orPred);

        Predicate predicate = spec.toPredicate(root, query, cb);
        assertThat(predicate).isSameAs(orPred);
        verify(cb, times(3)).equal(normExpr, "battir");
        verify(cb, never()).like(any(), anyString(), anyChar());
    }
}
