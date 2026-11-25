package com.group11.qaryati.integration;

import java.util.Objects;
import java.util.concurrent.Semaphore;
import org.springframework.http.HttpStatus;
import com.group11.qaryati.common.exception.ExternalServiceException;

/**
 * Decorator enforcing concurrency limits and slot throttling on a {@link LocalityEvidencePort}.
 * Protects outbound connections and upstream providers from request flooding.
 *
 * @author AliFoq
 */
public class ThrottledLocalityEvidencePort implements LocalityEvidencePort {

    private final LocalityEvidencePort delegate;
    private final Semaphore slots;

    public ThrottledLocalityEvidencePort(LocalityEvidencePort delegate, int maxConcurrentRequests) {
        this.delegate = Objects.requireNonNull(delegate, "Delegate LocalityEvidencePort must not be null");
        if (maxConcurrentRequests <= 0) {
            throw new IllegalArgumentException("maxConcurrentRequests must be positive, got " + maxConcurrentRequests);
        }
        this.slots = new Semaphore(maxConcurrentRequests);
    }

    public ThrottledLocalityEvidencePort(LocalityEvidencePort delegate, Semaphore semaphore) {
        this.delegate = Objects.requireNonNull(delegate, "Delegate LocalityEvidencePort must not be null");
        this.slots = Objects.requireNonNull(semaphore, "Semaphore must not be null");
    }

    @Override
    public NameEvidence fetchNames(String externalId) {
        if (!slots.tryAcquire()) {
            throw new ExternalServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "External evidence service is busy; retry later"
            );
        }
        try {
            return delegate.fetchNames(externalId);
        } finally {
            slots.release();
        }
    }

    public int availableSlots() {
        return slots.availablePermits();
    }
}
