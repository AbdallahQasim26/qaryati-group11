package com.group11.qaryati.common.exception;

import java.io.Serial;
import org.springframework.http.HttpStatus;

/**
 * Domain exception for missing resources. Maps to HTTP 404 Not Found.
 * 
 * @author AliFoq
 */
public class ResourceNotFoundException extends BaseDomainException {
    @Serial
    private static final long serialVersionUID = 2647854639998309707L;

    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "Resource Not Found", message);
    }

    public ResourceNotFoundException(String resourceType, Object identifier) {
        super(HttpStatus.NOT_FOUND, "Resource Not Found", resourceType + " with identifier '" + identifier + "' not found");
    }
}
