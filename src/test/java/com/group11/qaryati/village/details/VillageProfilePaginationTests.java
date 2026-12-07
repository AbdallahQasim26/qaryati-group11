package com.group11.qaryati.village.details;

import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.common.exception.ValidationException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class VillageProfilePaginationTests {
    @Test
    void historyPageIsDelegatedToDatabaseInsteadOfLoadingWholeSection() {
        var queries = mock(VillageProfileQueryRepository.class);
        when(queries.villageExistsById(42L)).thenReturn(true);
        var service = new VillageProfileService(queries);

        assertThat(service.getHistory(42L, 5, 10)).isEmpty();

        verify(queries).findHistory(42L, 5, 10);
        verify(queries, never()).findHistory(42L);
    }

    @Test
    void invalidPageIsRejectedBeforeSectionRowsAreFetched() {
        var queries = mock(VillageProfileQueryRepository.class);
        when(queries.villageExistsById(42L)).thenReturn(true);
        var service = new VillageProfileService(queries);

        assertThatThrownBy(() -> service.getHistory(42L, 201, 0))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Invalid section pagination");

        verify(queries, never()).findHistory(42L, 201, 0);
        verify(queries, never()).findHistory(42L);
    }

    @Test
    void latestPopulationUsesOneLookupForExistingLocalityWithoutPopulation() {
        var queries = mock(VillageProfileQueryRepository.class);
        when(queries.findLatestPopulation(42L))
                .thenReturn(Optional.of(new VillageProfileQueryRepository.LatestPopulationLookup(null)));
        var service = new VillageProfileService(queries);

        assertThat(service.getLatestPopulation(42L)).isEmpty();

        verify(queries).findLatestPopulation(42L);
        verify(queries, never()).villageExistsById(42L);
    }

    @Test
    void latestPopulationTreatsAnAbsentLookupAsAnUnknownLocality() {
        var queries = mock(VillageProfileQueryRepository.class);
        when(queries.findLatestPopulation(42L)).thenReturn(Optional.empty());
        var service = new VillageProfileService(queries);

        assertThatThrownBy(() -> service.getLatestPopulation(42L))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(queries).findLatestPopulation(42L);
        verify(queries, never()).villageExistsById(42L);
    }

    @Test
    void profileOperationsRejectNullAndNonPositiveLocalityIdsBeforeQuerying() {
        var queries = mock(VillageProfileQueryRepository.class);
        var service = new VillageProfileService(queries);

        for (Long invalidId : new Long[] {null, 0L, -1L}) {
            assertThatThrownBy(() -> service.getHistory(invalidId, 5, 0))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("Locality ID");
        }
        assertThatThrownBy(() -> service.getProfile(null))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.getLatestPopulation(null))
                .isInstanceOf(ValidationException.class);

        verifyNoInteractions(queries);
    }
}
