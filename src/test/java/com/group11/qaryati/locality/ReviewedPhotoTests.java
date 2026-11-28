package com.group11.qaryati.locality;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ReviewedPhotoTests {
    private static final String PAGE = "https://commons.wikimedia.org/wiki/File:Example.jpg";
    private static final String ORIGINAL = "https://upload.wikimedia.org/wikipedia/commons/a/ab/Example.jpg";
    private static final String LICENSE = "https://creativecommons.org/licenses/by/4.0/";
    private static final LocalDate REVIEW_DAY = LocalDate.of(2026, 11, 28);

    @Test
    void acceptsDocumentedLicenseAndDatePrecision() {
        assertThat(photo(ORIGINAL, LICENSE, "2004").valid(PAGE, REVIEW_DAY)).isTrue();
        assertThat(photo(ORIGINAL, LICENSE, "2004-02-29").valid(PAGE, REVIEW_DAY)).isTrue();
        assertThat(photo(ORIGINAL, LICENSE, null).valid(PAGE, REVIEW_DAY)).isTrue();
    }

    @Test
    void rejectsWrongLicenseLookalikeHostAndUnverifiedDate() {
        assertThat(photo(ORIGINAL, "https://creativecommons.org/licenses/by-nc/4.0/", null).valid(PAGE, REVIEW_DAY)).isFalse();
        assertThat(photo(ORIGINAL, LICENSE, "2026-11-29").valid(PAGE, REVIEW_DAY)).isFalse();
        assertThat(photo(ORIGINAL, LICENSE, "2014-02-29").valid(PAGE, REVIEW_DAY)).isFalse();
        assertThat(photo("https://upload.wikimedia.org.invalid/wikipedia/commons/a.jpg", LICENSE, null)
                .valid(PAGE, REVIEW_DAY)).isFalse();
        assertThat(photo(ORIGINAL, LICENSE, null).valid("javascript:alert(1)", REVIEW_DAY)).isFalse();
        assertThat(photo(ORIGINAL + "?access=abcd", LICENSE, null).valid(PAGE, REVIEW_DAY)).isFalse();
    }

    private static ReviewedPhoto photo(String original, String license, String date) {
        return new ReviewedPhoto("a".repeat(64), "Photo title", "Photographer", original, license,
                "CC BY 4.0", "Documented subject", "Documented caption", date, "DOCUMENTARY", 0, "source");
    }
}
