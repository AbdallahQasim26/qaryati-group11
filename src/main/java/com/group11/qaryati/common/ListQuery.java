package com.group11.qaryati.common;

import java.util.Map;
import com.group11.qaryati.common.exception.ValidationException;

public final class ListQuery {
    private ListQuery() { }

    public static String search(String value) {
        String text = value == null ? "" : value.strip();
        if (text.length() > 200 || text.indexOf(0) >= 0) {
            throw new ValidationException("Invalid search text (maximum 200 characters)");
        }
        return text;
    }

    public static String like(String text) {
        return "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    /** Only server-defined SQL columns and directions enter the ORDER BY clause. */
    public static String orderBy(String sort, Map<String, String> columns, String uniqueColumn) {
        boolean descending = sort.startsWith("-");
        String column = columns.get(descending ? sort.substring(1) : sort);
        if (column == null) {
            throw new ValidationException("Invalid sort field");
        }
        String direction = descending ? " DESC" : " ASC";
        String order = " ORDER BY " + column + direction;
        return column.equals(uniqueColumn) ? order : order + ", " + uniqueColumn + direction;
    }
}
