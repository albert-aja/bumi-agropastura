package com.bumi.agropastura.platform;

import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Component
public class ModuleRegistry {

    private final List<ModuleDescriptor> descriptors;

    public ModuleRegistry(List<ModuleDescriptor> descriptors) {
        this.descriptors = List.copyOf(descriptors);
        Set<String> seen = new HashSet<>();
        for (ModuleDescriptor d : this.descriptors) {
            if (!seen.add(d.key() + "@" + d.version())) {
                throw new IllegalStateException("duplicate module descriptor: " + d.key() + "@" + d.version());
            }
        }
    }

    public Optional<ModuleDescriptor> find(String key, int version) {
        return descriptors.stream().filter(d -> d.key().equals(key) && d.version() == version).findFirst();
    }

    public List<ModuleDescriptor> dependentsOf(String key) {
        return descriptors.stream().filter(d -> d.dependsOn().contains(key)).toList();
    }

    public List<ModuleDescriptor> consumersOf(String channel) {
        return descriptors.stream().filter(d -> d.consumesChannels().contains(channel)).toList();
    }

    @org.springframework.context.annotation.Configuration
    static class Modules {
        @Bean
        ModuleDescriptor waterBalanceV1() {
            return new ModuleDescriptor("water_balance", 1, "zone", List.of(), Set.of());
        }
    }
}
