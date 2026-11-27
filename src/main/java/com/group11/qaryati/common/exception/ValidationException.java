package com.group11.qaryati.common.exception;

import java.io.Serial;
import org.springframework.http.HttpStatus;

/**
 * Domain exception for invariant, parameter, or draft validation failures. Maps to HTTP 400 Bad Request.
 * 
 * @author AliFoq
 */
public class ValidationException extends BaseDomainException {
    @Serial
    private static final long serialVersionUID = 4319411092804014768L;

    public ValidationException(String message) {
        super(HttpStatus.BAD_REQUEST, "Bad Request", message);
    }
}
