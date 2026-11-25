package com.group11.qaryati.integration;

import com.group11.qaryati.common.exception.ExternalServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * Unit tests for the resilient LocalityEvidencePort Decorator Pattern components:
 * {@link ThrottledLocalityEvidencePort} and {@link CachingLocalityEvidencePort}.
 *
 * @author AliFoq
 */
class DecoratorResilienceTests {

    private final Instant baseTime = Instant.parse("2026-11-24T12:00:00Z");
    private final Clock clock = Clock.fixed(baseTime, ZoneOffset.UTC);

    private LocalityEvidencePort.NameEvidence sampleEvidence(String id, Instant fetchedAt) {
        return new LocalityEvidencePort.NameEvidence(
                "WIKIDATA",
                id,
                1001L,
                fetchedAt,
                new LocalityEvidencePort.EvidenceSource("Title", "Pub", "http://example.com", LocalDate.now(), "CC0"),
                List.of(new LocalityEvidencePort.NameCandidate("Test", "ar", "LABEL"))
        );
    }

    @Test
    @DisplayName("ThrottledLocalityEvidencePort permits requests up to max concurrency limit")
    void throttledPortPermitsUpToLimit() {
        LocalityEvidencePort delegate = mock(LocalityEvidencePort.class);
        when(delegate.fetchNames("Q100")).thenReturn(sampleEvidence("Q100", baseTime));

        ThrottledLocalityEvidencePort throttled = new ThrottledLocalityEvidencePort(delegate, 2);
        assertThat(throttled.availableSlots()).isEqualTo(2);

        LocalityEvidencePort.NameEvidence result = throttled.fetchNames("Q100");
        assertThat(result.externalId()).isEqualTo("Q100");
        assertThat(throttled.availableSlots()).isEqualTo(2); // Released in finally
        verify(delegate, times(1)).fetchNames("Q100");
    }

    @Test
    @DisplayName("ThrottledLocalityEvidencePort rejects with 503 when all slots are exhausted")
    void throttledPortRejectsWhenExhausted() {
        LocalityEvidencePort delegate = mock(LocalityEvidencePort.class);
        ThrottledLocalityEvidencePort throttled = new ThrottledLocalityEvidencePort(delegate, 1);

        // Exhaust the single permit manually
        var sem = new java.util.concurrent.Semaphore(0);
        ThrottledLocalityEvidencePort exhausted = new ThrottledLocalityEvidencePort(delegate, sem);

        assertThatThrownBy(() -> exhausted.fetchNames("Q100"))
                .isInstanceOf(ExternalServiceException.class)
                .hasMessageContaining("busy")
                .matches(e -> ((ExternalServiceException) e).getStatusCode() == HttpStatus.SERVICE_UNAVAILABLE);

        verifyNoInteractions(delegate);
    }

    @Test
    @DisplayName("ThrottledLocalityEvidencePort releases slot even if delegate throws exception")
    void throttledPortReleasesOnException() {
        LocalityEvidencePort delegate = mock(LocalityEvidencePort.class);
        when(delegate.fetchNames("Q100")).thenThrow(new RuntimeException("Simulated network failure"));

        ThrottledLocalityEvidencePort throttled = new ThrottledLocalityEvidencePort(delegate, 1);
        assertThat(throttled.availableSlots()).isEqualTo(1);

        assertThatThrownBy(() -> throttled.fetchNames("Q100"))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Simulated network failure");

        // Permit must be released back
        assertThat(throttled.availableSlots()).isEqualTo(1);
    }

    @Test
    @DisplayName("CachingLocalityEvidencePort returns cached result without invoking delegate")
    void cachingPortReturnsCachedResult() {
        LocalityEvidencePort delegate = mock(LocalityEvidencePort.class);
        when(delegate.fetchNames("Q200")).thenReturn(sampleEvidence("Q200", baseTime));

        CachingLocalityEvidencePort caching = new CachingLocalityEvidencePort(
                delegate,
                Duration.ofMinutes(5),
                10,
                clock
        );

        LocalityEvidencePort.NameEvidence first = caching.fetchNames("Q200");
        LocalityEvidencePort.NameEvidence second = caching.fetchNames("Q200");

        assertThat(first).isSameAs(second);
        verify(delegate, times(1)).fetchNames("Q200");
        assertThat(caching.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("CachingLocalityEvidencePort evicts expired entries past TTL")
    void cachingPortEvictsExpiredEntries() {
        LocalityEvidencePort delegate = mock(LocalityEvidencePort.class);
        LocalityEvidencePort.NameEvidence oldEvidence = sampleEvidence("Q200", baseTime.minusSeconds(120));
        LocalityEvidencePort.NameEvidence newEvidence = sampleEvidence("Q200", baseTime);

        when(delegate.fetchNames("Q200")).thenReturn(oldEvidence, newEvidence);

        // TTL is 60 seconds, oldEvidence is 120 seconds old
        CachingLocalityEvidencePort caching = new CachingLocalityEvidencePort(
                delegate,
                Duration.ofSeconds(60),
                10,
                clock
        );

        caching.fetchNames("Q200"); // First call caches oldEvidence
        caching.fetchNames("Q200"); // Second call detects expiration (> 60s), calls delegate again

        verify(delegate, times(2)).fetchNames("Q200");
    }

    @Test
    @DisplayName("CachingLocalityEvidencePort enforces LRU capacity bounds")
    void cachingPortEnforcesLruCapacity() {
        LocalityEvidencePort delegate = mock(LocalityEvidencePort.class);
        when(delegate.fetchNames(anyString())).thenAnswer(inv -> sampleEvidence(inv.getArgument(0), baseTime));

        // Max size = 2
        CachingLocalityEvidencePort caching = new CachingLocalityEvidencePort(
                delegate,
                Duration.ofMinutes(10),
                2,
                clock
        );

        caching.fetchNames("Q1");
        caching.fetchNames("Q2");
        assertThat(caching.size()).isEqualTo(2);

        // Adding 3rd item should evict Q1 (oldest)
        caching.fetchNames("Q3");
        assertThat(caching.size()).isEqualTo(2);

        // Fetching Q2 is a cache hit
        caching.fetchNames("Q2");
        verify(delegate, times(1)).fetchNames("Q2");

        // Fetching Q1 was evicted so calls delegate again
        caching.fetchNames("Q1");
        verify(delegate, times(2)).fetchNames("Q1");
    }

    @Test
    @DisplayName("Decorator pipeline: cache hit avoids throttling slot acquisition")
    void decoratorPipelineCacheHitBypassesThrottling() {
        LocalityEvidencePort delegate = mock(LocalityEvidencePort.class);
        when(delegate.fetchNames("Q300")).thenReturn(sampleEvidence("Q300", baseTime));

        var semaphore = new java.util.concurrent.Semaphore(1);
        ThrottledLocalityEvidencePort throttled = new ThrottledLocalityEvidencePort(delegate, semaphore);
        CachingLocalityEvidencePort caching = new CachingLocalityEvidencePort(
                throttled,
                Duration.ofMinutes(5),
                10,
                clock
        );

        // 1st call: cache miss -> enters throttled -> calls delegate
        caching.fetchNames("Q300");
        assertThat(semaphore.availablePermits()).isEqualTo(1);
        verify(delegate, times(1)).fetchNames("Q300");

        // Now drain the semaphore permits so throttled would reject any call with 503
        semaphore.drainPermits();
        assertThat(semaphore.availablePermits()).isEqualTo(0);

        // 2nd call: cache hit -> returned immediately by Caching decorator without touching throttled
        LocalityEvidencePort.NameEvidence cached = caching.fetchNames("Q300");
        assertThat(cached.externalId()).isEqualTo("Q300");
        verify(delegate, times(1)).fetchNames("Q300"); // Still only 1 call!
    }
}
