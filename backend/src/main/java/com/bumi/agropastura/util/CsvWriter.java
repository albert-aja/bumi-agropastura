package com.bumi.agropastura.util;

/**
 * Shared RFC 4180 CSV cell formatter with spreadsheet formula-injection neutralization (D11).
 * Prefixes values starting with {@code =}, {@code +}, {@code -}, {@code @}, {@code \t}, or {@code \r}
 * with a leading single quote, matching the web {@code downloadCsv} helper.
 */
public final class CsvWriter {

    private CsvWriter() {}

    public static String cell(Object value) {
        if (value == null) return "";
        String s = value.toString();
        if (s.isEmpty()) return "";
        char first = s.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            s = "'" + s;
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
