package net.hollowcube.anticheat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProtocolTest {

    @Test
    void testSupportedVersions() {
        assertTrue(Protocol.isSupported(Protocol.PVN_776));
        assertTrue(Protocol.isSupported(Protocol.PVN_777));
        assertTrue(Protocol.isSupported(Protocol.PVN_778));
        assertFalse(Protocol.isSupported(775));
        assertFalse(Protocol.isSupported(779));
        assertEquals(Protocol.V777, Protocol.of(777));
        assertThrows(IllegalArgumentException.class, () -> Protocol.of(775));
    }
}
