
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
