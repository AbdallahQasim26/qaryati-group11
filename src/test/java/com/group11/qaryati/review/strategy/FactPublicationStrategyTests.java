package com.group11.qaryati.review.strategy;

import java.time.Year;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import com.group11.qaryati.review.EditDtos.*;
import com.group11.qaryati.review.FactProposalService;
import static org.assertj.core.api.Assertions.*;

/**
 * Unit test suite verifying Strategy Pattern implementations for Palestinian locality fact publication.
 * 
 * @author AliFoq
 */
class FactPublicationStrategyTests {

    private JdbcTemplate jdbc;
    private PopulationPublicationStrategy populationStrategy;
    private HistoryPublicationStrategy historyStrategy;
    private LandmarkPublicationStrategy landmarkStrategy;
    private NamePublicationStrategy nameStrategy;
    private AgriculturePublicationStrategy agricultureStrategy;
    private FacilityPublicationStrategy facilityStrategy;
    private FactProposalService factProposalService;

    @BeforeEach
    void setUp() {
        jdbc = Mockito.mock(JdbcTemplate.class);
        populationStrategy = new PopulationPublicationStrategy(jdbc);
        historyStrategy = new HistoryPublicationStrategy(jdbc);
        landmarkStrategy = new LandmarkPublicationStrategy(jdbc);
        nameStrategy = new NamePublicationStrategy(jdbc);
        agricultureStrategy = new AgriculturePublicationStrategy(jdbc);
        facilityStrategy = new FacilityPublicationStrategy(jdbc);

        factProposalService = new FactProposalService(jdbc, List.of(
                populationStrategy, historyStrategy, landmarkStrategy,
                nameStrategy, agricultureStrategy, facilityStrategy
        ));
    }

    @Test
    @DisplayName("Verify strategy metadata and contract mappings for all 6 categories")
    void testStrategyMetadataMappings() {
        assertThat(populationStrategy.category()).isEqualTo("POPULATION");
        assertThat(populationStrategy.draftType()).isEqualTo(PopulationDraft.class);
        assertThat(populationStrategy.targetTable()).isEqualTo("village_population");
        assertThat(populationStrategy.proposalTable()).isEqualTo("edit_population_proposals");
        assertThat(populationStrategy.conflictColumns()).containsExactly("reference_year", "source_id");

        assertThat(historyStrategy.category()).isEqualTo("HISTORY");
        assertThat(historyStrategy.draftType()).isEqualTo(HistoryDraft.class);
        assertThat(historyStrategy.targetTable()).isEqualTo("village_history_events");
        assertThat(historyStrategy.proposalTable()).isEqualTo("edit_history_proposals");
        assertThat(historyStrategy.normalizedColumns()).contains("title");

        assertThat(landmarkStrategy.category()).isEqualTo("LANDMARK");
        assertThat(landmarkStrategy.draftType()).isEqualTo(LandmarkDraft.class);
        assertThat(landmarkStrategy.targetTable()).isEqualTo("village_landmarks");
        assertThat(landmarkStrategy.proposalTable()).isEqualTo("edit_landmark_proposals");
        assertThat(landmarkStrategy.normalizedColumns()).contains("name");

        assertThat(nameStrategy.category()).isEqualTo("ALTERNATIVE_NAME");
        assertThat(nameStrategy.draftType()).isEqualTo(NameDraft.class);
        assertThat(nameStrategy.targetTable()).isEqualTo("village_names");
        assertThat(nameStrategy.proposalTable()).isEqualTo("edit_name_proposals");
        assertThat(nameStrategy.normalizedColumns()).contains("name");

        assertThat(agricultureStrategy.category()).isEqualTo("AGRICULTURE");
        assertThat(agricultureStrategy.draftType()).isEqualTo(AgricultureDraft.class);
        assertThat(agricultureStrategy.targetTable()).isEqualTo("village_agriculture");
        assertThat(agricultureStrategy.proposalTable()).isEqualTo("edit_agriculture_proposals");
        assertThat(agricultureStrategy.normalizedColumns()).contains("item_name");

        assertThat(facilityStrategy.category()).isEqualTo("FACILITY");
        assertThat(facilityStrategy.draftType()).isEqualTo(FacilityDraft.class);
        assertThat(facilityStrategy.targetTable()).isEqualTo("village_facilities");
        assertThat(facilityStrategy.proposalTable()).isEqualTo("edit_facility_proposals");
        assertThat(facilityStrategy.normalizedColumns()).contains("facility_name");
    }

    @Test
    @DisplayName("Population strategy rejects future year unless marked PROJECTION")
    void testPopulationStrategyValidation() {
        int futureYear = Year.now(ZoneOffset.UTC).getValue() + 5;
        PopulationDraft futureEstimate = new PopulationDraft(1500L, futureYear, "ESTIMATE", "Projected growth");
        assertThatThrownBy(() -> populationStrategy.validateDraft(futureEstimate))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Future population observations must be marked PROJECTION");

        PopulationDraft futureProjection = new PopulationDraft(1500L, futureYear, "PROJECTION", "Forecast");
        assertThatCode(() -> populationStrategy.validateDraft(futureProjection)).doesNotThrowAnyException();

        PopulationDraft pastCensus = new PopulationDraft(1200L, 1945, "CENSUS", "British Mandate survey");
        assertThatCode(() -> populationStrategy.validateDraft(pastCensus)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("History strategy rejects events with future year")
    void testHistoryStrategyValidation() {
        int futureYear = Year.now(ZoneOffset.UTC).getValue() + 2;
        HistoryDraft futureEvent = new HistoryDraft(futureYear, "Future event", "Description");
        assertThatThrownBy(() -> historyStrategy.validateDraft(futureEvent))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Historical events cannot have a future year");

        HistoryDraft pastEvent = new HistoryDraft(1948, "Nakba displacement", "Historical record");
        assertThatCode(() -> historyStrategy.validateDraft(pastEvent)).doesNotThrowAnyException();

        HistoryDraft timelessEvent = new HistoryDraft(null, "Ancient founding", "Traditional narrative");
        assertThatCode(() -> historyStrategy.validateDraft(timelessEvent)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("FactProposalService dynamically resolves strategies by category and draft type")
    void testFactProposalServiceStrategyResolution() {
        assertThat(factProposalService.getStrategy("POPULATION")).isSameAs(populationStrategy);
        assertThat(factProposalService.getStrategy("HISTORY")).isSameAs(historyStrategy);
        assertThat(factProposalService.getStrategy("LANDMARK")).isSameAs(landmarkStrategy);
        assertThat(factProposalService.getStrategy("ALTERNATIVE_NAME")).isSameAs(nameStrategy);
        assertThat(factProposalService.getStrategy("AGRICULTURE")).isSameAs(agricultureStrategy);
        assertThat(factProposalService.getStrategy("FACILITY")).isSameAs(facilityStrategy);

        assertThat(factProposalService.getStrategy(new PopulationDraft(100L, 2020, "CENSUS", null)))
                .isSameAs(populationStrategy);
        assertThat(factProposalService.getStrategy(new AgricultureDraft("Olives", "Ancient groves")))
                .isSameAs(agricultureStrategy);

        assertThatThrownBy(() -> factProposalService.getStrategy("UNKNOWN_CATEGORY"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Unsupported fact category");
    }

    @Test
    @DisplayName("Value extraction properly normalizes and cleans strings")
    void testValueExtractionAndCleaning() {
        AgricultureDraft agriculture = new AgricultureDraft("  Zaytoun  ", "  High quality olive oil  ");
        List<Object> values = agricultureStrategy.extractValues(agriculture);
        assertThat(values).containsExactly("Zaytoun", "High quality olive oil");

        FacilityDraft facility = new FacilityDraft("  Village Clinic  ", "Health", "  Primary care  ");
        List<Object> facilityValues = facilityStrategy.extractValues(facility);
        assertThat(facilityValues).containsExactly("Village Clinic", "Health", "Primary care");
    }
}
