package com.group11.qaryati.village.details;

import com.group11.qaryati.village.Village;
import jakarta.persistence.*;

@Entity
@Table(name = "village_names")
public class VillageName {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "village_id", nullable = false)
    private Village village;

    @Column(nullable = false)
    private String name;

    @Column(name = "language_code", nullable = false)
    private String languageCode;

    @Column(name = "name_kind", nullable = false)
    private String nameKind;

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getLanguageCode() { return languageCode; }
    public String getNameKind() { return nameKind; }
}
