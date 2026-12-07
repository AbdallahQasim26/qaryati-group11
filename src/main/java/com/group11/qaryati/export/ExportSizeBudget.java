package com.group11.qaryati.export;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Rejects oversized text while rows are fetched, before building the complete DTO graph. */
final class ExportSizeBudget {
    static final int MAX_BYTES = 10 * 1024 * 1024;
    private int remaining = MAX_BYTES;

    String text(String value, boolean emitted) {
        if (!emitted || value == null) return value;
        // Encoding, JSON escaping, and CSV quoting cannot make valid UTF-8 text shorter.
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x80) remaining--;
            else if (ch < 0x800) remaining -= 2;
            else if (Character.isHighSurrogate(ch) && i + 1 < value.length()
                    && Character.isLowSurrogate(value.charAt(i + 1))) {
                remaining -= 4;
                i++;
            } else remaining -= 3;
            if (remaining < 0) throw tooLarge();
        }
        return value;
    }

    static ResponseStatusException tooLarge() {
        return new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE,
                "Export exceeds the 10 MiB response limit");
    }
}
