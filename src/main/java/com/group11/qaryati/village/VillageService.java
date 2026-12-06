package com.group11.qaryati.village;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.core.PropertyPath;
import org.springframework.stereotype.Service;
import com.group11.qaryati.common.InputSanitizer;
import com.group11.qaryati.common.PageValidation;
import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.config.CacheConfig;
import com.group11.qaryati.config.QaryatiProperties;
import com.group11.qaryati.locality.GeographicRegion;
import com.group11.qaryati.village.spec.VillageSpecifications;

@Service
public class VillageService {

    private static final int MAX_INDEXED_CANDIDATE_IDS = 2000;
    private static final Pattern EDGE_WHITESPACE = Pattern.compile("(?U)^\\s+|\\s+$");

    private final VillageRepository villageRepository;
    private final QaryatiProperties properties;
    private final VillageSearchRepository searchCandidates;

    public VillageService(VillageRepository villageRepository) {
        this(villageRepository, QaryatiProperties.defaults(), null);
    }

    public VillageService(VillageRepository villageRepository, QaryatiProperties properties) {
        this(villageRepository, properties, null);
    }

    @Autowired
    public VillageService(VillageRepository villageRepository, QaryatiProperties properties,
            VillageSearchRepository searchCandidates) {
        this.villageRepository = villageRepository;
        this.properties = properties != null ? properties : QaryatiProperties.defaults();
        this.searchCandidates = searchCandidates;
    }

    @Cacheable(cacheNames = CacheConfig.VILLAGES_LIST, key = "'top1000'", condition = "@cacheGuard.shouldCache()")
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
        return searchVillages(name, governorate, page, size, sortBy, localityType, historicalStatus, historicalDistrict, "CONTAINS");
    }

    public VillagePageResponse searchVillages(String name, String governorate, int page, int size,
            String sortBy, String localityType, String historicalStatus, String historicalDistrict, String match) {
        return searchVillages(name, governorate, page, size, sortBy, localityType, historicalStatus, historicalDistrict, match, "ASC");
    }

    public VillagePageResponse searchVillages(String name, String governorate, int page, int size,
            String sortBy, String localityType, String historicalStatus, String historicalDistrict, String match, String direction) {
        return searchVillages(name, governorate, page, size, sortBy, localityType, historicalStatus, historicalDistrict, match, direction, "");
    }

    public VillagePageResponse searchVillages(String name, String governorate, int page, int size,
            String sortBy, String localityType, String historicalStatus, String historicalDistrict, String match, String direction,
            String geographicRegion) {
        String coverage = GeographicRegion.filter(geographicRegion);
        localityType = clean(localityType).toUpperCase(java.util.Locale.ROOT);
        historicalStatus = clean(historicalStatus).toUpperCase(java.util.Locale.ROOT);
        match = clean(match).toUpperCase(java.util.Locale.ROOT);
        validateClassification(localityType, historicalStatus);

        int maxPageSize = properties.search().maxPageSize();
        PageValidation.validatePage(page, size, maxPageSize);

        Sort order = switch (sortBy) {
            case "id" -> Sort.by(PropertyPath.of((Village village) -> village.getId())).ascending();
            case "nameAr" -> Sort.by(PropertyPath.of((Village village) -> village.getNameAr())).ascending();
            case "nameEn" -> Sort.by(PropertyPath.of((Village village) -> village.getNameEn())).ascending();
            case "governorate" -> Sort.by(PropertyPath.of((Village village) -> village.getGovernorate())).ascending();
            case null, default -> throw new ValidationException("Invalid sort field");
        };
        if ("DESC".equalsIgnoreCase(direction)) order = order.descending();
        else if (!"ASC".equalsIgnoreCase(direction)) throw new ValidationException("Invalid sort direction (ASC, DESC)");

        PageRequest pageable = PageRequest.of(
                page, size, sortBy.equals("id") ? order : order.and(Sort.by(PropertyPath.of((Village village) -> village.getId())).ascending()));

        String search = cleanSearchFilter(name, properties.search().maxNameLength(), "name");
        String region = cleanSearchFilter(governorate, 100, "governorate");
        String district = cleanSearchFilter(historicalDistrict, 100, "historicalDistrict");
        NameSearch.pattern("", match);
        String normalizedSearch = NameSearch.normalize(search);
        if (!search.isEmpty() && normalizedSearch.isEmpty()) {
            return new VillagePageResponse(List.of(), page, size, 0, 0);
        }

        Specification<Village> nameSpec;
        // An unanchored pattern shorter than a trigram cannot narrow a GIN lookup.
        // Apply name matching with the other predicates so PostgreSQL can filter and page together.
        boolean shortSubstring = "CONTAINS".equals(match)
                && normalizedSearch.codePointCount(0, normalizedSearch.length()) < 3;
        if (search.isEmpty() || searchCandidates == null || shortSubstring) {
            nameSpec = VillageSpecifications.withNormalizedName(search, match);
        } else {
            List<Long> candidateIds = searchCandidates.findCandidateVillageIds(search, match, MAX_INDEXED_CANDIDATE_IDS + 1);
            if (candidateIds.isEmpty()) {
                return new VillagePageResponse(List.of(), page, size, 0, 0);
            }
            nameSpec = candidateIds.size() <= MAX_INDEXED_CANDIDATE_IDS
                    ? VillageSpecifications.withIds(candidateIds)
                    : VillageSpecifications.withNormalizedName(search, match);
        }

        Specification<Village> spec = Specification.allOf(
                nameSpec,
                VillageSpecifications.withGovernorate(region),
                VillageSpecifications.withHistoricalDistrict(district),
                VillageSpecifications.withGeographicRegion(coverage),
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
        return InputSanitizer.trimOrEmpty(value);
    }

    private static String cleanSearchFilter(String value, int maximum, String field) {
        String trimmed = EDGE_WHITESPACE.matcher(clean(value)).replaceAll("");
        return NameSearch.clean(trimmed, maximum, field);
    }

    public static void validateClassification(String type, String status) {
        if ((!clean(type).isEmpty() && !List.of("CITY", "TOWN", "VILLAGE", "HAMLET", "CAMP", "OTHER").contains(type))
                || (!clean(status).isEmpty() && !List.of("CURRENT", "HISTORICAL", "DEPOPULATED", "DESTROYED", "UNKNOWN").contains(status))) {
            throw new ValidationException("Invalid locality classification");
        }
    }

    private VillageResponse toResponse(Village village) {
        return new VillageResponse(
                village.getId(),
                village.getNameAr(),
                village.getNameEn(),
                village.getGovernorate(),
                village.getLocalityType(),
                village.getHistoricalStatus(),
                village.getHistoricalDistrict(),
                village.getGeographicRegion(),
                village.getVerifiedOn());
    }
}
