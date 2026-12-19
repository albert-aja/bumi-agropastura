package com.bumi.agropastura.simulator;

import java.util.List;
import java.util.Map;

/** The ingest endpoint's 200 response: {@code rejected} items are {@code {"index": i, "reason": "..."}}. */
public record IngestResultDto(int accepted, int duplicates, List<Map<String, Object>> rejected) {
    public IngestResultDto {
        rejected = rejected == null ? List.of() : List.copyOf(rejected);
    }
}
