package com.bumi.agropastura.bioconversion;

import com.bumi.agropastura.bioconversion.BioconversionDtos.PublishBioconversionVersionRequest;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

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

    @Test
    void validateRangesRejectsInvertedBoundsAndAllowsAllNull() {
        var allNull = new PublishBioconversionVersionRequest(
                null, null, null, null, null, null, null, null, null, null, "PLACEHOLDER");
        assertDoesNotThrow(() -> BioconversionService.validateRanges(allNull));

        var badDays = new PublishBioconversionVersionRequest(
                null, null, 20, 10, null, null, null, null, null, null, null);
        assertThrows(ResponseStatusException.class, () -> BioconversionService.validateRanges(badDays));

        var badTemp = new PublishBioconversionVersionRequest(
                null, null, null, null, new BigDecimal("35"), new BigDecimal("25"), null, null, null, null, null);
        assertThrows(ResponseStatusException.class, () -> BioconversionService.validateRanges(badTemp));

        var badRh = new PublishBioconversionVersionRequest(
                null, null, null, null, null, null, new BigDecimal("85"), new BigDecimal("60"), null, null, null);
        assertThrows(ResponseStatusException.class, () -> BioconversionService.validateRanges(badRh));

        var valid = new PublishBioconversionVersionRequest(
                null, List.of("organic_kitchen_waste"), 12, 18,
                new BigDecimal("24"), new BigDecimal("32"),
                new BigDecimal("60"), new BigDecimal("80"),
                new BigDecimal("18.5"), null, "verified test");
        assertDoesNotThrow(() -> BioconversionService.validateRanges(valid));
    }
}
