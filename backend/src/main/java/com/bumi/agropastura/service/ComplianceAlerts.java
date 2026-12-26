package com.bumi.agropastura.service;

import java.util.Set;

/** Alert codes that only a person may close, with a reason. The database enforces the same list (029). */
public final class ComplianceAlerts {

    public static final String PHI_ON_HARVEST = "PHI_CONFLICT_ON_HARVEST";
    public static final String RETRO_PHI = "RETROACTIVE_PHI_CONFLICT";
    public static final String RETRO_WITHDRAWAL = "RETROACTIVE_WITHDRAWAL_CONFLICT";

    public static final Set<String> CODES = Set.of(PHI_ON_HARVEST, RETRO_PHI, RETRO_WITHDRAWAL);

    private ComplianceAlerts() {
    }
}
