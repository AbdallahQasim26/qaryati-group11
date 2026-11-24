package com.group11.qaryati.village;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.core.PropertyPath;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.config.QaryatiProperties;
import com.group11.qaryati.village.spec.VillageSpecifications;

/**
 * Service orchestrating locality queries, searches, and profile mappings.
 * Configured with type-safe parameters via QaryatiProperties by AliFoq.
 * 
 * @author AliFoq
 */
@Service
public class VillageService {

    private final VillageRepository villageRepository;
    private final QaryatiProperties properties;

    public VillageService(VillageRepository villageRepository) {
        this(villageRepository, new QaryatiProperties(null, null, null));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public VillageService(VillageRepository villageRepository, QaryatiProperties properties) {
        this.villageRepository = villageRepository;
        this.properties = properties != null ? properties : new QaryatiProperties(null, null, null);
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
                .orElseThrow(() -> new ResourceNotFoundException("Village not found"));
    }

    public VillagePageResponse searchVillages(
            String name, String governorate, int page, int size, String sortBy) {
        return searchVillages(name, governorate, page, size, sortBy, "", "", "");
    }

    public VillagePageResponse searchVillages(String name, String governorate, int page, int size,
            String sortBy, String localityType, String historicalStatus, String historicalDistrict) {
        return searchVillages(name,governorate,page,size,sortBy,localityType,historicalStatus,historicalDistrict,"CONTAINS");
    }

    public VillagePageResponse searchVillages(String name, String governorate, int page, int size,
            String sortBy, String localityType, String historicalStatus, String historicalDistrict,String match) {
        return searchVillages(name,governorate,page,size,sortBy,localityType,historicalStatus,historicalDistrict,match,"ASC");
    }

    public VillagePageResponse searchVillages(String name, String governorate, int page, int size,
            String sortBy, String localityType, String historicalStatus, String historicalDistrict,String match,String direction) {
        localityType=clean(localityType).toUpperCase(java.util.Locale.ROOT);
        historicalStatus=clean(historicalStatus).toUpperCase(java.util.Locale.ROOT);
        match=clean(match).toUpperCase(java.util.Locale.ROOT);
        validateClassification(localityType, historicalStatus);

        int maxPageSize = properties.search().maxPageSize();
        if (page < 0 || size < 1 || size > maxPageSize || (long)page*size>Integer.MAX_VALUE) {
            throw new ValidationException("Invalid page or size");
        }

        Sort order = switch (sortBy) {
            case "id" -> Sort.by(PropertyPath.of((Village village) -> village.getId())).ascending();
            case "nameAr" -> Sort.by(PropertyPath.of((Village village) -> village.getNameAr())).ascending();
            case "nameEn" -> Sort.by(PropertyPath.of((Village village) -> village.getNameEn())).ascending();
            case "governorate" -> Sort.by(PropertyPath.of((Village village) -> village.getGovernorate())).ascending();
            default -> throw new ValidationException("Invalid sort field");
        };
        if ("DESC".equalsIgnoreCase(direction)) order=order.descending();
        else if (!"ASC".equalsIgnoreCase(direction)) throw new ValidationException("Invalid sort direction (ASC, DESC)");

        PageRequest pageable = PageRequest.of(
                page, size, sortBy.equals("id")?order:order.and(Sort.by(PropertyPath.of((Village village) -> village.getId())).ascending()));

        String search = NameSearch.clean(name, properties.search().maxNameLength(), "name");
        String region = NameSearch.clean(governorate,100,"governorate");
        String district = NameSearch.clean(historicalDistrict,100,"historicalDistrict");

        // Dynamically compose specifications using allOf (.and() logic) (AliFoq)
        Specification<Village> spec = Specification.allOf(
                VillageSpecifications.withNormalizedName(search, match),
                VillageSpecifications.withGovernorate(region),
                VillageSpecifications.withHistoricalDistrict(district),
                VillageSpecifications.withLocalityType(clean(localityType)),
                VillageSpecifications.withHistoricalStatus(clean(historicalStatus))
        );

        Page<Village> matches = villageRepository.findAll(spec, pageable);
        Page<VillageResponse> results = matches.map(this::toResponse);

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
            throw new ValidationException("Invalid locality classification");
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
