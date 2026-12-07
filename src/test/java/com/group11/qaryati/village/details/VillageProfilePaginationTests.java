package com.group11.qaryati.village.details;

import com.group11.qaryati.common.exception.ValidationException;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VillageProfilePaginationTests {
    @Test
    void historyPageIsDelegatedToDatabaseInsteadOfLoadingWholeSection() {
        var queries = mock(VillageProfileQueryRepository.class);
        when(queries.existsById(42L)).thenReturn(true);
        var service = new VillageProfileService(queries);

        assertThat(service.getHistory(42L, 5, 10)).isEmpty();

        verify(queries).findHistory(42L, 5, 10);
        verify(queries, never()).findHistory(42L);
    }

    @Test
    void invalidPageIsRejectedBeforeSectionRowsAreFetched() {
        var queries = mock(VillageProfileQueryRepository.class);
        when(queries.existsById(42L)).thenReturn(true);
        var service = new VillageProfileService(queries);

        assertThatThrownBy(() -> service.getHistory(42L, 201, 0))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Invalid section pagination");

        verify(queries, never()).findHistory(42L, 201, 0);
        verify(queries, never()).findHistory(42L);
    }
}
