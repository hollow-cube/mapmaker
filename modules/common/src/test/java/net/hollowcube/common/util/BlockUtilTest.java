package net.hollowcube.common.util;

import net.minestom.server.instance.block.Block;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockUtilTest {

    @Test
    void suffocatingBlocks() {
        assertTrue(BlockUtil.isSuffocating(Block.STONE));
        assertTrue(BlockUtil.isSuffocating(Block.BARRIER));
        assertTrue(BlockUtil.isSuffocating(Block.SOUL_SAND));
        assertFalse(BlockUtil.isSuffocating(Block.GLASS));
        assertFalse(BlockUtil.isSuffocating(Block.OAK_LEAVES));
        assertFalse(BlockUtil.isSuffocating(Block.OAK_SLAB));
        assertFalse(BlockUtil.isSuffocating(Block.AIR));
    }
}
