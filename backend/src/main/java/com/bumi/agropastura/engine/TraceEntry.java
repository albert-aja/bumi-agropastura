package com.bumi.agropastura.engine;

import java.util.Map;

/** One audited formula step: what went in, what came out. Serialised into snapshot.trace (jsonb). */
public record TraceEntry(int seq, String step, String formula, Map<String, Object> inputs,
                         Map<String, Object> outputs, String note) {
}
