package net.hollowcube.mapmaker.map.block.placement;

import net.hollowcube.mapmaker.map.entity.PhysicsTestEnv;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;
import net.minestom.server.instance.block.rule.BlockPlacementRule;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DripstonePlacementRuleTest {

    static {
        PhysicsTestEnv.init();
    }

    private final Map<Vec, Block> world = new HashMap<>();
    private final Block.Getter getter = (x, y, z, _) -> world.getOrDefault(new Vec(x, y, z), Block.AIR);

    @Test
    void icicleColumnGradesWithAnySpeleothemAndOnlyMergesItsOwnTips() {
        var icicles = new DripstonePlacementRule(Block.ICICLE);
        world.put(new Vec(0, 10, 0), Block.STONE);

        var start = place(icicles, 9, BlockFace.BOTTOM, false);
        assertEquals("down", start.getProperty("vertical_direction"));
        assertEquals("tip", start.getProperty("thickness"));
        assertEquals("true", start.getProperty("attached"));

        var next = place(icicles, 8, BlockFace.BOTTOM, false);
        assertEquals("false", next.getProperty("attached"));
        assertEquals("frustum", update(icicles, 9).getProperty("thickness"));

        // A dripstone tip under the icicles still counts as the column continuing.
        world.put(new Vec(0, 7, 0), Block.POINTED_DRIPSTONE.withProperties(Map.of("vertical_direction", "down", "thickness", "tip")));
        assertEquals("frustum", update(icicles, 8).getProperty("thickness"));
        assertEquals("base", update(icicles, 9).getProperty("thickness"));

        // Facing tips merge unless placed sneaking, and only with the same block.
        world.put(new Vec(0, 7, 0), Block.ICICLE.withProperties(Map.of("vertical_direction", "up", "thickness", "tip")));
        assertEquals("tip", place(icicles, 8, BlockFace.BOTTOM, true).getProperty("thickness"));
        assertEquals("tip", update(icicles, 8).getProperty("thickness"));
        assertEquals("tip_merge", place(icicles, 8, BlockFace.BOTTOM, false).getProperty("thickness"));
        world.put(new Vec(0, 7, 0), Block.POINTED_DRIPSTONE.withProperties(Map.of("vertical_direction", "up", "thickness", "tip")));
        assertEquals("tip", update(icicles, 8).getProperty("thickness"));
    }

    private Block place(DripstonePlacementRule rule, int y, BlockFace face, boolean sneaking) {
        var position = new Vec(0, y, 0);
        var placed = rule.blockPlace(new BlockPlacementRule.PlacementState(
            getter, rule.getBlock(), face, position, new Vec(0.5, 0.5, 0.5), null, null, sneaking));
        world.put(position, placed);
        return placed;
    }

    private Block update(DripstonePlacementRule rule, int y) {
        var position = new Vec(0, y, 0);
        var updated = rule.blockUpdate(new BlockPlacementRule.UpdateState(getter, position, world.get(position), BlockFace.TOP));
        world.put(position, updated);
        return updated;
    }
}
