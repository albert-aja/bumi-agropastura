package com.bumi.agropastura.care;

import java.time.OffsetDateTime;
import java.util.List;

/** Wire type of GET /farms/{farmId}/care-cues. The server sends codes, never sentences. */
public final class CareCueDtos {

    private CareCueDtos() {}

    /**
     * @param recentSprayHours how long a spray with no recorded re-entry time counts as recent; null when not set
     * @param failedFamilies   rule families that could not be computed; their missing cues mean nothing
     * @param sprayVisible     false when this caller is not sent spray cues at all (no crop scope)
     */
    public record CareCueListDto(OffsetDateTime generatedAt, List<CareCueDto> cues, Integer recentSprayHours,
                                 List<String> failedFamilies, boolean sprayVisible) {}
}
