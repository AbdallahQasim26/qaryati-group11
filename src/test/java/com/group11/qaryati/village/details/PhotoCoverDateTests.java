package com.group11.qaryati.village.details;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static com.group11.qaryati.village.details.LocalityPhotoController.captureDateOrder;

class PhotoCoverDateTests {
    @Test void ranksKnownCaptureDatesIncludingSameYearAndArchivePrecision() {
        assertThat(captureDateOrder("2022-12-01")).isGreaterThan(captureDateOrder("2022-04-28"));
        assertThat(captureDateOrder("1940-07")).isEqualTo(19400700);
        assertThat(captureDateOrder("c. 1918")).isEqualTo(19180000);
        assertThat(captureDateOrder("1910–1936")).isEqualTo(19360000);
        assertThat(captureDateOrder("1910-05-01 – 1936-04-20")).isEqualTo(19360420);
        assertThat(captureDateOrder(null)).isZero();
    }
}
