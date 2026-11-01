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
        return villageRepository.findAll()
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

        Page<VillageResponse> results = villageRepository.searchVillages(
                likePattern(name),
                clean(governorate),
                pageable).map(this::toResponse);

        return new VillagePageResponse(
                results.getContent(),
                results.getNumber(),
                results.getSize(),
                results.getTotalElements(),
                results.getTotalPages());
    }

    /** So that % and _ in a search are plain text, as on the map. */
    private static String likePattern(String name) {
        return clean(name).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** PostgreSQL rejects NUL in text parameters; it can never match a stored value anyway. */
    private static String clean(String value) {
        return value == null ? "" : value.replace("\u0000", "").trim();
    }

    private VillageResponse toResponse(Village village) {
        return new VillageResponse(
                village.getId(),
                village.getNameAr(),
                village.getNameEn(),
                village.getGovernorate());
    }
}
