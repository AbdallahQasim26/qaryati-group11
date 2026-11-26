package com.group11.qaryati.common.exception;

import java.io.Serial;
import org.springframework.http.HttpStatus;

/**
 * Domain exception for unauthenticated requests. Maps to HTTP 401 Unauthorized.
 * 
 * @author AliFoq
 */
public class UnauthorizedException extends BaseDomainException {
    @Serial
    private static final long serialVersionUID = 3154566194789848857L;

    public UnauthorizedException(String message) {
        super(HttpStatus.UNAUTHORIZED, "Unauthorized", message);
    }

    public UnauthorizedException() {
        super(HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication required");
    }
}
