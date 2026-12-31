package net.hollowcube.leapfrog;

import net.hollowcube.mapmaker.map.block.handler.BlockHandlers;
import net.hollowcube.mapmaker.map.instance.ChunkExt;
import net.hollowcube.terraform.apply.ApplyEngine;
import net.hollowcube.terraform.apply.UnloadedChunkPolicy;
import net.hollowcube.terraform.buffer.EditBuffer;
import net.hollowcube.terraform.clipboard.Clipboard;
import net.hollowcube.terraform.entity.EntityAccessor;
import net.hollowcube.terraform.legacy.entity.TerraformEntityAccessor;
import net.minestom.server.coordinate.Area;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;

import java.util.List;

/// Terraform apply engine helpers
public final class ObstaclePlacer {
    private static final EntityAccessor ENTITIES = new TerraformEntityAccessor();
    private static final ApplyEngine APPLY = ApplyEngine.builder()
        .blockHandlers(BlockHandlers.byBlock())
        .heightmap(
            chunk -> chunk instanceof ChunkExt ext ? ext.heightmaps().asTerraformViews() : List.of()
        )
        .entities(ENTITIES)
        .build();

    public static void place(Instance instance, BlockVec origin, EditBuffer blocks) {
        var placed = new Clipboard(blocks, BlockVec.ZERO).pasteBuffer(origin, true, ENTITIES);
        APPLY.apply(instance, placed, UnloadedChunkPolicy.LOAD, false);
    }

    public static void fill(Instance instance, Area.Cuboid box, Block block) {
        var blocks = EditBuffer.builder().fill(box, block.stateId()).build();
        APPLY.apply(instance, blocks, UnloadedChunkPolicy.LOAD, false);
    }

    /// Removes the blocks and entities in the box.
    public static void clear(Instance instance, Area.Cuboid box) {
        fill(instance, box, Block.AIR);
        for (var entity : ENTITIES.entitiesIn(instance, box))
            ENTITIES.remove(instance, entity.id());
    }

    /// TODO: Replace these with nicer schematics pasted later.
    public static EditBuffer platform(int minX, int y, int length, int width, Block block) {
        var blocks = EditBuffer.builder();
        int minZ = (Obstacle.WIDTH - width) / 2;
        for (int x = minX; x < minX + length; x++) {
            for (int z = minZ; z < minZ + width; z++) blocks.setBlockState(x, y - 1, z, block);
        }
        return blocks.build();
    }
}
