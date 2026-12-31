package com.bumi.agropastura.care;

import java.time.OffsetDateTime;
import java.util.List;

/** Wire type of GET /farms/{farmId}/care-cues. The server sends codes, never sentences. */
public final class CareCueDtos {

    private CareCueDtos() {}

    /**
     * @param recentSprayHours how long a spray with no recorded re-entry time counts as recent; null when not set
     */
    public record CareCueListDto(OffsetDateTime generatedAt, List<CareCueDto> cues, Integer recentSprayHours) {}
}
