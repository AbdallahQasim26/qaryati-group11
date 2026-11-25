package com.group11.qaryati.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Domain exception for state or concurrency conflicts. Maps to HTTP 409 Conflict.
 * 
 * @author AliFoq
 */
public class ConflictException extends BaseDomainException {
    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, "Conflict", message);
    }
}
