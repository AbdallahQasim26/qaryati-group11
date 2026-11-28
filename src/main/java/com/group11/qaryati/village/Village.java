
package com.group11.qaryati.village;

import java.math.BigDecimal;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Id;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Column;

@Entity
@Table(name = "villages")
public class Village {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name_ar")
    private String nameAr;

    @Column(name = "name_en")
    private String nameEn;

    @Column(name = "governorate")
    private String governorate;

    private BigDecimal latitude;
    private BigDecimal longitude;

    @Column(name = "location_description")
    private String locationDescription;

    @Column(name = "name_origin")
    private String nameOrigin;

    @jakarta.persistence.OneToOne(fetch = jakarta.persistence.FetchType.LAZY)
    @jakarta.persistence.JoinColumn(name="id", referencedColumnName="village_id", insertable=false, updatable=false)
    private com.group11.qaryati.locality.LocalityMetadata locality;

    public String getLocalityType() { return locality == null ? null : locality.getLocalityType(); }
    public String getHistoricalStatus() { return locality == null ? "UNKNOWN" : locality.getHistoricalStatus(); }
    public String getHistoricalDistrict() { return locality == null ? null : locality.getHistoricalDistrict(); }
    public java.time.LocalDate getVerifiedOn() { return locality == null ? null : locality.getVerifiedOn(); }
    public String getGeographicRegion() { return locality == null ? null : locality.getGeographicRegion(); }

    public Long getId() {
        return id;
    }

    public String getNameAr() {
        return nameAr;
    }

    public String getNameEn() {
        return nameEn;
    }

    public String getGovernorate() {
        return governorate;
    }

    public BigDecimal getLatitude() { return latitude; }
    public BigDecimal getLongitude() { return longitude; }
    public String getLocationDescription() { return locationDescription; }
    public String getNameOrigin() { return nameOrigin; }
}
