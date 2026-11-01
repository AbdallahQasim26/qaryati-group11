package com.group11.qaryati.village.details;

import com.group11.qaryati.source.Source;
import com.group11.qaryati.village.Village;
import jakarta.persistence.*;

@Entity
@Table(name = "village_history_events")
public class HistoryEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "village_id", nullable = false)
    private Village village;

    @Column(name = "event_year")
    private Integer eventYear;

    @Column(nullable = false)
    private String title;

    private String description;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_id", nullable = false)
    private Source source;

    public Long getId() { return id; }
    public Integer getEventYear() { return eventYear; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public Source getSource() { return source; }
}
