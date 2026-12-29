package com.bumi.agropastura.dto;

import org.springframework.http.ResponseEntity;

import java.util.List;

/**
 * Shared offset-pagination envelope returned by list endpoints when {@code paged=true}.
 * Legacy callers omitting {@code paged=true} receive the raw JSON array plus
 * {@code X-Total-Count}, {@code X-Limit}, {@code X-Offset}, and {@code X-Has-More} headers.
 */
public record PageResponse<T>(
        List<T> items,
        int limit,
        int offset,
        long totalCount,
        boolean hasMore
) {
    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    public static int clampLimit(Integer limit) {
        if (limit == null) return DEFAULT_LIMIT;
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    public static int clampOffset(Integer offset) {
        if (offset == null) return 0;
        return Math.max(0, offset);
    }

    public static <T> PageResponse<T> of(List<T> items, int limit, int offset, long totalCount) {
        int safeLimit = clampLimit(limit);
        int safeOffset = clampOffset(offset);
        long safeTotal = Math.max(0L, totalCount);
        boolean hasMore = safeOffset + (long) items.size() < safeTotal;
        return new PageResponse<>(items, safeLimit, safeOffset, safeTotal, hasMore);
    }

    /**
     * Escapes SQL LIKE wildcards ({@code \}, {@code %}, {@code _}) for parameterized
     * {@code ILIKE ... ESCAPE '\'} queries.
     */
    public static String escapeLike(String raw) {
        if (raw == null) return "";
        return raw.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    /**
     * Returns either the typed {@link PageResponse} envelope ({@code paged=true})
     * or the raw item array with pagination headers ({@code paged=false}).
     */
    public static <T> ResponseEntity<?> respond(PageResponse<T> page, boolean paged) {
        Object body = paged ? page : page.items();
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(page.totalCount()))
                .header("X-Limit", String.valueOf(page.limit()))
                .header("X-Offset", String.valueOf(page.offset()))
                .header("X-Has-More", String.valueOf(page.hasMore()))
                .body(body);
    }
}
