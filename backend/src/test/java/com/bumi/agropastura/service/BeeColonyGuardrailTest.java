package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.CoreOpsDtos.GroupRequest;
import com.bumi.agropastura.dto.CoreOpsDtos.LivestockEventRequest;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.DayInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Heat;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Item;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.RationConfig;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.RationInput;
import com.bumi.agropastura.livestock.LivestockMath;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Tier 2 catalog part 2: bee colonies (honey / beeswax), no-feed herds, and the permanent exclusions. */
class BeeColonyGuardrailTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();
    private static final LocalDate D = LocalDate.of(2027, 1, 30);

    private static LivestockEventRequest output(String product) {
        return new LivestockEventRequest(UUID.randomUUID(), "output", null, new BigDecimal("2.5"), "kg", null, product,
                null, null, null, OffsetDateTime.now(), null);
    }

    private static GroupRequest group(String species) {
        return new GroupRequest("H-1", "Herd", species, UUID.randomUUID(), 5);
    }

    @Test
    void beeHerdAndHoneyBeeswaxOutputPassValidation() {
        assertTrue(VALIDATOR.validate(group("bee")).isEmpty());
        for (String product : List.of("honey", "beeswax")) {
            LivestockEventRequest r = output(product);
            assertTrue(VALIDATOR.validate(r).isEmpty(), product);
            assertDoesNotThrow(() -> HerdEventService.validate(r));
        }
        assertThrows(IllegalArgumentException.class, () -> HerdEventService.validate(
                new LivestockEventRequest(UUID.randomUUID(), "output", null, null, null, null, "honey",
                        null, null, null, OffsetDateTime.now(), null)));
    }

    @Test
    void permanentlyExcludedAnimalsAndProductsAreRejected() {
        for (String species : List.of("luwak", "crocodile", "horse", "rabbit", "wheat")) {
            assertFalse(VALIDATOR.validate(group(species)).isEmpty(), species);
        }
        assertFalse(VALIDATOR.validate(output("civet_coffee")).isEmpty());
    }

    @Test
    void beeHasNoDueDateAndNoHeatCheck() {
        assertNull(LivestockMath.defaultGestationDays("bee"));
        assertNull(LivestockMath.defaultHeatCycleDays("bee"));
        assertNull(LivestockMath.expectedDue("bee", D));
        assertNull(LivestockMath.heatCheck("bee", D));
        assertNull(LivestockMath.expectedDueDate(D, null));
        assertNull(LivestockMath.heatCheckDate(D, null));
    }

    @Test
    void noFeedHerdNeverRaisesAppetiteRunwayOrFcrAlerts() {
        RationConfig config = RationConfig.from(Map.of("appetite_window_days", 5, "appetite_consecutive_days", 3,
                "appetite_drop_ratio", 0.80, "thi_mild_intake_factor", 0.90, "thi_critical_intake_factor", 0.75,
                "feed_runway_warn_days", 7, "feed_runway_critical_days", 3, "fcr_window_days", 30,
                "fcr_min_span_days", 14, "species_max_fcr", Map.of("cattle", 8.5)));
        // even a window that would trip the appetite rule for a fed species stays silent for a colony
        List<DayInput> window = List.of(
                new DayInput(D.minusDays(2), 10, 2.0, Heat.NORMAL, 1.0, null),
                new DayInput(D.minusDays(1), 10, 2.0, Heat.NORMAL, 1.0, null),
                new DayInput(D, 10, 2.0, Heat.NORMAL, 1.0, null));
        FaunaRationModule m = new FaunaRationModule(new RationInput("bee", 10, true, window,
                List.of(new Item("i1", "FEED", 2.0)), null, "not a current-day run", null, config, null, null,
                "bee colonies do not use a ration"));
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        assertTrue(ctx.alerts().stream().map(AlertDraft::code).toList().isEmpty());
        var result = m.resultOf(ctx);
        assertTrue(result.evaluatedCodes().containsAll(List.of("APPETITE_DROP_ALERT", "FEED_INVENTORY_LOW", "FCR_DEGRADED")));
    }

    @Test
    void migrationSeedsOnlyPlaceholderGuardedTier2ProfilesAndNoExcludedOnes() throws Exception {
        Path root = Path.of("..").toAbsolutePath().normalize();
        Path sql = Files.list(root.resolve("supabase/migrations"))
                .filter(p -> p.getFileName().toString().endsWith("_tier2_biological_catalog_part2.sql"))
                .findFirst().orElseThrow();
        String text = Files.readString(sql);
        String lower = text.toLowerCase(Locale.ROOT);

        for (String excluded : List.of("luwak", "crocodile", "wheat", "bsf", "maggot", "frass", "jamur", "merang")) {
            assertFalse(lower.contains("'" + excluded) || lower.contains(excluded + "'"), excluded);
        }
        for (String code : List.of("CITRUS", "DURIAN", "AVOCADO", "PINEAPPLE", "MANGO", "GINGER", "TURMERIC",
                "BLACK_PEPPER", "GRAPES", "STRAWBERRY", "LETTUCE", "PAK_CHOI", "KALE", "SPINACH_BAYAM", "KANGKUNG",
                "BEE_TRIGONA", "BEE_HONEY", "EEL_SIDAT", "EEL_BELUT", "OYSTER")) {
            assertTrue(text.contains("'" + code + "'"), code);
        }
        assertFalse(lower.matches("(?s).*\\bupdate\\s+(crop|species|aqua)_profile_versions.*"));
        assertFalse(lower.matches("(?s).*\\bdelete\\s+from\\s+(crop|species|aqua)_profile_versions.*"));
        assertEquals(3, count(text, "PLACEHOLDER pending"), "crop, bee and aqua version seeds each carry PLACEHOLDER notes");
        assertEquals(6, count(text, "on conflict"), "every profile and version seed is idempotent");
        assertTrue(text.contains("'colony', 'colony', false, 'none', 'recurring', array['honey', 'beeswax']"));
        assertTrue(text.contains("('OYSTER',    'Oyster (Tiram)', 'bivalve',                false)"));
        assertTrue(text.trim().endsWith("call public.apply_api_policies();"));
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + 1)) n++;
        return n;
    }
}
