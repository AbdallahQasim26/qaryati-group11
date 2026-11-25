package com.group11.qaryati.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Domain exception for missing resources. Maps to HTTP 404 Not Found.
 * 
 * @author AliFoq
 */
public class ResourceNotFoundException extends BaseDomainException {
    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "Resource Not Found", message);
    }

    public ResourceNotFoundException(String resourceType, Object identifier) {
        super(HttpStatus.NOT_FOUND, "Resource Not Found", resourceType + " with identifier '" + identifier + "' not found");
    }
}
