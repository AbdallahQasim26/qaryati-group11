package com.group11.qaryati.common.exception;

import java.io.Serial;
import org.springframework.http.HttpStatus;

/**
 * Domain exception for unauthorized actions or permission violations. Maps to HTTP 403 Forbidden.
 * 
 * @author AliFoq
 */
public class ForbiddenOperationException extends BaseDomainException {
    @Serial
    private static final long serialVersionUID = 2700111028448085344L;

    public ForbiddenOperationException(String message) {
        super(HttpStatus.FORBIDDEN, "Forbidden", message);
    }

    public ForbiddenOperationException() {
        super(HttpStatus.FORBIDDEN, "Forbidden", "Access denied");
    }
}
