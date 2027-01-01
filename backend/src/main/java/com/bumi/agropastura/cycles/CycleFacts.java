package com.bumi.agropastura.cycles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * What one closed cycle actually did. A figure that cannot be worked out is null and its reason code is in
 * {@code missing}; {@code notes} says what the cost leaves out.
 */
public record CycleFacts(String label, String profileKind, UUID profileId, UUID profileVersionId,
                         LocalDate startedOn, LocalDate endedOn, BigDecimal yieldKg, BigDecimal survivalPct,
                         BigDecimal fcr, Set<String> missing, Set<String> notes) {}
