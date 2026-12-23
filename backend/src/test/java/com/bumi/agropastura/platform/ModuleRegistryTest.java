package com.bumi.agropastura.platform;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ModuleRegistryTest {

    @Test
    void dependentsAndConsumers_areLookedUpByKey() {
        ModuleDescriptor a = new ModuleDescriptor("a", 1, "zone", List.of(), Set.of());
        ModuleDescriptor b = new ModuleDescriptor("b", 1, "zone", List.of("a"), Set.of());
        ModuleDescriptor c = new ModuleDescriptor("c", 1, "device", List.of(), Set.of("soil_moisture_mm"));
        ModuleRegistry reg = new ModuleRegistry(List.of(a, b, c));

        assertEquals(List.of(b), reg.dependentsOf("a"));
        assertEquals(List.of(c), reg.consumersOf("soil_moisture_mm"));
        assertTrue(reg.find("a", 1).isPresent());
        assertTrue(reg.find("a", 2).isEmpty());
    }

    @Test
    void duplicateKeyAndVersion_isRejected_butOtherVersionsAreNot() {
        ModuleDescriptor v1 = new ModuleDescriptor("a", 1, "zone", List.of(), Set.of());
        ModuleDescriptor v2 = new ModuleDescriptor("a", 2, "zone", List.of(), Set.of());
        assertDoesNotThrow(() -> new ModuleRegistry(List.of(v1, v2)));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new ModuleRegistry(List.of(v1, v2, v1)));
        assertTrue(e.getMessage().contains("a@1"), e.getMessage());
    }
}
