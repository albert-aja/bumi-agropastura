package com.bumi.agropastura.company;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Pure-Java read-only CSV / minimal PDF 1.4 summary generator for advisory digests.
 * No external PDF dependency required; output is strictly read-only summary data.
 */
public final class DigestExportBuilder {

    private DigestExportBuilder() {}

    public record DigestPayload(String contentType, String filename, byte[] bytes) {}

    public record DigestLine(String section, String metric, String value, String note) {}

    public static DigestPayload build(String scheduleName, String format, List<DigestLine> lines) {
        String safeBase = sanitizeFilename(scheduleName);
        if ("pdf".equalsIgnoreCase(format)) {
            return new DigestPayload("application/pdf", safeBase + ".pdf", buildPdf(scheduleName, lines));
        }
        return new DigestPayload("text/csv; charset=utf-8", safeBase + ".csv", buildCsv(lines));
    }

    public static byte[] buildCsv(List<DigestLine> lines) {
        StringBuilder sb = new StringBuilder();
        sb.append("section,metric,value,note\r\n");
        for (DigestLine line : lines) {
            sb.append(csvEscape(line.section())).append(',')
              .append(csvEscape(line.metric())).append(',')
              .append(csvEscape(line.value())).append(',')
              .append(csvEscape(line.note())).append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Produces a valid single-page PDF 1.4 document with Helvetica text lines. */
    public static byte[] buildPdf(String title, List<DigestLine> lines) {
        StringBuilder content = new StringBuilder();
        content.append("BT\n/F1 14 Tf\n50 760 Td\n(")
               .append(pdfEscape("Bumi Agropastura - " + title))
               .append(") Tj\n/F1 9 Tf\n0 -20 Td\n(")
               .append(pdfEscape("Advisory & Read-Only Operational Digest"))
               .append(") Tj\n/F1 10 Tf\n0 -18 Td\n");
        int shown = 0;
        for (DigestLine line : lines) {
            if (shown++ >= 40) break;
            String text = String.format("[%s] %s: %s%s",
                    nullToEmpty(line.section()),
                    nullToEmpty(line.metric()),
                    nullToEmpty(line.value()),
                    (line.note() == null || line.note().isBlank()) ? "" : " (" + line.note() + ")");
            content.append("0 -14 Td\n(").append(pdfEscape(text)).append(") Tj\n");
        }
        content.append("ET\n");
        byte[] stream = content.toString().getBytes(StandardCharsets.US_ASCII);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] offsets = new int[6];
        writeAscii(out, "%PDF-1.4\n");
        offsets[1] = out.size();
        writeAscii(out, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        offsets[2] = out.size();
        writeAscii(out, "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        offsets[3] = out.size();
        writeAscii(out, "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>\nendobj\n");
        offsets[4] = out.size();
        writeAscii(out, "4 0 obj\n<< /Length " + stream.length + " >>\nstream\n");
        out.writeBytes(stream);
        writeAscii(out, "endstream\nendobj\n");
        offsets[5] = out.size();
        writeAscii(out, "5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n");
        int xref = out.size();
        writeAscii(out, "xref\n0 6\n0000000000 65535 f \n");
        for (int i = 1; i <= 5; i++) {
            writeAscii(out, String.format("%010d 00000 n \n", offsets[i]));
        }
        writeAscii(out, "trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        return out.toByteArray();
    }

    static String csvEscape(String value) {
        if (value == null) return "";
        boolean needsQuotes = value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r");
        if (!needsQuotes) return value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static String pdfEscape(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == '(' || c == ')') sb.append('\\').append(c);
            else if (c >= 32 && c <= 126) sb.append(c);
            else sb.append('?');
        }
        return sb.toString();
    }

    private static String sanitizeFilename(String raw) {
        String s = raw == null ? "digest" : raw.trim().toLowerCase().replaceAll("[^a-z0-9]+", "-");
        s = s.replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "digest" : s;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static void writeAscii(ByteArrayOutputStream out, String s) {
        out.writeBytes(s.getBytes(StandardCharsets.US_ASCII));
    }
}
