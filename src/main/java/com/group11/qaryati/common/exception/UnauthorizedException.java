package com.group11.qaryati.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Domain exception for unauthenticated requests. Maps to HTTP 401 Unauthorized.
 * 
 * @author AliFoq
 */
public class UnauthorizedException extends BaseDomainException {
    public UnauthorizedException(String message) {
        super(HttpStatus.UNAUTHORIZED, "Unauthorized", message);
    }

    public UnauthorizedException() {
        super(HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication required");
    }
}
