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
import static org.mockito.ArgumentMatchers.any;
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
        when(repository.findLocalities(isNull(), isNull(), eq(3), eq(0), any())).thenReturn(List.of(
                new LocalityExportRepository.LocalityRow(7, "قرية", "Village", "Nablus", "VILLAGE",
                        "CURRENT", null, "WEST_BANK", null, null, null)));
        when(repository.findPopulation(eq(List.of(7L)), eq(LocalityExportService.MAX_RELATED_RECORDS), any()))
                .thenReturn(List.of(new LocalityExportRepository.PopulationRow(7,
                        new Population(12, 0, 2000, "CENSUS", null, "Source", "Publisher", "https://example.test"))));

        var page = new LocalityExportService(repository).export(null, null, "population", 2, 0);

        assertThat(page.data()).hasSize(1);
        assertThat(page.data().getFirst().locationAvailable()).isFalse();
        assertThat(page.data().getFirst().latitude()).isNull();
        assertThat(page.data().getFirst().population()).singleElement()
                .extracting(Population::populationCount).isEqualTo(0L);
        assertThat(page.data().getFirst().names()).isEmpty();
        verify(repository, never()).findNames(eq(List.of(7L)), anyInt(), any());
        verify(repository, never()).findHistory(eq(List.of(7L)), anyInt(), any());
    }

    @Test
    void usesFilteredStablePageAndReportsMoreResults() {
        var repository = mock(LocalityExportRepository.class);
        when(repository.findLocalities(eq("Nablus"), eq("%beit!_furik%"), eq(2), eq(4), any())).thenReturn(List.of(
                row(5), row(6)));

        var page = new LocalityExportService(repository).export("Beit_furik", " Nablus ", "localities", 1, 4);

        assertThat(page.count()).isEqualTo(1);
        assertThat(page.offset()).isEqualTo(4);
        assertThat(page.hasMore()).isTrue();
        assertThat(page.data()).extracting(Locality::id).containsExactly(5L);
        verify(repository).findLocalities(eq("Nablus"), eq("%beit!_furik%"), eq(2), eq(4), any());
    }

    @Test
    void rejectsInvalidPageBeforeAccessingTheDatabase() {
        var repository = mock(LocalityExportRepository.class);
        var service = new LocalityExportService(repository);

        assertThatThrownBy(() -> service.export(null, null, null, 1001, 0))
                .isInstanceOf(ValidationException.class);

        verify(repository, never()).findLocalities(isNull(), isNull(), anyInt(), anyInt(), any());
    }

    @Test
    void csvUsesUtf8QuotesFieldsAndProtectsFormulaInjection() throws Exception {
        Locality locality = new Locality(1, "قرية", "=HYPERLINK(\"https://example.test\")",
                "Nablus, north", null, "UNKNOWN", null, null, false, null, null, null,
                List.of(new Name(2, "اسم، بديل", "ar", "ALTERNATIVE", "مصدر", "https://example.test")),
                List.of(), List.of(new History(3, 1948, "حدث \"مهم\"", null,
                        "مصدر", "ناشر", "https://example.test")),
                List.of(new Source("مصدر", "ناشر", "https://example.test", null)));
        var page = new ExportPage(1, 10, 0, false,
                List.of("localities", "names", "history", "sources"), List.of(locality));

        var output = new java.io.ByteArrayOutputStream();
        new LocalityExportCsvWriter().write(page, output);
        String csv = output.toString(StandardCharsets.UTF_8);

        assertThat(csv).startsWith("\uFEFF").contains("=HYPERLINK")
                .contains("'=HYPERLINK")
                .contains("\"Nablus, north\"")
                .contains("حدث").contains("\"\"");
        assertThat(csv.substring(csv.indexOf("\r\n") + 2)).contains("\"[{");
    }

    @Test
    void boundsSerializedBytesAndAllowsAnOutputExactlyAtTheLimit() throws Exception {
        try (var buffer = new BoundedExportBuffer()) {
            byte[] kilobyte = new byte[1024];
            java.util.Arrays.fill(kilobyte, (byte) 'Z');
            for (int i = 0; i < ExportSizeBudget.MAX_BYTES / kilobyte.length; i++) {
                buffer.write(kilobyte);
            }
            assertThat(buffer.size()).isEqualTo(ExportSizeBudget.MAX_BYTES);
            assertThatThrownBy(() -> buffer.write('!'))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("413");
            assertThat(buffer.limitExceeded()).isTrue();
            var crc = new java.util.zip.CRC32();
            try (var checked = new java.util.zip.CheckedOutputStream(java.io.OutputStream.nullOutputStream(), crc)) {
                buffer.writeTo(checked);
            }
            var expected = new java.util.zip.CRC32();
            for (int i = 0; i < ExportSizeBudget.MAX_BYTES / kilobyte.length; i++) expected.update(kilobyte);
            assertThat(crc.getValue()).isEqualTo(expected.getValue());
        }
    }

    @Test
    void csvEscapingCanExceedTheOutputCapEvenWhenRawTextFits() throws Exception {
        try (var buffer = new BoundedExportBuffer()) {
            String quoted = "\"".repeat(ExportSizeBudget.MAX_BYTES / 3);
            var history = new History(3, 1948, "Synthetic", quoted, "Fixture", null, null);
            var locality = new Locality(1, "Village", null, null, null, "UNKNOWN", null, null,
                    false, null, null, null, List.of(), List.of(), List.of(history), List.of());
            var page = new ExportPage(1, 10, 0, false, List.of("localities", "history"), List.of(locality));
            assertThatThrownBy(() -> new LocalityExportCsvWriter().write(page, buffer))
                    .isInstanceOf(RuntimeException.class);
            assertThat(buffer.limitExceeded()).isTrue();
        }
    }

    @Test
    void exportAdmissionIsReleasedAfterConcurrentResponses() throws Exception {
        var service = mock(LocalityExportService.class);
        var entered = new java.util.concurrent.CountDownLatch(2);
        var release = new java.util.concurrent.CountDownLatch(1);
        when(service.export(null, null, null, 1, 0)).thenAnswer(call -> {
            entered.countDown();
            assertThat(release.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            return new ExportPage(0, 1, 0, false, List.of("localities"), List.of());
        });
        var controller = new LocalityExportController(service);
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> exportStatus(controller));
            var second = workers.submit(() -> exportStatus(controller));
            try {
                assertThat(entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                var response = new org.springframework.mock.web.MockHttpServletResponse();
                assertThatThrownBy(() -> controller.export("json", null, null, null, 1, 0, response))
                        .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                        .hasMessageContaining("429");
                assertThat(response.getHeader("Retry-After")).isEqualTo("1");
                assertThat(response.isCommitted()).isFalse();
            } finally {
                release.countDown();
            }
            assertThat(first.get()).isEqualTo(200);
            assertThat(second.get()).isEqualTo(200);
            assertThat(exportStatus(controller)).isEqualTo(200);
        }
    }

    private static int exportStatus(LocalityExportController controller) throws Exception {
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        controller.export("json", null, null, null, 1, 0, response);
        return response.getStatus();
    }

    private static LocalityExportRepository.LocalityRow row(long id) {
        return new LocalityExportRepository.LocalityRow(id, "قرية", "Village " + id, "Nablus",
                "VILLAGE", "CURRENT", null, "WEST_BANK", new BigDecimal("32.0"),
                new BigDecimal("35.0"), new LocationSource("Source", null, "https://example.test"));
    }
}
