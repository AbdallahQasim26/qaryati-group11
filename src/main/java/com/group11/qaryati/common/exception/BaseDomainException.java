package com.group11.qaryati.common.exception;

import java.io.Serial;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Base abstract class for domain-specific HTTP exceptions conforming to RFC 7807 Problem Details.
 * Extends Spring's {@link ResponseStatusException} for seamless framework and test compatibility.
 * 
 * @author AliFoq
 */
public abstract class BaseDomainException extends ResponseStatusException {
    @Serial
    private static final long serialVersionUID = 449996203137133170L;

    private final String title;
    private final URI type;

    protected BaseDomainException(HttpStatus status, String title, String detail) {
        super(status, detail);
        this.title = title;
        this.type = URI.create("about:blank");
    }

    protected BaseDomainException(HttpStatus status, String title, String detail, URI type) {
        super(status, detail);
        this.title = title;
        this.type = type != null ? type : URI.create("about:blank");
    }

    protected BaseDomainException(HttpStatus status, String title, String detail, Throwable cause) {
        super(status, detail, cause);
        this.title = title;
        this.type = URI.create("about:blank");
    }

    public HttpStatus getStatus() {
        return HttpStatus.valueOf(getStatusCode().value());
    }

    public String getTitle() {
        return title;
    }

    public URI getType() {
        return type;
    }
}
