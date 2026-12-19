package com.bumi.agropastura.iot;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DeviceKeysTest {

    @Test
    void keysAreUniquePrefixedAndOnlyHashStored() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String k = DeviceKeys.generate();
            assertTrue(k.startsWith("bk_"));
            assertTrue(seen.add(k));
        }
        String key = DeviceKeys.generate();
        String hash = DeviceKeys.hash(key);
        assertNotEquals(key, hash);
        assertTrue(hash.matches("[0-9a-f]{64}"));
        assertTrue(DeviceKeys.matches(key, hash));
        assertFalse(DeviceKeys.matches("bk_x", hash));
    }
}
