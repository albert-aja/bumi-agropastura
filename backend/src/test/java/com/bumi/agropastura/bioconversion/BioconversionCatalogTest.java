package com.bumi.agropastura.bioconversion;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Static schema & guardrail verification for Phase 3 bioconversion_substrate catalog (no DB required).
 */
class BioconversionCatalogTest {

    @Test
    void migrationSeedsOnlyPlaceholderBioconversionProfilesAndNoExcludedSpecies() throws Exception {
        Path root = Path.of("..").toAbsolutePath().normalize();
        Path sql = Files.list(root.resolve("supabase/migrations"))
                .filter(p -> p.getFileName().toString().endsWith("_bioconversion_substrate_catalog.sql"))
                .findFirst().orElseThrow();
        String text = Files.readString(sql);
        String lower = text.toLowerCase(Locale.ROOT);

        for (String excluded : List.of("luwak", "crocodile", "wheat")) {
            assertFalse(lower.contains("'" + excluded) || lower.contains(excluded + "'"),
                    "Excluded species found in migration: " + excluded);
        }
        for (String code : List.of("BSF_MAGGOT", "JAMUR_TIRAM", "JAMUR_MERANG")) {
            assertTrue(text.contains("'" + code + "'"), "Missing profile code: " + code);
        }
        assertTrue(lower.contains("forbid_mutation()"), "Immutable triggers must use forbid_mutation()");
        assertTrue(text.contains("trg_bioconv_profile_versions_immutable"));
        assertTrue(text.contains("trg_bioconv_lot_outputs_immutable"));
        assertTrue(text.contains("PLACEHOLDER pending bioconversion/agronomy review"));
        assertTrue(text.contains("is_placeholder"));
        assertTrue(text.contains("auth_has_org_role"));
        assertTrue(text.contains("auth_has_farm_role"));
        assertFalse(lower.matches("(?s).*\\bupdate\\s+bioconversion_substrate_profile_versions\\b.*"));
        assertFalse(lower.matches("(?s).*\\bdelete\\s+from\\s+bioconversion_substrate_profile_versions\\b.*"));
        assertFalse(lower.matches("(?s).*\\bupdate\\s+bioconversion_lot_outputs\\b.*"));
        assertFalse(lower.matches("(?s).*\\bdelete\\s+from\\s+bioconversion_lot_outputs\\b.*"));
        assertTrue(text.trim().endsWith("call public.apply_api_policies();"));
    }
}
