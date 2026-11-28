package com.group11.qaryati.locality;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "locality_metadata")
public class LocalityMetadata {
    @Id @Column(name = "village_id") private Long id;
    @Column(name = "locality_type") private String localityType;
    @Column(name = "historical_status") private String historicalStatus;
    @Column(name = "historical_district") private String historicalDistrict;
    @Column(name = "geographic_region") private String geographicRegion;
    @Column(name = "verified_on") private LocalDate verifiedOn;
    @Column(name = "historical_overview") private String historicalOverview;
    @Column(name = "municipal_affiliation") private String municipalAffiliation;
    @Column(name = "sub_district") private String subDistrict;
    @Column(name = "topography") private String topography;
    @Column(name = "elevation_meters") private Integer elevationMeters;
    @Column(name = "land_area_dunums") private BigDecimal landAreaDunums;

    public String getLocalityType() { return localityType; }
    public String getHistoricalStatus() { return historicalStatus; }
    public String getHistoricalDistrict() { return historicalDistrict; }
    public String getGeographicRegion() { return geographicRegion; }
    public LocalDate getVerifiedOn() { return verifiedOn; }
    public String getHistoricalOverview() { return historicalOverview; }
    public String getMunicipalAffiliation() { return municipalAffiliation; }
    public String getSubDistrict() { return subDistrict; }
    public String getTopography() { return topography; }
    public Integer getElevationMeters() { return elevationMeters; }
    public BigDecimal getLandAreaDunums() { return landAreaDunums; }
}
