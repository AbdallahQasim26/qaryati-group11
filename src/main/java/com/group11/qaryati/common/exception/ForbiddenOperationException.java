package com.group11.qaryati.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Domain exception for unauthorized actions or permission violations. Maps to HTTP 403 Forbidden.
 * 
 * @author AliFoq
 */
public class ForbiddenOperationException extends BaseDomainException {
    public ForbiddenOperationException(String message) {
        super(HttpStatus.FORBIDDEN, "Forbidden", message);
    }

    public ForbiddenOperationException() {
        super(HttpStatus.FORBIDDEN, "Forbidden", "Access denied");
    }
}
