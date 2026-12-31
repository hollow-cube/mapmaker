package net.hollowcube.leapfrog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ObstacleTest {

    @Test
    void shortId_isStableAndReversible() {
        assertEquals("4QJW", Obstacle.toShortId(1));
        assertEquals("7BWD", Obstacle.toShortId(2));

        for (int id = 0; id < 1 << 20; id += 997)
            assertEquals(id, Obstacle.fromShortId(Obstacle.toShortId(id)));

        assertEquals(10, Obstacle.fromShortId("ojr4"));
        assertEquals(-1, Obstacle.fromShortId("4QJU"));
        assertEquals(-1, Obstacle.fromShortId("4QJ"));
    }
}
