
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
        Village village = villageRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Village not found"
                ));

        return toResponse(village);
    }

    public VillagePageResponse searchVillages(
            String name,
            String governorate,
            int page,
            int size,
            String sortBy
    ) {

        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Invalid page or size"
            );
        }

        if (!List.of("id", "nameAr", "nameEn", "governorate")
                .contains(sortBy)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Invalid sort field"
            );
        }

        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(sortBy).ascending()
        );

        Page<VillageResponse> results = villageRepository
                .searchVillages(
                        name == null ? "" : name.trim(),
                        governorate == null ? "" : governorate.trim(),
                        pageable
                )
                .map(this::toResponse);

        return new VillagePageResponse(
                results.getContent(),
                results.getNumber(),
                results.getSize(),
                results.getTotalElements(),
                results.getTotalPages()
        );
    }

    private VillageResponse toResponse(Village village) {
        return new VillageResponse(
                village.getId(),
                village.getNameAr(),
                village.getNameEn(),
                village.getGovernorate()
        );
    }
}
