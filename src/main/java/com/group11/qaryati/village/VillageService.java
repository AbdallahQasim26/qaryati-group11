package com.group11.qaryati.village;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class VillageService {

    private final VillageRepository villageRepository;

    public VillageService(VillageRepository villageRepository) {
        this.villageRepository = villageRepository;
    }

    public List<VillageResponse> getVillages() {
        return villageRepository.findTop1000ByOrderByIdAsc()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public VillageResponse getVillageById(Long id) {
        return villageRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Village not found"));
    }

    public VillagePageResponse searchVillages(
            String name, String governorate, int page, int size, String sortBy) {
        return searchVillages(name, governorate, page, size, sortBy, "", "", "");
    }

    public VillagePageResponse searchVillages(String name, String governorate, int page, int size,
            String sortBy, String localityType, String historicalStatus, String historicalDistrict) {
        validateClassification(localityType, historicalStatus);

        if (page < 0 || size < 1 || size > 50) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Invalid page or size");
        }

        if (!List.of("id", "nameAr", "nameEn", "governorate").contains(sortBy)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Invalid sort field");
        }

        PageRequest pageable = PageRequest.of(
                page, size, Sort.by(sortBy).ascending().and(Sort.by("id")));

        String search = clean(name);
        String normalized = com.group11.qaryati.locality.LocalityImporter.normalizeSearch(search);
        if (!search.isEmpty() && normalized.isEmpty()) normalized = "\uFFFF";
        String pattern = "%" + normalized.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        Page<VillageResponse> results = villageRepository.searchVillages(
                search, pattern,
                clean(governorate),
                clean(localityType), clean(historicalStatus), clean(historicalDistrict),
                pageable).map(this::toResponse);

        return new VillagePageResponse(
                results.getContent(),
                results.getNumber(),
                results.getSize(),
                results.getTotalElements(),
                results.getTotalPages());
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace("\u0000", "").trim();
    }

    public static void validateClassification(String type, String status) {
        if ((!clean(type).isEmpty() && !List.of("CITY","TOWN","VILLAGE","HAMLET","OTHER").contains(type))
                || (!clean(status).isEmpty() && !List.of("CURRENT","HISTORICAL","DEPOPULATED","DESTROYED","UNKNOWN").contains(status))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid locality classification");
        }
    }

    private VillageResponse toResponse(Village village) {
        return new VillageResponse(
                village.getId(),
                village.getNameAr(),
                village.getNameEn(),
                village.getGovernorate(), village.getLocalityType(), village.getHistoricalStatus(), village.getHistoricalDistrict());
    }
}
