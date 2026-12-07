package com.group11.qaryati.village.details;

import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.config.CacheConfig;
import java.util.List;
import java.util.Optional;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
public class VillageProfileService {

    private static final int MAX_SECTION_LIMIT = 200;
    private final VillageProfileQueryRepository queries;

    public VillageProfileService(VillageProfileQueryRepository queries) {
        this.queries = queries;
    }

    private void requireVillageExists(Long villageId) {
        validateVillageId(villageId);
        if (!queries.villageExistsById(villageId)) {
            throw new ResourceNotFoundException("Village not found");
        }
    }

    @Cacheable(cacheNames = CacheConfig.VILLAGE_PROFILES, key = "#villageId", condition = "@cacheGuard.shouldCache() && #villageId != null")
    public VillageProfileResponse getProfile(Long villageId) {
        validateVillageId(villageId);
        VillageProfileQueryRepository.BaseProfileRow baseProfile = queries.findBaseProfile(villageId)
                .orElseThrow(() -> new ResourceNotFoundException("Village not found"));
        return new VillageProfileResponse(
                baseProfile.id(),
                baseProfile.nameAr(),
                baseProfile.nameEn(),
                baseProfile.governorate(),
                queries.findNames(villageId),
                queries.findPopulation(villageId),
                queries.findHistory(villageId),
                queries.findLandmarks(villageId),
                queries.findSources(villageId),
                baseProfile.latitude(),
                baseProfile.longitude(),
                baseProfile.locationDescription(),
                baseProfile.nameOrigin(),
                queries.findAgriculture(villageId),
                queries.findFacilities(villageId),
                baseProfile.revision(),
                baseProfile.locationSource(),
                baseProfile.localityType(),
                baseProfile.historicalStatus(),
                baseProfile.historicalDistrict(),
                baseProfile.verifiedOn(),
                queries.findExternalIds(villageId),
                baseProfile.localitySources(),
                baseProfile.historicalOverview(),
                baseProfile.municipalAffiliation(),
                baseProfile.subDistrict(),
                baseProfile.topography(),
                baseProfile.elevationMeters(),
                baseProfile.landAreaDunums(),
                queries.findCulturalHeritage(villageId));
    }

    public List<VillageProfileResponse.NameItem> getNames(Long villageId) {
        return getNames(villageId, null, 0);
    }

    public List<VillageProfileResponse.NameItem> getNames(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        validateSectionPagination(limit, offset);
        return queries.findNames(villageId, limit, offset);
    }

    public List<VillageProfileResponse.PopulationItem> getPopulation(Long villageId) {
        return getPopulation(villageId, null, 0);
    }

    public List<VillageProfileResponse.PopulationItem> getPopulation(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        validateSectionPagination(limit, offset);
        return queries.findPopulation(villageId, limit, offset);
    }

    public Optional<VillageProfileResponse.PopulationItem> getLatestPopulation(Long villageId) {
        validateVillageId(villageId);
        return Optional.ofNullable(queries.findLatestPopulation(villageId)
                .orElseThrow(() -> new ResourceNotFoundException("Village not found"))
                .population());
    }

    public List<VillageProfileResponse.HistoryItem> getHistory(Long villageId) {
        return getHistory(villageId, null, 0);
    }

    public List<VillageProfileResponse.HistoryItem> getHistory(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        validateSectionPagination(limit, offset);
        return queries.findHistory(villageId, limit, offset);
    }

    public List<VillageProfileResponse.LandmarkItem> getLandmarks(Long villageId) {
        return getLandmarks(villageId, null, 0);
    }

    public List<VillageProfileResponse.LandmarkItem> getLandmarks(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        validateSectionPagination(limit, offset);
        return queries.findLandmarks(villageId, limit, offset);
    }

    public List<VillageProfileResponse.SourceItem> getSources(Long villageId) {
        return getSources(villageId, null, 0);
    }

    public List<VillageProfileResponse.SourceItem> getSources(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        validateSectionPagination(limit, offset);
        return queries.findSources(villageId, limit, offset);
    }

    public List<VillageProfileResponse.AgricultureItem> getAgriculture(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        validateSectionPagination(limit, offset);
        return queries.findAgriculture(villageId, limit, offset);
    }

    public List<VillageProfileResponse.FacilityItem> getFacilities(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        validateSectionPagination(limit, offset);
        return queries.findFacilities(villageId, limit, offset);
    }

    public List<VillageProfileResponse.CulturalHeritageItem> getCulturalHeritage(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        validateSectionPagination(limit, offset);
        return queries.findCulturalHeritage(villageId, limit, offset);
    }

    private static void validateSectionPagination(Integer limit, int offset) {
        if (offset < 0 || (limit != null && (limit < 1 || limit > MAX_SECTION_LIMIT))) {
            throw new ValidationException("Invalid section pagination (limit 1-" + MAX_SECTION_LIMIT + ", offset >= 0)");
        }
    }

    private static void validateVillageId(Long villageId) {
        if (villageId == null || villageId <= 0) {
            throw new ValidationException("Locality ID must be a positive integer");
        }
    }
}
