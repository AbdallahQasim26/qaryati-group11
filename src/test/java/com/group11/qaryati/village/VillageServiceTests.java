package com.group11.qaryati.village;

import com.group11.qaryati.config.QaryatiProperties;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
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
        assertThatThrownBy(() -> service.searchVillages("", "", 0, 6, null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(400));
        assertThatThrownBy(() -> service.searchVillages("", "", Integer.MAX_VALUE, 50, "id"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.searchVillages("x".repeat(181), "", 0, 6, "id"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.searchVillages("", "", 0, 6, "id","","","","FUZZY"))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(repository);
    }

    @Test void marksOnlyNameReturnsEmptyPageWithoutAccessingEitherRepository() {
        VillageSearchRepository candidates = mock(VillageSearchRepository.class);
        VillageService indexed = new VillageService(repository, QaryatiProperties.defaults(), candidates);

        assertThat(indexed.searchVillages("\u200f\u064e", "", 2, 6, "id"))
                .as("formatting-only search terms should return an empty result page")
                .isEqualTo(new VillagePageResponse(List.of(), 2, 6, 0, 0));
        assertThatThrownBy(() -> indexed.searchVillages("\u200f\u064e", "", 2, 6, "id", "", "", "", "FUZZY"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(400));
        verifyNoInteractions(repository, candidates);
    }

    @Test void shortSubstringSkipsCandidateIdLookup() {
        VillageSearchRepository candidates = mock(VillageSearchRepository.class);
        VillageService indexed = new VillageService(repository, QaryatiProperties.defaults(), candidates);
        when(repository.findAll(ArgumentMatchers.<Specification<Village>>any(), any(Pageable.class)))
                .thenAnswer(call -> Page.<Village>empty(call.getArgument(1)));

        assertThat(indexed.searchVillages("ab", "Nablus", 3, 5, "id"))
                .isEqualTo(new VillagePageResponse(List.of(), 3, 5, 0, 0));
        verifyNoInteractions(candidates);
        verify(repository).findAll(ArgumentMatchers.<Specification<Village>>any(), any(Pageable.class));
    }

    @Test void missingVillageLookupReturnsNotFound() {
        when(repository.findById(999L)).thenReturn(java.util.Optional.empty());
        assertThatThrownBy(() -> service.getVillageById(999L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value())
                                .as("an unknown locality ID should produce HTTP 404")
                                .isEqualTo(404));
    }
}
