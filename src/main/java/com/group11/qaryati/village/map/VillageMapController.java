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
            @RequestParam(name = "governorate", defaultValue = "") String governorate,
            @RequestParam(name = "localityType", defaultValue = "") String localityType,
            @RequestParam(name = "historicalStatus", defaultValue = "") String historicalStatus,
            @RequestParam(name = "historicalDistrict", defaultValue = "") String historicalDistrict,
            @RequestParam(name = "geographicRegion", defaultValue = "") String geographicRegion,
            @RequestParam(name = "limit", defaultValue = "1000") int limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset,
            @RequestParam(name = "minLat", required = false) Double minLat,
            @RequestParam(name = "maxLat", required = false) Double maxLat,
            @RequestParam(name = "minLon", required = false) Double minLon,
            @RequestParam(name = "maxLon", required = false) Double maxLon) {
        return geographicRegion.isBlank()
                ? service.getMapVillages(name, governorate, localityType, historicalStatus, historicalDistrict,
                        limit, offset, minLat, maxLat, minLon, maxLon)
                : service.getMapVillages(name, governorate, localityType, historicalStatus, historicalDistrict,
                        limit, offset, minLat, maxLat, minLon, maxLon, geographicRegion);
    }

    @GetMapping("/coverage")
    public VillageMapService.Coverage coverage(@RequestParam(name = "geographicRegion", defaultValue = "") String geographicRegion) {
        return service.coverage(geographicRegion);
    }

    @GetMapping("/{id}/nearby")
    public VillageMapDtos.NearbyResponse nearby(
            @PathVariable("id") Long id,
            @RequestParam(name = "radiusKm", defaultValue = "20") double radiusKm) {
        return service.getNearbyVillages(id, radiusKm);
    }
}
