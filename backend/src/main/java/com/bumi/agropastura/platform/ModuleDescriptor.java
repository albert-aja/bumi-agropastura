package com.bumi.agropastura.platform;

import java.util.List;
import java.util.Set;

/** Static description of a formula module version: what it runs on, what it depends on, which channels it consumes. */
public record ModuleDescriptor(String key, int version, String subjectType, List<String> dependsOn,
                               Set<String> consumesChannels) {
}
