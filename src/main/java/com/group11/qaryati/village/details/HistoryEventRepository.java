package com.group11.qaryati.village.details;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HistoryEventRepository extends JpaRepository<HistoryEvent, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "source")
    List<HistoryEvent> findByVillage_IdOrderByIdDesc(Long villageId);
}
