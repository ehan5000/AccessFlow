package com.accessflow.common.csv;

import java.util.List;
import java.util.function.Function;

/**
 * Minimal RFC 4180 CSV writer with spreadsheet formula-injection protection.
 *
 * <p>Exports open in Excel/Sheets, where a cell beginning with {@code = + - @}, tab or carriage
 * return can be evaluated as a formula (CWE-1236). Such values are prefixed with a single quote
 * so they render as text. Exported data includes user-supplied justifications, so this matters.
 */
public final class CsvWriter {

    private CsvWriter() {
    }

    public static <T> String write(List<String> headers, List<T> rows, Function<T, List<?>> rowMapper) {
        StringBuilder out = new StringBuilder();
        appendRow(out, headers);
        for (T row : rows) {
            appendRow(out, rowMapper.apply(row));
        }
        return out.toString();
    }

    private static void appendRow(StringBuilder out, List<?> values) {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(escape(values.get(i)));
        }
        out.append("\r\n");
    }

    static String escape(Object value) {
        if (value == null) {
            return "";
        }
        String text = neutralizeFormula(value.toString());
        boolean needsQuoting = text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
        if (!needsQuoting) {
            return text;
        }
        return '"' + text.replace("\"", "\"\"") + '"';
    }

    static String neutralizeFormula(String text) {
        if (text.isEmpty()) {
            return text;
        }
        char first = text.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + text;
        }
        return text;
    }
}
