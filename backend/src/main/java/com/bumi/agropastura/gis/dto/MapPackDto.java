package com.bumi.agropastura.gis.dto;

/** reason is null, or one of not_configured, no_map, too_large, failed. */
public record MapPackDto(boolean available, String reason, String version, Long byteSize, String sha256) {

    public static MapPackDto unavailable(String reason) {
        return new MapPackDto(false, reason, null, null, null);
    }
}
