package com.bumi.agropastura.setup;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SetupCodesTest {

    @Test
    void generate_matchesFormatAndIsUnique() {
        String first = SetupCodes.generate();
        String second = SetupCodes.generate();
        assertTrue(first.matches("[2-9A-HJKMNP-Z]{4}(-[2-9A-HJKMNP-Z]{4}){2}"), "bad format: " + first);
        assertTrue(second.matches("[2-9A-HJKMNP-Z]{4}(-[2-9A-HJKMNP-Z]{4}){2}"), "bad format: " + second);
        assertNotEquals(first, second);
    }

    @Test
    void hash_ignoresCaseSpacesAndDashes() {
        assertEquals(SetupCodes.hash("K7QF-2MXR-9TBD"), SetupCodes.hash(" k7qf 2mxr9tbd "));
    }
}
