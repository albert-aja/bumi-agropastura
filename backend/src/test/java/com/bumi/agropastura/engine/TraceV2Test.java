package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.trace.TraceStep;
import com.bumi.agropastura.engine.trace.TraceValue;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TraceV2Test {

    @Test
    void stepRecordsOneOutputWithUnit() {
        CalculationContext ctx = new CalculationContext();
        ctx.step("crop_et", "ET_c = ...", Map.of("ET0", TraceValue.of(5.1, "mm")), List.of("HEAT_STRESS"), 6.202, "mm");
        TraceStep s = ctx.traceV2().get(0);
        assertEquals(1, s.seq());
        assertEquals(6.202, s.outputValue());
        assertEquals("mm", s.unit());
        assertEquals(List.of("HEAT_STRESS"), s.flagsApplied());
    }

    @Test
    void nonFiniteOutput_isRejected() {
        CalculationContext ctx = new CalculationContext();
        assertThrows(IllegalStateException.class, () -> ctx.step("a", "f", Map.of(), List.of(), Double.NaN, "mm"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> ctx.step("a", "f", Map.of(), List.of(), Double.POSITIVE_INFINITY, "mm"));
        assertEquals("non-finite output in step a", e.getMessage());
        assertTrue(ctx.traceV2().isEmpty());
    }

    @Test
    void nonFiniteInput_isRejected() {
        CalculationContext ctx = new CalculationContext();
        assertThrows(IllegalStateException.class, () -> ctx.step("a", "f",
                Map.of("x", TraceValue.of(Double.NaN, "mm")), List.of(), 1.0, "mm"));
        assertThrows(IllegalStateException.class, () -> ctx.step("a", "f",
                Map.of("x", TraceValue.of(Double.NEGATIVE_INFINITY, "mm")), List.of(), 1.0, "mm"));
    }

    @Test
    void haltedV2Module_tracesSkippedStepsWithNullOutput() {
        FormulaStep s1 = new FormulaStep() {
            public String name() { return "s1"; }
            public void apply(CalculationContext c) { c.halt("bad input"); }
        };
        FormulaStep s2 = new FormulaStep() {
            public String name() { return "s2"; }
            public void apply(CalculationContext c) { fail("must not run"); }
        };
        CalculationModule m = new CalculationModule() {
            public String name() { return "t"; }
            public List<FormulaStep> steps() { return List.of(s1, s2); }
            public int traceVersion() { return 2; }
        };
        CalculationContext ctx = new CalculationEngine().run(m, new CalculationContext());
        assertEquals(1, ctx.traceV2().size());
        TraceStep t = ctx.traceV2().get(0);
        assertEquals("s2", t.step());
        assertNull(t.outputValue());
        assertTrue(t.note().startsWith("skipped:"));
        assertTrue(ctx.trace().isEmpty());
    }

    @Test
    void traceV2_serialisesWithSpecFieldNames() throws Exception {
        CalculationContext ctx = new CalculationContext();
        ctx.step("crop_et", "f", Map.of("ET0", TraceValue.of(5.1, "mm")), List.of(), 1.0, "mm");
        JsonNode n = new ObjectMapper().valueToTree(ctx.traceV2().get(0));
        for (String k : List.of("seq", "step", "formula", "inputs", "flagsApplied", "outputValue", "unit", "note")) {
            assertTrue(n.has(k), k);
        }
    }

    @Test
    void stepCopiesInputsAndFlags_soLaterMutationCannotChangeTheTrace() {
        java.util.Map<String, com.bumi.agropastura.engine.trace.TraceValue> in = new java.util.LinkedHashMap<>();
        in.put("b", null);   // null values are allowed
        in.put("a", null);
        java.util.List<String> flags = new java.util.ArrayList<>(java.util.List.of("F1"));
        CalculationContext ctx = new CalculationContext();
        ctx.step("s", "f", in, flags, 1.0, "mm");
        in.put("c", null);
        flags.add("F2");

        var step = ctx.traceV2().get(0);
        assertEquals(java.util.List.of("b", "a"), java.util.List.copyOf(step.inputs().keySet()));
        assertEquals(java.util.List.of("F1"), step.flagsApplied());
        assertThrows(UnsupportedOperationException.class, () -> step.inputs().put("x", null));
        assertThrows(UnsupportedOperationException.class, () -> step.flagsApplied().add("x"));
    }

    @Test
    void stepTreatsNullInputsAndFlagsAsEmpty() {
        CalculationContext ctx = new CalculationContext();
        ctx.step("s", "f", null, null, 1.0, "mm");
        assertEquals(java.util.Map.of(), ctx.traceV2().get(0).inputs());
        assertEquals(java.util.List.of(), ctx.traceV2().get(0).flagsApplied());
    }
}
