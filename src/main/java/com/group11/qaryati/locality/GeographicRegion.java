package com.group11.qaryati.locality;

import com.group11.qaryati.common.exception.ValidationException;
import java.util.Locale;
import java.util.Set;

public final class GeographicRegion {
    private static final Set<String> VALUES = Set.of("WEST_BANK", "GAZA_STRIP", "PALESTINE_1948");

    private GeographicRegion() { }

    public static boolean supported(String value) { return value != null && VALUES.contains(value); }

    public static String filter(String value) {
        if (value == null || value.isBlank()) return "";
        var key = value.strip().toUpperCase(Locale.ROOT);
        if (!supported(key)) throw new ValidationException("Invalid geographic region");
        return key;
    }
}
