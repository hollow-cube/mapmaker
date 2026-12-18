package net.hollowcube.mapmaker.map.util.spatial;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoundingBoxTest {

    private static final BoundingBox BOX = new BoundingBox(0, 0, 0, 10, 10, 10);

    @Test
    void containsIsInclusiveOfEdges() {
        assertTrue(BOX.contains(5, 5, 5));
        assertTrue(BOX.contains(10, 5, 5));
        assertTrue(BOX.contains(5, 0, 5));
        assertTrue(BOX.contains(5, 5, 10));
        assertTrue(BOX.contains(0, 0, 0));
        assertFalse(BOX.contains(-1, 5, 5));
        assertFalse(BOX.contains(5, 11, 5));
        assertFalse(BOX.contains(5, 5, -1));

        assertTrue(BOX.contains(new BoundingBox(1, 1, 1, 9, 9, 9)));
        assertFalse(BOX.contains(new BoundingBox(-1, -1, -1, 5, 5, 5)));
        assertFalse(BOX.contains(new BoundingBox(5, 5, 5, 15, 15, 15)));
    }

    @Test
    void intersectsIsInclusiveOfTouchingEdges() {
        assertTrue(BOX.intersects(BOX));
        assertTrue(BOX.intersects(new BoundingBox(5, 5, 5, 15, 15, 15)));
        assertTrue(BOX.intersects(new BoundingBox(10, 0, 0, 20, 10, 10)));
        assertFalse(BOX.intersects(new BoundingBox(11, 11, 11, 15, 15, 15)));
    }
}
