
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
            OR LOWER(v.nameAr) LIKE LOWER(CONCAT('%', :name, '%'))
            OR LOWER(v.nameEn) LIKE LOWER(CONCAT('%', :name, '%'))
        )
        AND (
            :governorate = ''
            OR LOWER(v.governorate) = LOWER(:governorate)
        )
        """)
    Page<Village> searchVillages(
            @Param("name") String name,
            @Param("governorate") String governorate,
            Pageable pageable
    );
}
