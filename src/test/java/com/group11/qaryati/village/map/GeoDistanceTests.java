package com.group11.qaryati.village.map;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GeoDistanceTests {
    private static final Offset<Double> METERS = within(0.01);

    @Test void identicalPointsAreZeroKilometersApart() {
        assertThat(GeoDistance.haversineKm(10, 10, 10, 10)).isZero();
    }

    @Test void oneDegreeOfLatitudeMatchesTheMeanEarthRadius() {
        assertThat(GeoDistance.haversineKm(0, 0, 1, 0)).isCloseTo(111.19, METERS);
    }

    @Test void longitudeDegreesShrinkAwayFromTheEquator() {
        assertThat(GeoDistance.haversineKm(60, 0, 60, 1)).isCloseTo(55.60, METERS);
    }

    @Test void distanceIsSymmetric() {
        assertThat(GeoDistance.haversineKm(10, 20, -30, 40))
                .isCloseTo(GeoDistance.haversineKm(-30, 40, 10, 20), within(1e-9));
    }

    @Test void shortestPathCrossesTheAntimeridian() {
        assertThat(GeoDistance.haversineKm(0, 179.5, 0, -179.5)).isCloseTo(111.19, METERS);
    }

    @Test void antipodalPointsAreHalfTheCircumferenceNotNaN() {
        assertThat(GeoDistance.haversineKm(0, 0, 0, 180)).isCloseTo(20015.11, METERS);
        assertThat(GeoDistance.haversineKm(45, 30, -45, -150)).isCloseTo(20015.11, METERS);
    }

    @Test void invalidRadiusIsRejectedBeforeQueryingDatabase() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VillageMapService service = new VillageMapService(jdbc);
        for (double radius : new double[] {0, -1, 200.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThatThrownBy(() -> service.getNearbyVillages(1L, radius))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            ex -> assertThat(ex.getStatusCode().value()).isEqualTo(400));
        }
        verifyNoInteractions(jdbc);
    }
}
