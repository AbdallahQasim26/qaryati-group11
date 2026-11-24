package com.group11.qaryati.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Domain exception for upstream external service failures, timeouts, or unexpected payloads.
 * Maps to HTTP 502 Bad Gateway (default), 503 Service Unavailable, or 504 Gateway Timeout.
 * 
 * @author AliFoq
 */
public class ExternalServiceException extends BaseDomainException {
    public ExternalServiceException(String message) {
        super(HttpStatus.BAD_GATEWAY, "Bad Gateway", message);
    }

    public ExternalServiceException(HttpStatus status, String message) {
        super(status, status.getReasonPhrase(), message);
    }

    public ExternalServiceException(String message, Throwable cause) {
        super(HttpStatus.BAD_GATEWAY, "Bad Gateway", message, cause);
    }
}
