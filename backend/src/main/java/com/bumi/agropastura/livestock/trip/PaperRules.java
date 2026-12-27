package com.bumi.agropastura.livestock.trip;

import com.bumi.agropastura.livestock.trip.TripDtos.PaperDto;
import com.bumi.agropastura.livestock.trip.TripDtos.PaperState;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure paper rules per route (Permentan 17/2023, articles 4, 14, 27).
 * The app tracks and checks papers; it never issues an official certificate.
 */
public final class PaperRules {

    public static final int VET_CERTIFICATE_VALID_DAYS = 30;
    public static final String REGULATION_SOURCE = "Permentan 17/2023 (articles 4, 14, 27)";

    private PaperRules() {
    }

    /** Required paper types for a given route. */
    public static Set<String> needed(String route) {
        Set<String> types = new LinkedHashSet<>();
        switch (route) {
            case "within_regency" -> {
                // none required; health_letter is offered as optional
            }
            case "between_regencies" -> {
                types.add("vet_certificate");
                types.add("entry_letter");
            }
            case "between_provinces" -> {
                types.add("vet_certificate");
                types.add("entry_letter");
                types.add("exit_letter");
            }
            case "between_islands" -> {
                types.add("vet_certificate");
                types.add("quarantine");
            }
            default -> {
            }
        }
        return types;
    }

    /** Validity of a single paper on {@code on}: {@code valid} or {@code expired}. */
    public static String state(PaperDto paper, LocalDate on) {
        if (paper == null) return "missing";
        if (paper.validUntil() == null) return "valid";
        // Day 30 after issue is valid; day 31 is expired.
        return on.isAfter(paper.validUntil()) ? "expired" : "valid";
    }

    /** Summary state across all needed papers for a route: {@code valid}, {@code expired}, or {@code missing}. */
    public static List<PaperState> evaluate(String route, List<PaperDto> papers, LocalDate on) {
        Set<String> req = needed(route);
        List<PaperState> out = new ArrayList<>();
        Set<String> types = new LinkedHashSet<>(req);
        for (PaperDto p : papers) types.add(p.type());
        for (String type : types) {
            List<PaperDto> matching = papers.stream()
                    .filter(p -> p.type().equals(type))
                    .sorted(Comparator.comparing(PaperDto::validUntil, Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();
            String st;
            if (matching.isEmpty()) {
                st = "missing";
            } else if (matching.stream().anyMatch(p -> "valid".equals(state(p, on)))) {
                st = "valid";
            } else {
                st = "expired";
            }
            out.add(new PaperState(type, req.contains(type), st));
        }
        return out;
    }

    public static String summaryState(String route, List<PaperDto> papers, LocalDate on) {
        List<PaperState> states = evaluate(route, papers, on).stream().filter(PaperState::needed).toList();
        if (states.isEmpty()) return "valid";
        if (states.stream().anyMatch(s -> "missing".equals(s.state()))) return "missing";
        if (states.stream().anyMatch(s -> "expired".equals(s.state()))) return "expired";
        return "valid";
    }
}
