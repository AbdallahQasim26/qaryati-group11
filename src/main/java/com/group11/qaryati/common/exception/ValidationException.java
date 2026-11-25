package com.group11.qaryati.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Domain exception for invariant, parameter, or draft validation failures. Maps to HTTP 400 Bad Request.
 * 
 * @author AliFoq
 */
public class ValidationException extends BaseDomainException {
    public ValidationException(String message) {
        super(HttpStatus.BAD_REQUEST, "Bad Request", message);
    }
}
