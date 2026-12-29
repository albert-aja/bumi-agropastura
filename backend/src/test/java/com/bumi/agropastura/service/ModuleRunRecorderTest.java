package com.bumi.agropastura.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ModuleRunRecorderTest {

    private final ModuleRunRecorder recorder = new ModuleRunRecorder(
            null, null, null, null, null, null, null, null, null, null,
            null, new ObjectMapper(), Clock.fixed(Instant.parse("2026-12-29T00:00:00Z"), ZoneOffset.UTC), null);

    @Test
    void identicalDewpointOutputsIgnoringClockFields_matchAsUnchanged() {
        String storedOutputs = """
                {"minDepressionC":1.5,"riskHours":2,"evaluatedAt":"2026-12-29T00:00:00Z","provenance":{"closedHoursUntil":"2026-12-29T00:00:00Z","zone":"Z1"}}""";
        String storedFlags = """
                {"evaluatedCodes":["CONDENSATION_RISK"],"periodClosed":false}""";
        String storedCompleteness = """
                {"complete":true,"missing":[]}""";

        Map<String, Object> nextOutputs = Map.of(
                "minDepressionC", 1.5,
                "riskHours", 2,
                "evaluatedAt", "2026-12-29T00:15:00Z",
                "provenance", Map.of("closedHoursUntil", "2026-12-29T00:15:00Z", "zone", "Z1"));
        Map<String, Object> nextFlags = Map.of("evaluatedCodes", List.of("CONDENSATION_RISK"), "periodClosed", false);
        Map<String, Object> nextCompleteness = Map.of("complete", true, "missing", List.of());

        assertTrue(recorder.sameSemanticResult(
                "accepted", storedOutputs, storedFlags, storedCompleteness,
                "accepted", nextOutputs, nextFlags, nextCompleteness));

        Map<String, Object> changedOutputs = Map.of(
                "minDepressionC", 1.0,
                "riskHours", 3,
                "evaluatedAt", "2026-12-29T00:15:00Z",
                "provenance", Map.of("closedHoursUntil", "2026-12-29T00:15:00Z", "zone", "Z1"));
        assertFalse(recorder.sameSemanticResult(
                "accepted", storedOutputs, storedFlags, storedCompleteness,
                "accepted", changedOutputs, nextFlags, nextCompleteness));
    }

    @Test
    void repeatedIdenticalIncompleteRuns_match_butChangedMissingKeysDoNot() {
        String storedOutputs = """
                {"minDepressionC":null,"provenance":{"zone":"Z1"}}""";
        String storedFlags = """
                {"evaluatedCodes":[],"periodClosed":false}""";
        String storedCompleteness = """
                {"complete":false,"missing":["temp_c","rh_pct"]}""";

        Map<String, Object> sameMissing = Map.of("complete", false, "missing", List.of("temp_c", "rh_pct"));
        Map<String, Object> fewerMissing = Map.of("complete", false, "missing", List.of("rh_pct"));
        Map<String, Object> outputs = Map.of("minDepressionC", "null", "provenance", Map.of("zone", "Z1"));
        Map<String, Object> flags = Map.of("evaluatedCodes", List.of(), "periodClosed", false);

        assertTrue(recorder.sameSemanticResult(
                "incomplete", storedOutputs, storedFlags, storedCompleteness,
                "incomplete", Map.of("provenance", Map.of("zone", "Z1"), "minDepressionC", java.util.Optional.ofNullable((Object) null).orElse(new ObjectMapper().nullNode())),
                flags, sameMissing));
        assertFalse(recorder.sameSemanticResult(
                "incomplete", storedOutputs, storedFlags, storedCompleteness,
                "incomplete", outputs, flags, fewerMissing));
        assertFalse(recorder.sameSemanticResult(
                "incomplete", storedOutputs, storedFlags, storedCompleteness,
                "accepted", outputs, flags, sameMissing));
    }
}

