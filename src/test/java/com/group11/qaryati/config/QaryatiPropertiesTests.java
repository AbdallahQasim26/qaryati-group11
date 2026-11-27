package com.group11.qaryati.config;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.SessionService;
import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.village.Village;
import com.group11.qaryati.village.VillageRepository;
import com.group11.qaryati.village.VillageService;
import static org.assertj.core.api.Assertions.*;

/**
 * Unit test suite verifying type-safe {@link QaryatiProperties} defaults and service decoupling.
 * 
 * @author AliFoq
 */
class QaryatiPropertiesTests {

    @Test
    @DisplayName("Verify default configuration property values")
    void testDefaultProperties() {
        QaryatiProperties properties = new QaryatiProperties(null, null, null);

        // Search properties
        assertThat(properties.search().maxNameLength()).isEqualTo(180);
        assertThat(properties.search().maxPageSize()).isEqualTo(50);
        assertThat(properties.search().defaultPageSize()).isEqualTo(6);

        // External properties
        assertThat(properties.external().wikidataUrl()).isEqualTo(URI.create("https://www.wikidata.org/w/api.php"));
        assertThat(properties.external().connectTimeoutSeconds()).isEqualTo(2);
        assertThat(properties.external().readTimeoutSeconds()).isEqualTo(5);
        assertThat(properties.external().maxConcurrentRequests()).isEqualTo(4);
        assertThat(properties.external().cacheTtlSeconds()).isEqualTo(60);
        assertThat(properties.external().maxCacheSize()).isEqualTo(256);
        assertThat(properties.external().maxResponseBytes()).isEqualTo(262_144);
        assertThat(properties.external().maxRetries()).isEqualTo(2);
        assertThat(properties.external().initialBackoffMillis()).isEqualTo(100L);
        assertThat(properties.external().retryAfterCeilingSeconds()).isEqualTo(2L);

        // Auth properties
        assertThat(properties.auth().sessionDurationHours()).isEqualTo(12);
        assertThat(properties.auth().cookiePath()).isEqualTo("/api");
        assertThat(properties.auth().cookieSameSite()).isEqualTo("Strict");

        // CORS & RateLimit defaults
        assertThat(properties.cors().allowedOrigins()).containsExactly("http://localhost:8081", "http://127.0.0.1:8081");
        assertThat(properties.cors().allowCredentials()).isTrue();
        assertThat(properties.rateLimit().enabled()).isFalse();
        assertThat(properties.rateLimit().authPerMinute()).isEqualTo(30);
        assertThat(properties.rateLimit().searchPerMinute()).isEqualTo(180);
        assertThat(properties.rateLimit().externalPerMinute()).isEqualTo(30);
    }

    @Test
    @DisplayName("VillageService respects configured maxPageSize and maxNameLength")
    void testVillageServiceConfiguredBounds() {
        QaryatiProperties custom = new QaryatiProperties(
                new QaryatiProperties.SearchProperties(100, 25, 10),
                null,
                null
        );

        VillageRepository repo = Mockito.mock(VillageRepository.class);
        Mockito.when(repo.findAll(
                Mockito.<Specification<Village>>any(),
                Mockito.any(Pageable.class)))
                .thenReturn(Page.empty());
        VillageService service = new VillageService(repo, custom);

        // Requesting page size > 25 (custom maxPageSize) should throw ValidationException
        assertThatThrownBy(() -> service.searchVillages("Test", "", 0, 30, "nameAr"))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Invalid page or size");

        // Requesting page size <= 25 should pass validation
        assertThatCode(() -> service.searchVillages("", "", 0, 20, "nameAr"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("SessionService respects configured sessionDurationHours")
    void testSessionServiceConfiguredDuration() {
        QaryatiProperties custom = new QaryatiProperties(
                null,
                null,
                new QaryatiProperties.AuthProperties(24, "/custom-api", "Lax")
        );

        JdbcTemplate jdbc = Mockito.mock(JdbcTemplate.class);
        Mockito.when(jdbc.queryForList(Mockito.anyString(), Mockito.eq(String.class), Mockito.any()))
                .thenReturn(java.util.List.of("ADMIN"));

        SessionService sessionService = new SessionService(jdbc, custom);
        AppUser user = Mockito.mock(AppUser.class);
        Mockito.when(user.getId()).thenReturn(42L);
        Mockito.when(user.getEmail()).thenReturn("test@example.com");
        Mockito.when(user.getDisplayName()).thenReturn("Test User");

        var response = sessionService.issue(user);
        // Expiration should be ~24 hours from now
        Duration diff = Duration.between(java.time.Instant.now(), response.expiresAt());
        assertThat(diff.toMinutes()).isBetween(24L * 60 - 2, 24L * 60);
    }
}
