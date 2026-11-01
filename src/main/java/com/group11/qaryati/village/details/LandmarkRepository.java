package com.group11.qaryati.village.details;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LandmarkRepository extends JpaRepository<Landmark, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "source")
    List<Landmark> findByVillage_IdOrderByIdAsc(Long villageId);
}
