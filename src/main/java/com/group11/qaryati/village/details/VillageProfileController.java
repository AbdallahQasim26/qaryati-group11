package com.group11.qaryati.village.details;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/villages/{villageId}")
public class VillageProfileController {
    private final VillageProfileService service;

    public VillageProfileController(VillageProfileService service) {
        this.service = service;
    }

    @GetMapping("/profile")
    public VillageProfileResponse profile(@PathVariable Long villageId) {
        return service.getProfile(villageId);
    }

    @GetMapping("/names")
    public List<VillageProfileResponse.NameItem> names(@PathVariable Long villageId) {
        return service.getNames(villageId);
    }

    @GetMapping("/population")
    public List<VillageProfileResponse.PopulationItem> population(@PathVariable Long villageId) {
        return service.getPopulation(villageId);
    }

    @GetMapping("/population/latest")
    public ResponseEntity<VillageProfileResponse.PopulationItem> latest(@PathVariable Long villageId) {
        return service.getLatestPopulation(villageId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/history")
    public List<VillageProfileResponse.HistoryItem> history(@PathVariable Long villageId) {
        return service.getHistory(villageId);
    }

    @GetMapping("/landmarks")
    public List<VillageProfileResponse.LandmarkItem> landmarks(@PathVariable Long villageId) {
        return service.getLandmarks(villageId);
    }

    @GetMapping("/sources")
    public List<VillageProfileResponse.SourceItem> sources(@PathVariable Long villageId) {
        return service.getSources(villageId);
    }
}
