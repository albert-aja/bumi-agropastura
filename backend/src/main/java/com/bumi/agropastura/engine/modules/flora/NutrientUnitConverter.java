package com.bumi.agropastura.engine.modules.flora;

/** Pure unit and basis conversions of soil and fertilizer nutrients. flora.npk works on elemental N, P, K in kg/ha. */
public final class NutrientUnitConverter {

    public static final double P_PER_P2O5 = 0.4364;
    public static final double K_PER_K2O = 0.8301;
    public static final String ELEMENT = "element";
    public static final String ELEMENTAL = "elemental";
    public static final String OXIDE = "oxide";

    private NutrientUnitConverter() {}

    /** @param value P, or P2O5 when {@code basis} is oxide */
    public static double elementalP(double value, String basis) {
        return value * factor(basis, P_PER_P2O5);
    }

    /** @param value K, or K2O when {@code basis} is oxide */
    public static double elementalK(double value, String basis) {
        return value * factor(basis, K_PER_K2O);
    }

    /** mg/kg of soil to kg/ha over the sampled depth: mg/kg * depth (cm) * bulk density (g/cm3) * 0.1. */
    public static double mgKgToKgHa(double mgKg, Double depthCm, Double bulkDensity) {
        if (depthCm == null || bulkDensity == null || !(depthCm > 0) || !(bulkDensity > 0))
            throw new IllegalArgumentException("mg_kg needs sampleDepthCm and bulkDensityGCm3 above 0");
        return mgKg * depthCm * bulkDensity * 0.1;
    }

    private static double factor(String basis, double oxide) {
        if (OXIDE.equals(basis)) return oxide;
        if (ELEMENT.equals(basis) || ELEMENTAL.equals(basis)) return 1;
        throw new IllegalArgumentException("pkBasis must be element, elemental or oxide");
    }
}
