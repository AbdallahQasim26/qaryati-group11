package com.group11.qaryati.village;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Repository for Village entities with optimized GIN Trigram index support for fast Arabic and English substring search.
 *
 * @author AliFoq
 */
public interface VillageRepository extends JpaRepository<Village, Long> {

    @Override
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths="locality")
    java.util.Optional<Village> findById(Long id);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths="locality")
    java.util.List<Village> findTop1000ByOrderByIdAsc();

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths="locality")
    @Query("""
        SELECT v FROM Village v LEFT JOIN v.locality l
        WHERE (
            :name = ''
            OR v.id IN (
                SELECT a.id FROM Village a WHERE cast(function('qaryati_search_normalize',a.nameAr) AS String) LIKE :pattern ESCAPE '!'
                UNION
                SELECT e.id FROM Village e WHERE cast(function('qaryati_search_normalize',e.nameEn) AS String) LIKE :pattern ESCAPE '!'
                UNION
                SELECT n.village.id FROM VillageName n WHERE cast(function('qaryati_search_normalize',n.name) AS String) LIKE :pattern ESCAPE '!'
            )
        )
        AND (:localityType = '' OR l.localityType = :localityType)
        AND (:historicalStatus = '' OR coalesce(l.historicalStatus,'UNKNOWN') = :historicalStatus)
        AND (:historicalDistrict = '' OR function('qaryati_region_key',l.historicalDistrict) = function('qaryati_region_key',:historicalDistrict))
        AND (
            :governorate = ''
            OR function('qaryati_region_key',v.governorate) = function('qaryati_region_key',:governorate)
        )
        """)
    Page<Village> searchVillages(
            @Param("name") String name,
            @Param("pattern") String pattern,
            @Param("governorate") String governorate,
            @Param("localityType") String localityType,
            @Param("historicalStatus") String historicalStatus,
            @Param("historicalDistrict") String historicalDistrict,
            Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths="locality")
    @Query("""
        SELECT v FROM Village v LEFT JOIN v.locality l
        WHERE v.id IN (
            SELECT a.id FROM Village a WHERE cast(function('qaryati_search_normalize',a.nameAr) AS String) LIKE :pattern ESCAPE '!'
            UNION
            SELECT e.id FROM Village e WHERE cast(function('qaryati_search_normalize',e.nameEn) AS String) LIKE :pattern ESCAPE '!'
            UNION
            SELECT n.village.id FROM VillageName n WHERE cast(function('qaryati_search_normalize',n.name) AS String) LIKE :pattern ESCAPE '!'
        )
        AND (:localityType = '' OR l.localityType = :localityType)
        AND (:historicalStatus = '' OR coalesce(l.historicalStatus,'UNKNOWN') = :historicalStatus)
        AND (:historicalDistrict = '' OR function('qaryati_region_key',l.historicalDistrict) = function('qaryati_region_key',:historicalDistrict))
        AND (:governorate = '' OR function('qaryati_region_key',v.governorate) = function('qaryati_region_key',:governorate))
        """)
    Page<Village> searchAnchoredVillages(
            @Param("pattern") String pattern,
            @Param("governorate") String governorate,
            @Param("localityType") String localityType,
            @Param("historicalStatus") String historicalStatus,
            @Param("historicalDistrict") String historicalDistrict,
            Pageable pageable);
}
