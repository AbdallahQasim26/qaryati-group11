package com.group11.qaryati.village.details;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VillageNameRepository extends JpaRepository<VillageName, Long> {
    List<VillageName> findByVillage_IdOrderByIdAsc(Long villageId);
}
