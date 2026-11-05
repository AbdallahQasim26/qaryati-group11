package com.group11.qaryati.village;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class VillageServiceTests {
    private final VillageRepository repository = mock(VillageRepository.class);
    private final VillageService service = new VillageService(repository);

    @Test void rejectsUnsafePaginationAndSortBeforeQueryingDatabase() {
        assertThatThrownBy(() -> service.searchVillages("", "", -1, 6, "nameAr"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.searchVillages("", "", 0, 51, "nameAr"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.searchVillages("", "", 0, 6, "passwordHash"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.searchVillages("", "", Integer.MAX_VALUE, 50, "id"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.searchVillages("x".repeat(181), "", 0, 6, "id"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.searchVillages("", "", 0, 6, "id","","","","FUZZY"))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(repository);
    }

    @Test void missingVillageIs404() {
        when(repository.findById(999L)).thenReturn(java.util.Optional.empty());
        assertThatThrownBy(() -> service.getVillageById(999L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(404));
    }
}
