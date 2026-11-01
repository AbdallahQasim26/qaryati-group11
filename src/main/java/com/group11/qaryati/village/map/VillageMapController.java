package com.group11.qaryati.village.map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/villages")
public class VillageMapController {
    private final VillageMapService service;

    public VillageMapController(VillageMapService service) {
        this.service = service;
    }

    @GetMapping("/map")
    public VillageMapDtos.MapResponse map(
            @RequestParam(name = "name", defaultValue = "") String name,
            @RequestParam(name = "governorate", defaultValue = "") String governorate) {
        return service.getMapVillages(name, governorate);
    }

    @GetMapping("/{id}/nearby")
    public VillageMapDtos.NearbyResponse nearby(
            @PathVariable("id") Long id,
            @RequestParam(name = "radiusKm", defaultValue = "20") double radiusKm) {
        return service.getNearbyVillages(id, radiusKm);
    }
}
