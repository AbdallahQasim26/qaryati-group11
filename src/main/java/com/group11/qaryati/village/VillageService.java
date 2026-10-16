
package com.group11.qaryati.village;

import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class VillageService {

    private final VillageRepository villageRepository;

    public VillageService(VillageRepository villageRepository) {
        this.villageRepository = villageRepository;
    }

    public List<VillageResponse> getVillages() {

        return villageRepository.findAll()
                .stream()
                .map(village -> new VillageResponse(
                        village.getId(),
                        village.getNameAr(),
                        village.getNameEn(),
                        village.getGovernorate()
                ))
                .toList();
    }
}
