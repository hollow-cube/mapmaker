package net.hollowcube.mapmaker.event.christmas;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class ChristmasTimeTest {

    @Test
    void daysRunFromDecemberFirstUntilTheEndOfJanuaryTenth() {
        // Dec 1 starts at 17:00 UTC, once it is Dec 1 everywhere.
        assertFalse(ChristmasTime.isHubDecorated(Instant.parse("2026-11-21T16:59:59Z")));
        assertTrue(ChristmasTime.isHubDecorated(Instant.parse("2026-11-21T17:00:00Z")));

        var beforeStart = Instant.parse("2026-12-01T16:59:59Z");
        assertEquals(2026, ChristmasTime.eventYear(beforeStart));
        assertFalse(ChristmasTime.isActive(beforeStart));
        assertEquals(0, ChristmasTime.day(beforeStart));
        assertEquals(1, ChristmasTime.secondsUntilDay(beforeStart, 1));

        var firstDay = Instant.parse("2026-12-01T17:00:00Z");
        assertTrue(ChristmasTime.isActive(firstDay));
        assertEquals(1, ChristmasTime.day(firstDay));
        assertEquals(24 * 60 * 60, ChristmasTime.secondsUntilDay(firstDay, 2));

        var january = Instant.parse("2027-01-02T17:00:00Z");
        assertEquals(2026, ChristmasTime.eventYear(january));
        assertEquals(33, ChristmasTime.day(january));
        assertTrue(ChristmasTime.secondsUntilDay(january, 25) < 0);

        // Ends at midnight on Jan 11 in EST.
        assertTrue(ChristmasTime.isActive(Instant.parse("2027-01-11T04:59:59Z")));
        var ended = Instant.parse("2027-01-11T05:00:00Z");
        assertFalse(ChristmasTime.isActive(ended));
        assertFalse(ChristmasTime.isHubDecorated(ended));
        assertEquals(0, ChristmasTime.day(ended));
    }
}
