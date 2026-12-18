package net.hollowcube.terraform.legacy.selection.region;

import net.minestom.server.coordinate.Vec;
import org.junit.jupiter.api.Test;

import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

class TestCuboidRegion {

    @Test
    public void testVolume() {
        Vec pos1 = new Vec(1, 1, 1);
        var region = new CuboidRegion(pos1, pos1);
        assertEquals(pos1, region.min());
        assertEquals(pos1, region.max());
        assertEquals(0, region.volume());

        Vec pos2 = new Vec(2, 2, 2);
        region = new CuboidRegion(pos1, pos2);
        assertEquals(pos1, region.min());
        assertEquals(pos2, region.max());
        assertEquals(1, region.volume());

        region = new CuboidRegion(pos1, new Vec(4, 4, 4));
        assertEquals(27, region.volume());
    }

    @Test
    public void testMinMaxReorder() {
        Vec pos1 = new Vec(1, 5, 32), pos2 = new Vec(-1, 51, 1);
        var region = new CuboidRegion(pos1, pos2);

        assertEquals(new Vec(-1, 5, 1), region.min());
        assertEquals(new Vec(1, 51, 32), region.max());
    }

    @Test
    public void testIterator() {
        Vec pos1 = new Vec(1, 1, 1);
        var empty = new CuboidRegion(pos1, pos1).iterator();
        assertFalse(empty.hasNext());
        assertThrows(NoSuchElementException.class, empty::next);

        var iter = new CuboidRegion(pos1, new Vec(3, 3, 3)).iterator();
        assertEquals(new Vec(1, 1, 1), iter.next());
        assertEquals(new Vec(2, 1, 1), iter.next());
        assertEquals(new Vec(1, 2, 1), iter.next());
        assertEquals(new Vec(2, 2, 1), iter.next());
        assertEquals(new Vec(1, 1, 2), iter.next());
        assertEquals(new Vec(2, 1, 2), iter.next());
        assertEquals(new Vec(1, 2, 2), iter.next());
        assertEquals(new Vec(2, 2, 2), iter.next());
        assertThrows(NoSuchElementException.class, iter::next);
    }
}
