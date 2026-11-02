package com.group11.qaryati.village.details;

import com.group11.qaryati.source.Source;
import com.group11.qaryati.village.Village;
import com.group11.qaryati.village.VillageRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
public class VillageProfileService {
    private final VillageRepository villages;
    private final VillageNameRepository names;
    private final PopulationRecordRepository population;
    private final HistoryEventRepository history;
    private final LandmarkRepository landmarks;
    private final VillageReferenceRepository references;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final com.group11.qaryati.village.map.VillageMapService map;

    public VillageProfileService(VillageRepository villages, VillageNameRepository names,
            PopulationRecordRepository population, HistoryEventRepository history,
            LandmarkRepository landmarks, VillageReferenceRepository references,
            org.springframework.jdbc.core.JdbcTemplate jdbc,
            com.group11.qaryati.village.map.VillageMapService map) {
        this.villages = villages;
        this.names = names;
        this.population = population;
        this.history = history;
        this.landmarks = landmarks;
        this.references = references;
        this.jdbc = jdbc;
        this.map = map;
    }

    private Village requireVillage(Long villageId) {
        return villages.findById(villageId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Village not found"));
    }

    public VillageProfileResponse getProfile(Long villageId) {
        Village village = requireVillage(villageId);
        return new VillageProfileResponse(
                village.getId(), village.getNameAr(), village.getNameEn(),
                village.getGovernorate(), getNames(villageId), getPopulation(villageId),
                getHistory(villageId), getLandmarks(villageId), getSources(villageId),
                village.getLatitude(), village.getLongitude(), village.getLocationDescription(),
                village.getNameOrigin(), jdbc.query("""
                    SELECT a.id, a.item_name, a.description, s.title, s.url
                    FROM village_agriculture a LEFT JOIN sources s ON s.id = a.source_id
                    WHERE a.village_id = ? ORDER BY a.id
                    """, (rs, i) -> new VillageProfileResponse.AgricultureItem(rs.getLong("id"),
                        rs.getString("item_name"), rs.getString("description"),
                        rs.getString("title"), rs.getString("url")), villageId),
                jdbc.query("""
                    SELECT f.id, f.facility_name, f.facility_type, f.description, s.title, s.url
                    FROM village_facilities f LEFT JOIN sources s ON s.id = f.source_id
                    WHERE f.village_id = ? ORDER BY f.id
                    """, (rs, i) -> new VillageProfileResponse.FacilityItem(rs.getLong("id"),
                        rs.getString("facility_name"), rs.getString("facility_type"),
                        rs.getString("description"), rs.getString("title"), rs.getString("url")), villageId),
                jdbc.queryForObject("SELECT md5(to_jsonb(v)::text) FROM villages v WHERE id = ?",
                        String.class, villageId),
                map.getLocationSource(villageId).orElse(null), village.getLocalityType(),
                village.getHistoricalStatus(), village.getHistoricalDistrict(), village.getVerifiedOn(),
                jdbc.query("SELECT e.provider,e.external_id,s.title,s.url FROM locality_external_ids e JOIN sources s ON s.id=e.source_id WHERE e.village_id=? ORDER BY e.provider",
                    (rs,i) -> new VillageProfileResponse.ExternalId(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4)),villageId),
                jdbc.query("SELECT s.title,s.url,c.title AS classification_title,c.url AS classification_url FROM locality_metadata m JOIN sources s ON s.id=m.identity_source_id LEFT JOIN sources c ON c.id=m.classification_source_id WHERE m.village_id=?",
                    (rs,i)->new VillageProfileResponse.LocalitySources(new VillageProfileResponse.FactSource(rs.getString(1),rs.getString(2)),
                        rs.getString(3)==null?null:new VillageProfileResponse.FactSource(rs.getString(3),rs.getString(4))),villageId).stream().findFirst().orElse(null));
    }

    public List<VillageProfileResponse.NameItem> getNames(Long villageId) {
        requireVillage(villageId);
        return jdbc.query("SELECT n.id,n.name,n.language_code,n.name_kind,s.title,s.url FROM village_names n LEFT JOIN sources s ON s.id=n.source_id WHERE village_id=? ORDER BY n.id",
                (rs,i)->new VillageProfileResponse.NameItem(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6)),villageId);
    }

    public List<VillageProfileResponse.PopulationItem> getPopulation(Long villageId) {
        requireVillage(villageId);
        return population.findByVillage_IdOrderByReferenceYearDescIdDesc(villageId).stream()
                .map(this::toPopulation).toList();
    }

    public Optional<VillageProfileResponse.PopulationItem> getLatestPopulation(Long villageId) {
        requireVillage(villageId);
        return population.findLatest(villageId).map(this::toPopulation);
    }

    public List<VillageProfileResponse.HistoryItem> getHistory(Long villageId) {
        requireVillage(villageId);
        return history.findByVillage_IdOrderByIdDesc(villageId).stream()
                .map(h -> new VillageProfileResponse.HistoryItem(h.getId(), h.getEventYear(),
                        h.getTitle(), h.getDescription(), h.getSource().getTitle(),
                        h.getSource().getUrl())).toList();
    }

    public List<VillageProfileResponse.LandmarkItem> getLandmarks(Long villageId) {
        requireVillage(villageId);
        return landmarks.findByVillage_IdOrderByIdAsc(villageId).stream()
                .map(l -> new VillageProfileResponse.LandmarkItem(l.getId(), l.getName(),
                        l.getCategory(), l.getDescription(),
                        l.getSource() == null ? null : l.getSource().getTitle(),
                        l.getSource() == null ? null : l.getSource().getUrl())).toList();
    }

    public List<VillageProfileResponse.SourceItem> getSources(Long villageId) {
        requireVillage(villageId);
        return references.findByVillage_IdOrderByIdAsc(villageId).stream()
                .map(r -> {
                    Source s = r.getSource();
                    return new VillageProfileResponse.SourceItem(s.getId(), s.getTitle(),
                            s.getPublisher(), s.getUrl(), r.getReferenceNote());
                }).toList();
    }

    private VillageProfileResponse.PopulationItem toPopulation(PopulationRecord r) {
        return new VillageProfileResponse.PopulationItem(r.getId(), r.getPopulationCount(),
                r.getReferenceYear(), r.getSource().getTitle(), r.getSource().getUrl(), r.getNotes(), r.getObservationType());
    }
}
