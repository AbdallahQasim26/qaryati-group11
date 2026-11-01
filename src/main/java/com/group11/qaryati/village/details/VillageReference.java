package com.group11.qaryati.village.details;

import com.group11.qaryati.source.Source;
import com.group11.qaryati.village.Village;
import jakarta.persistence.*;

@Entity
@Table(name = "village_sources")
public class VillageReference {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "village_id", nullable = false)
    private Village village;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_id", nullable = false)
    private Source source;

    @Column(name = "reference_note")
    private String referenceNote;

    public Long getId() { return id; }
    public Source getSource() { return source; }
    public String getReferenceNote() { return referenceNote; }
}
