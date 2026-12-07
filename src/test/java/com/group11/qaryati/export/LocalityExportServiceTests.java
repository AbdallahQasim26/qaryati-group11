package com.group11.qaryati.export;

import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.export.LocalityExportDtos.ExportPage;
import com.group11.qaryati.export.LocalityExportDtos.History;
import com.group11.qaryati.export.LocalityExportDtos.Locality;
import com.group11.qaryati.export.LocalityExportDtos.LocationSource;
import com.group11.qaryati.export.LocalityExportDtos.Name;
import com.group11.qaryati.export.LocalityExportDtos.Population;
import com.group11.qaryati.export.LocalityExportDtos.Source;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocalityExportServiceTests {
    @Test
    void defaultsToAllPublicCategoriesAndKeepsRequestedCategoryOrderStable() {
        assertThat(LocalityExportService.parseCategories(null))
                .containsExactly("localities", "names", "population", "history", "sources");
        assertThat(LocalityExportService.parseCategories("history, population"))
                .containsExactly("localities", "population", "history");
        assertThat(LocalityExportService.parseCategories("all"))
                .containsExactly("localities", "names", "population", "history", "sources");
    }

    @Test
    void rejectsUnknownOrEmptyCategories() {
        assertThatThrownBy(() -> LocalityExportService.parseCategories("names,credentials"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> LocalityExportService.parseCategories("   "))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void keepsUnavailableCoordinatesNullAndDoesNotTurnZeroPopulationIntoMissingData() {
        var repository = mock(LocalityExportRepository.class);
        when(repository.findLocalities(null, null, 3, 0)).thenReturn(List.of(
                new LocalityExportRepository.LocalityRow(7, "قرية", "Village", "Nablus", "VILLAGE",
                        "CURRENT", null, "WEST_BANK", null, null, null)));
        when(repository.findPopulation(List.of(7L), LocalityExportService.MAX_RELATED_RECORDS))
                .thenReturn(List.of(new LocalityExportRepository.PopulationRow(7,
                        new Population(12, 0, 2000, "CENSUS", null, "Source", "Publisher", "https://example.test"))));

        var page = new LocalityExportService(repository).export(null, null, "population", 2, 0);

        assertThat(page.data()).hasSize(1);
        assertThat(page.data().getFirst().locationAvailable()).isFalse();
        assertThat(page.data().getFirst().latitude()).isNull();
        assertThat(page.data().getFirst().population()).singleElement()
                .extracting(Population::populationCount).isEqualTo(0L);
        assertThat(page.data().getFirst().names()).isEmpty();
        verify(repository, never()).findNames(eq(List.of(7L)), anyInt());
        verify(repository, never()).findHistory(eq(List.of(7L)), anyInt());
    }

    @Test
    void usesFilteredStablePageAndReportsMoreResults() {
        var repository = mock(LocalityExportRepository.class);
        when(repository.findLocalities("Nablus", "%beit!_furik%", 2, 4)).thenReturn(List.of(
                row(5), row(6)));

        var page = new LocalityExportService(repository).export("Beit_furik", " Nablus ", "localities", 1, 4);

        assertThat(page.count()).isEqualTo(1);
        assertThat(page.offset()).isEqualTo(4);
        assertThat(page.hasMore()).isTrue();
        assertThat(page.data()).extracting(Locality::id).containsExactly(5L);
        verify(repository).findLocalities("Nablus", "%beit!_furik%", 2, 4);
    }

    @Test
    void rejectsInvalidPageBeforeAccessingTheDatabase() {
        var repository = mock(LocalityExportRepository.class);
        var service = new LocalityExportService(repository);

        assertThatThrownBy(() -> service.export(null, null, null, 1001, 0))
                .isInstanceOf(ValidationException.class);

        verify(repository, never()).findLocalities(isNull(), isNull(), anyInt(), anyInt());
    }

    @Test
    void csvUsesUtf8QuotesFieldsAndProtectsFormulaInjection() {
        Locality locality = new Locality(1, "قرية", "=HYPERLINK(\"https://example.test\")",
                "Nablus, north", null, "UNKNOWN", null, null, false, null, null, null,
                List.of(new Name(2, "اسم، بديل", "ar", "ALTERNATIVE", "مصدر", "https://example.test")),
                List.of(), List.of(new History(3, 1948, "حدث \"مهم\"", null,
                        "مصدر", "ناشر", "https://example.test")),
                List.of(new Source("مصدر", "ناشر", "https://example.test", null)));
        var page = new ExportPage(1, 10, 0, false,
                List.of("localities", "names", "history", "sources"), List.of(locality));

        String csv = new String(new LocalityExportCsvWriter().write(page), StandardCharsets.UTF_8);

        assertThat(csv).startsWith("\uFEFF").contains("=HYPERLINK")
                .contains("'=HYPERLINK")
                .contains("\"Nablus, north\"")
                .contains("حدث").contains("\"\"");
        assertThat(csv.substring(csv.indexOf("\r\n") + 2)).contains("\"[{");
    }

    private static LocalityExportRepository.LocalityRow row(long id) {
        return new LocalityExportRepository.LocalityRow(id, "قرية", "Village " + id, "Nablus",
                "VILLAGE", "CURRENT", null, "WEST_BANK", new BigDecimal("32.0"),
                new BigDecimal("35.0"), new LocationSource("Source", null, "https://example.test"));
    }
}
