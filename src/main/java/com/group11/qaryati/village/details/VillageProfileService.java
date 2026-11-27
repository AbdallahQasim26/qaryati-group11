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
        if (!queries.existsById(villageId)) {
            throw new ResourceNotFoundException("Village not found");
        }
    }

    @Cacheable(cacheNames = CacheConfig.VILLAGE_PROFILES, key = "#villageId", condition = "@cacheGuard.shouldCache() && #villageId != null")
    public VillageProfileResponse getProfile(Long villageId) {
        VillageProfileQueryRepository.BaseProfileRow base = queries.findBaseProfile(villageId)
                .orElseThrow(() -> new ResourceNotFoundException("Village not found"));
        return new VillageProfileResponse(
<<<<<<< HEAD
                base.id(),
                base.nameAr(),
                base.nameEn(),
                base.governorate(),
                queries.findNames(villageId),
                queries.findPopulation(villageId),
                queries.findHistory(villageId),
                queries.findLandmarks(villageId),
                queries.findSources(villageId),
                base.latitude(),
                base.longitude(),
                base.locationDescription(),
                base.nameOrigin(),
                queries.findAgriculture(villageId),
                queries.findFacilities(villageId),
                base.revision(),
                base.locationSource(),
                base.localityType(),
                base.historicalStatus(),
                base.historicalDistrict(),
                base.verifiedOn(),
                queries.findExternalIds(villageId),
                base.localitySources(),
                base.historicalOverview(),
                base.municipalAffiliation(),
                base.subDistrict(),
                base.topography(),
                base.elevationMeters(),
                base.landAreaDunums(),
                queries.findCulturalHeritage(villageId));
    }

    public List<VillageProfileResponse.NameItem> getNames(Long villageId) {
        return getNames(villageId, null, 0);
    }

    public List<VillageProfileResponse.NameItem> getNames(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        return slice(queries.findNames(villageId), limit, offset);
=======
                village.getId(), village.getNameAr(), village.getNameEn(),
                village.getGovernorate(), getNames(villageId), getPopulation(villageId),
                getHistory(villageId), getLandmarks(villageId), getSources(villageId),
                village.getLatitude(), village.getLongitude(), village.getLocationDescription(),
                village.getNameOrigin(), jdbc.query("""
                    SELECT a.id, a.item_name, a.description, s.title, s.url
                    FROM village_agriculture a LEFT JOIN sources s ON s.id = a.source_id
                    WHERE a.village_id = ? ORDER BY a.id
                    """, (rs, _) -> new VillageProfileResponse.AgricultureItem(rs.getLong("id"),
                        rs.getString("item_name"), rs.getString("description"),
                        rs.getString("title"), rs.getString("url")), villageId),
                jdbc.query("""
                    SELECT f.id, f.facility_name, f.facility_type, f.description, s.title, s.url
                    FROM village_facilities f LEFT JOIN sources s ON s.id = f.source_id
                    WHERE f.village_id = ? ORDER BY f.id
                    """, (rs, _) -> new VillageProfileResponse.FacilityItem(rs.getLong("id"),
                        rs.getString("facility_name"), rs.getString("facility_type"),
                        rs.getString("description"), rs.getString("title"), rs.getString("url")), villageId),
                jdbc.queryForObject("SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id = ?",
                        String.class, villageId),
                map.getLocationSource(villageId).orElse(null), village.getLocalityType(),
                village.getHistoricalStatus(), village.getHistoricalDistrict(), village.getVerifiedOn(),
                jdbc.query("SELECT e.provider,e.external_id,s.title,s.url FROM locality_external_ids e JOIN sources s ON s.id=e.source_id WHERE e.village_id=? ORDER BY e.provider",
                    (rs,_) -> new VillageProfileResponse.ExternalId(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4)),villageId),
                jdbc.query("SELECT s.title,s.url,c.title AS classification_title,c.url AS classification_url FROM locality_metadata m JOIN sources s ON s.id=m.identity_source_id LEFT JOIN sources c ON c.id=m.classification_source_id WHERE m.village_id=?",
                    (rs,_)->new VillageProfileResponse.LocalitySources(new VillageProfileResponse.FactSource(rs.getString(1),rs.getString(2)),
                        rs.getString(3)==null?null:new VillageProfileResponse.FactSource(rs.getString(3),rs.getString(4))),villageId).stream().findFirst().orElse(null));
    }

    public List<VillageProfileResponse.NameItem> getNames(Long villageId) {
        requireVillage(villageId);
        return jdbc.query("SELECT n.id,n.name,n.language_code,n.name_kind,s.title,s.url FROM village_names n LEFT JOIN sources s ON s.id=n.source_id WHERE village_id=? ORDER BY n.id",
                (rs,_)->new VillageProfileResponse.NameItem(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6)),villageId);
>>>>>>> refs/remotes/origin/main
    }

    public List<VillageProfileResponse.PopulationItem> getPopulation(Long villageId) {
        return getPopulation(villageId, null, 0);
    }

    public List<VillageProfileResponse.PopulationItem> getPopulation(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        return slice(queries.findPopulation(villageId), limit, offset);
    }

    public Optional<VillageProfileResponse.PopulationItem> getLatestPopulation(Long villageId) {
        requireVillageExists(villageId);
        return queries.findLatestPopulation(villageId);
    }

    public List<VillageProfileResponse.HistoryItem> getHistory(Long villageId) {
        return getHistory(villageId, null, 0);
    }

    public List<VillageProfileResponse.HistoryItem> getHistory(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        return slice(queries.findHistory(villageId), limit, offset);
    }

    public List<VillageProfileResponse.LandmarkItem> getLandmarks(Long villageId) {
        return getLandmarks(villageId, null, 0);
    }

    public List<VillageProfileResponse.LandmarkItem> getLandmarks(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        return slice(queries.findLandmarks(villageId), limit, offset);
    }

    public List<VillageProfileResponse.SourceItem> getSources(Long villageId) {
        return getSources(villageId, null, 0);
    }

    public List<VillageProfileResponse.SourceItem> getSources(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        return slice(queries.findSources(villageId), limit, offset);
    }

    public List<VillageProfileResponse.AgricultureItem> getAgriculture(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        return slice(queries.findAgriculture(villageId), limit, offset);
    }

    public List<VillageProfileResponse.FacilityItem> getFacilities(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        return slice(queries.findFacilities(villageId), limit, offset);
    }

    public List<VillageProfileResponse.CulturalHeritageItem> getCulturalHeritage(Long villageId, Integer limit, int offset) {
        requireVillageExists(villageId);
        return slice(queries.findCulturalHeritage(villageId), limit, offset);
    }

    private static <T> List<T> slice(List<T> items, Integer limit, int offset) {
        if (offset < 0 || (limit != null && (limit < 1 || limit > MAX_SECTION_LIMIT))) {
            throw new ValidationException("Invalid section pagination (limit 1-" + MAX_SECTION_LIMIT + ", offset >= 0)");
        }
        if (limit == null && offset == 0) {
            return items;
        }
        int start = Math.min(offset, items.size());
        int end = limit == null ? items.size() : Math.min(items.size(), start + limit);
        return items.subList(start, end);
    }
}
