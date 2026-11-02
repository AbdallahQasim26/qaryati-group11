package com.group11.qaryati.village.details;

import com.group11.qaryati.source.Source;
import com.group11.qaryati.village.Village;
import jakarta.persistence.*;

@Entity
@Table(name = "village_population")
public class PopulationRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "village_id", nullable = false)
    private Village village;

    @Column(name = "population_count", nullable = false)
    private Long populationCount;

    @Column(name = "reference_year", nullable = false)
    private Integer referenceYear;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_id", nullable = false)
    private Source source;

    private String notes;

    @Column(name="observation_type")
    private String observationType;
    public String getObservationType() { return observationType; }

    public Long getId() { return id; }
    public Long getPopulationCount() { return populationCount; }
    public Integer getReferenceYear() { return referenceYear; }
    public Source getSource() { return source; }
    public String getNotes() { return notes; }
}
