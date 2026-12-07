package dev.aegisbans.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OfflineUuidSupportTest {

    @Test
    void knownVanillaOfflineVectors() {
        // Published Minecraft offline-mode UUIDs; matching vanilla byte layout + case-sensitive name.
        assertEquals("5627dd98-e6be-3c21-b8a8-e92344183641",
                OfflineUuidSupport.derive("Steve").toString());
        assertEquals("b50ad385-829d-3141-a216-7e7d7539ba7f",
                OfflineUuidSupport.derive("Notch").toString());
    }

    @Test
    void caseSensitiveNames() {
        assertNotEquals(OfflineUuidSupport.derive("Steve"), OfflineUuidSupport.derive("steve"));
    }

    @Test
    void parseUuid() {
        assertTrue(OfflineUuidSupport.parseUuid("5627dd98-e6be-3c21-b8a8-e92344183641").isPresent());
        assertTrue(OfflineUuidSupport.parseUuid("nope").isEmpty());
    }
}
