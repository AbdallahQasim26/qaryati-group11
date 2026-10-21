
package com.group11.qaryati.village;

import java.util.List;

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
    public VillageResponse getVillageById(
            @PathVariable Long id) {

        return villageService.getVillageById(id);
    }

    @GetMapping("/search")
    public VillagePageResponse searchVillages(
            @RequestParam(defaultValue = "") String name,
            @RequestParam(defaultValue = "") String governorate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "nameAr") String sortBy) {

        return villageService.searchVillages(
                name, governorate, page, size, sortBy
        );
    }
}
