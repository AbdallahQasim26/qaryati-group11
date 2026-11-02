package com.group11.qaryati.village;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VillageRepository extends JpaRepository<Village, Long> {

    @Query("""
        SELECT v FROM Village v
        WHERE (
            :name = ''
            OR CAST(FUNCTION('translate', LOWER(v.nameAr), 'أإآىة', 'ااايه') AS String)
                LIKE CAST(FUNCTION('translate', LOWER(CONCAT('%', :name, '%')), 'أإآىة', 'ااايه') AS String) ESCAPE '\\'
            OR CAST(FUNCTION('translate', LOWER(v.nameEn), 'أإآىة', 'ااايه') AS String)
                LIKE CAST(FUNCTION('translate', LOWER(CONCAT('%', :name, '%')), 'أإآىة', 'ااايه') AS String) ESCAPE '\\'
        )
        AND (
            :governorate = ''
            OR LOWER(v.governorate) = LOWER(:governorate)
        )
        """)
    Page<Village> searchVillages(
            @Param("name") String name,
            @Param("governorate") String governorate,
            Pageable pageable);
}
