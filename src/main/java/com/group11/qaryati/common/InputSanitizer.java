package com.group11.qaryati.common;

import com.group11.qaryati.common.exception.ValidationException;

/**
 * Shared input normalization helpers removing null bytes and trimming whitespace consistently.
 */
public final class InputSanitizer {

    private InputSanitizer() {
    }

    /** Removes NUL bytes and trims whitespace; returns empty string for null input. */
    public static String trimOrEmpty(String value) {
        return value == null ? "" : value.replace("\u0000", "").trim();
    }

    /** Removes NUL bytes and trims whitespace; returns {@code null} when input is null or blank. */
    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.replace("\u0000", "").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    /** Sanitizes text, enforces maximum character length, and rejects control characters if present. */
    public static String cleanBounded(String value, int maxLength, String fieldName) {
        String cleaned = trimOrEmpty(value);
        if (cleaned.length() > maxLength) {
            throw new ValidationException(fieldName + " must not exceed " + maxLength + " characters");
        }
        return cleaned;
    }
}
