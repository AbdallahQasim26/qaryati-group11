package com.group11.qaryati.locality;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;

class LocalityParsingTests {
    @Test void normalizesArabicDiacriticsAlefAndTaMarbutaConservatively() {
        assertThat(LocalityImporter.normalize("دَيْر إِسْتِيَا")).isEqualTo(LocalityImporter.normalize("دير استيا"));
        assertThat(LocalityImporter.normalize("قَرْيَة")).isEqualTo(LocalityImporter.normalize("قريه"));
        assertThat(LocalityImporter.normalize("BEIT-FURIK")).isEqualTo(LocalityImporter.normalize("Beit Furik"));
        assertThat(LocalityImporter.normalize("Burin")).isNotEqualTo(LocalityImporter.normalize("Burqin"));
    }
    @Test void hashesExactBytesRatherThanNamesOrParsedData() {
        byte[] a="بيانات".getBytes(StandardCharsets.UTF_8);
        assertThat(LocalityImporter.sha256(a)).hasSize(64).isEqualTo(LocalityImporter.sha256(a.clone()));
        assertThat(LocalityImporter.sha256("بيانات ".getBytes(StandardCharsets.UTF_8))).isNotEqualTo(LocalityImporter.sha256(a));
    }
}
