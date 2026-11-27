package com.group11.qaryati.common.exception;

import java.io.Serial;
import org.springframework.http.HttpStatus;

/**
 * Domain exception for state or concurrency conflicts. Maps to HTTP 409 Conflict.
 * 
 * @author AliFoq
 */
public class ConflictException extends BaseDomainException {
    @Serial
    private static final long serialVersionUID = -8477966000466316514L;

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, "Conflict", message);
    }
}
