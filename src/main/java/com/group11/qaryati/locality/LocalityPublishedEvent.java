package com.group11.qaryati.locality;

/**
 * Domain event emitted when a locality or sourced locality fact is published,
 * triggering post-commit cache invalidation.
 */
public record LocalityPublishedEvent(Long villageId) {
}
