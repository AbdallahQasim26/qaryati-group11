package com.group11.qaryati.common;

import com.group11.qaryati.common.exception.ValidationException;

/**
 * Shared pagination bounds validation with integer-overflow protection.
 */
public final class PageValidation {

    public static final int DEFAULT_MAX_PAGE_SIZE = 100;

    private PageValidation() {
    }

    public static void validatePage(int page, int size) {
        validatePage(page, size, DEFAULT_MAX_PAGE_SIZE);
    }

    public static void validatePage(int page, int size, int maxSize) {
        if (page < 0 || size < 1 || size > maxSize) {
            throw new ValidationException("Invalid page or size (1-" + maxSize + ")");
        }
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new ValidationException("Page offset too large");
        }
    }
}
