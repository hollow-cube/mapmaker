package net.hollowcube.terraform.legacy.mask;

import net.hollowcube.terraform.legacy.action.edit.MockWorldView;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.instance.block.Block;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class TestOffsetMask {

    @Test
    public void testOffsetMaskOverlay() {
        var world = MockWorldView.builder()
                .set(0, 0, 0, Block.STONE)
                .build();
        var mask = OffsetMask.overlay(new BlockMask(Block.STONE.id()));

        assertTrue(mask.test(world, new Vec(0, 1, 0), Block.AIR));
    }

}
