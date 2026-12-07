package com.group11.qaryati.village.details;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
    public List<VillageProfileResponse.NameItem> names(
            @PathVariable Long villageId,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return service.getNames(villageId, limit, offset);
    }

    @GetMapping("/population")
    public List<VillageProfileResponse.PopulationItem> population(
            @PathVariable Long villageId,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return service.getPopulation(villageId, limit, offset);
    }

    /** Returns the latest recorded population observation for the locality. */
    @GetMapping("/population/latest")
    public ResponseEntity<VillageProfileResponse.PopulationItem> latest(@PathVariable Long villageId) {
        return service.getLatestPopulation(villageId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/history")
    public List<VillageProfileResponse.HistoryItem> history(
            @PathVariable Long villageId,
            @RequestParam(name = "limit", defaultValue = "100") Integer limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return service.getHistory(villageId, limit, offset);
    }

    @GetMapping("/landmarks")
    public List<VillageProfileResponse.LandmarkItem> landmarks(
            @PathVariable Long villageId,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return service.getLandmarks(villageId, limit, offset);
    }

    @GetMapping("/sources")
    public List<VillageProfileResponse.SourceItem> sources(
            @PathVariable Long villageId,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return service.getSources(villageId, limit, offset);
    }

    @GetMapping("/agriculture")
    public List<VillageProfileResponse.AgricultureItem> agriculture(
            @PathVariable Long villageId,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return service.getAgriculture(villageId, limit, offset);
    }

    @GetMapping("/facilities")
    public List<VillageProfileResponse.FacilityItem> facilities(
            @PathVariable Long villageId,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return service.getFacilities(villageId, limit, offset);
    }

    @GetMapping("/cultural-heritage")
    public List<VillageProfileResponse.CulturalHeritageItem> culturalHeritage(
            @PathVariable Long villageId,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return service.getCulturalHeritage(villageId, limit, offset);
    }
}
