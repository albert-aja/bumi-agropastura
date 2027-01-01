package com.bumi.agropastura.marketprice;

import java.util.List;

/**
 * SP2KP variants the server asks for. Pork (variant 103) is deliberately left out, so no pork price
 * can reach a Halal estate.
 */
final class Sp2kpVariantCatalog {

    record Variant(String id, String commodityCode, String unit) {}

    static final List<Variant> VARIANTS = List.of(
            new Variant("34", "CORN", "kg"),
            new Variant("52", "RICE_MEDIUM", "kg"),
            new Variant("51", "RICE_PREMIUM", "kg"),
            new Variant("1", "RICE_BULOG", "kg"),
            new Variant("28", "SOYBEAN_LOCAL", "kg"),
            new Variant("48", "SOYBEAN_IMPORT", "kg"),
            new Variant("26", "WHEAT_FLOUR", "kg"),
            new Variant("19", "BEEF_CARCASS", "kg"),
            new Variant("27", "POULTRY_BROILER", "kg"),
            new Variant("43", "POULTRY_KAMPUNG", "head"),
            new Variant("25", "EGG", "kg"),
            new Variant("44", "EGG_KAMPUNG", "kg"),
            new Variant("24", "BANDENG", "kg"),
            new Variant("30", "MACKEREL", "kg"),
            new Variant("20", "TUNA_TONGKOL", "kg"),
            new Variant("23", "ANCHOVY_TERI", "kg"),
            new Variant("40", "SHRIMP_FRESH", "kg"),
            new Variant("16", "PALM_OIL_BULK", "liter"),
            new Variant("17", "PALM_OIL_PACKED", "liter"),
            new Variant("18", "MINYAKITA", "liter"),
            new Variant("14", "SUGAR_BULK", "kg"),
            new Variant("15", "SUGAR_PACKED", "kg"),
            new Variant("13", "SHALLOT", "kg"),
            new Variant("38", "GARLIC_HONAN", "kg"),
            new Variant("39", "GARLIC_KATING", "kg"),
            new Variant("37", "ONION", "kg"),
            new Variant("9", "CHILI_RED_LARGE", "kg"),
            new Variant("2", "CHILI_RED_CURLY", "kg"),
            new Variant("11", "CHILI_CAYENNE_GREEN", "kg"),
            new Variant("10", "CHILI_CAYENNE_RED", "kg"),
            new Variant("56", "TOMATO", "kg"),
            new Variant("54", "BANANA", "kg"),
            new Variant("55", "CITRUS", "kg"),
            new Variant("8", "POTATO_LARGE", "kg"),
            new Variant("45", "PEANUT", "kg"),
            new Variant("46", "MUNG_BEAN", "kg"));

    private Sp2kpVariantCatalog() {}
}
