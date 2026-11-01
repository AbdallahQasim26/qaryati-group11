package com.group11.qaryati.village.details;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VillageReferenceRepository extends JpaRepository<VillageReference, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "source")
    List<VillageReference> findByVillage_IdOrderByIdAsc(Long villageId);
}
