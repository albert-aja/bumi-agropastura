package com.bumi.agropastura.livestock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.function.Function;

/**
 * Weighted figures of a mix. Dry matter is weighted by wet kg; protein and energy (dry-matter basis) by dry-matter kg.
 * A figure missing on any ingredient stays null. Pure logic.
 */
public final class FeedBlend {
    private FeedBlend() {}

    public record Part(BigDecimal kg, BigDecimal dryMatterPct, BigDecimal crudeProteinPct, BigDecimal meMjKg,
                       BigDecimal tdnPct) {}

    public record Blend(BigDecimal dryMatterPct, BigDecimal crudeProteinPct, BigDecimal meMjKg, BigDecimal tdnPct) {}

    public static Blend of(List<Part> parts) {
        if (parts.isEmpty() || parts.stream().anyMatch(p -> p.dryMatterPct() == null)) {
            return new Blend(null, null, null, null);
        }
        BigDecimal wet = BigDecimal.ZERO;
        BigDecimal dry = BigDecimal.ZERO; // kg x percent
        for (Part p : parts) {
            wet = wet.add(p.kg());
            dry = dry.add(p.kg().multiply(p.dryMatterPct()));
        }
        return new Blend(dry.divide(wet, 2, RoundingMode.HALF_UP),
                onDryMatter(parts, dry, Part::crudeProteinPct),
                onDryMatter(parts, dry, Part::meMjKg),
                onDryMatter(parts, dry, Part::tdnPct));
    }

    private static BigDecimal onDryMatter(List<Part> parts, BigDecimal dry, Function<Part, BigDecimal> field) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Part p : parts) {
            BigDecimal v = field.apply(p);
            if (v == null) return null;
            sum = sum.add(p.kg().multiply(p.dryMatterPct()).multiply(v));
        }
        return sum.divide(dry, 2, RoundingMode.HALF_UP);
    }
}
