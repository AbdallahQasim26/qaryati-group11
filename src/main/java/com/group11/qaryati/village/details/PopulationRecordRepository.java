package com.group11.qaryati.village.details;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PopulationRecordRepository extends JpaRepository<PopulationRecord, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "source")
    List<PopulationRecord> findByVillage_IdOrderByReferenceYearDescIdDesc(Long villageId);

    // Native SQL example required by the project specification.
    @Query(value = """
            SELECT * FROM village_population
            WHERE village_id = :villageId
            ORDER BY reference_year DESC, id DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<PopulationRecord> findLatest(@Param("villageId") Long villageId);
}
