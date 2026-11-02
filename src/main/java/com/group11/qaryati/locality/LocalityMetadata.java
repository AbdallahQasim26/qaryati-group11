package com.group11.qaryati.locality;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name="locality_metadata")
public class LocalityMetadata {
    @Id @Column(name="village_id") private Long id;
    @Column(name="locality_type") private String localityType;
    @Column(name="historical_status") private String historicalStatus;
    @Column(name="historical_district") private String historicalDistrict;
    @Column(name="verified_on") private LocalDate verifiedOn;
    public String getLocalityType() { return localityType; }
    public String getHistoricalStatus() { return historicalStatus; }
    public String getHistoricalDistrict() { return historicalDistrict; }
    public LocalDate getVerifiedOn() { return verifiedOn; }
}
