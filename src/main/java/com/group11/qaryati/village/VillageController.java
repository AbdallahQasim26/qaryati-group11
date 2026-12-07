package com.group11.qaryati.village;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/villages")
public class VillageController {

    private final VillageService villageService;

    public VillageController(VillageService villageService) {
        this.villageService = villageService;
    }

    @GetMapping
    public List<VillageResponse> getVillages() {
        return villageService.getVillages();
    }

    @GetMapping("/{id}")
    @Operation(description = "Returns the locality identified by its ID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Locality returned successfully."),
            @ApiResponse(responseCode = "400", description = "The locality ID is invalid."),
            @ApiResponse(responseCode = "404", description = "No locality exists with the requested ID."),
            @ApiResponse(responseCode = "500", description = "An unexpected server error occurred.")
    })
    public VillageResponse getVillageById(@PathVariable("id") Long id) {
        return villageService.getVillageById(id);
    }

    @GetMapping("/search")
    public VillagePageResponse searchVillages(
            @RequestParam(name = "name", defaultValue = "") String name,
            @RequestParam(name = "governorate", defaultValue = "") String governorate,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "6") int size,
            @RequestParam(name = "sortBy", defaultValue = "nameAr") String sortBy,
            @RequestParam(name = "localityType", defaultValue = "") String localityType,
            @RequestParam(name = "historicalStatus", defaultValue = "") String historicalStatus,
            @RequestParam(name = "historicalDistrict", defaultValue = "") String historicalDistrict,
            @RequestParam(name = "geographicRegion", defaultValue = "") String geographicRegion,
            @RequestParam(name = "match", defaultValue = "CONTAINS") String match,
            @RequestParam(name = "direction", defaultValue = "ASC") String direction) {
        return villageService.searchVillages(name, governorate, page, size, sortBy, localityType, historicalStatus, historicalDistrict,match,direction,geographicRegion);
    }
}
