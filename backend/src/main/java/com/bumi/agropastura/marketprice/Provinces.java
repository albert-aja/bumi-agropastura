package com.bumi.agropastura.marketprice;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** PIHPS province ids against BPS 2-digit codes. */
public final class Provinces {

    public static final String NATIONAL = "NATIONAL";
    public static final String NATIONAL_LABEL = "Nasional";

    public record Province(int biId, String bpsCode, String name) {}

    private static final Map<String, Province> BY_BPS = Arrays.stream(new Province[]{
            p(1, "11", "Aceh"), p(2, "12", "Sumatera Utara"), p(3, "13", "Sumatera Barat"), p(4, "14", "Riau"),
            p(5, "21", "Kepulauan Riau"), p(6, "15", "Jambi"), p(7, "17", "Bengkulu"), p(8, "16", "Sumatera Selatan"),
            p(9, "19", "Kepulauan Bangka Belitung"), p(10, "18", "Lampung"), p(11, "36", "Banten"),
            p(12, "32", "Jawa Barat"), p(13, "31", "DKI Jakarta"), p(14, "33", "Jawa Tengah"),
            p(15, "34", "DI Yogyakarta"), p(16, "35", "Jawa Timur"), p(17, "51", "Bali"),
            p(18, "52", "Nusa Tenggara Barat"), p(19, "53", "Nusa Tenggara Timur"), p(20, "61", "Kalimantan Barat"),
            p(21, "63", "Kalimantan Selatan"), p(22, "62", "Kalimantan Tengah"), p(23, "64", "Kalimantan Timur"),
            p(24, "65", "Kalimantan Utara"), p(25, "75", "Gorontalo"), p(26, "73", "Sulawesi Selatan"),
            p(27, "74", "Sulawesi Tenggara"), p(28, "72", "Sulawesi Tengah"), p(29, "71", "Sulawesi Utara"),
            p(30, "76", "Sulawesi Barat"), p(31, "81", "Maluku"), p(32, "82", "Maluku Utara"), p(33, "91", "Papua"),
            p(34, "92", "Papua Barat"),
    }).collect(Collectors.toUnmodifiableMap(Province::bpsCode, Function.identity()));

    private static Province p(int biId, String bpsCode, String name) {
        return new Province(biId, bpsCode, name);
    }

    public static Province byBps(String code) {
        return code == null ? null : BY_BPS.get(code);
    }

    public static boolean isValidBps(String code) {
        return code != null && BY_BPS.containsKey(code);
    }

    private Provinces() {}
}
