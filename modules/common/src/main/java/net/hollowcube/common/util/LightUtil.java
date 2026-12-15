package net.hollowcube.common.util;

import net.minestom.server.coordinate.Point;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.LightingChunk;
import org.jetbrains.annotations.Nullable;

public final class LightUtil {
    private LightUtil() {}

    public record Levels(int block, int sky) {
    }

    /// The light the server has computed at `point`, or null where it doesn't compute light.
    public static @Nullable Levels at(Instance instance, Point point) {
        if (!(instance.getChunkAt(point) instanceof LightingChunk chunk)) return null;
        var section = chunk.getSectionAt(point.blockY());
        int x = point.blockX() & 15, y = point.blockY() & 15, z = point.blockZ() & 15;
        return new Levels(section.blockLight().getLevel(x, y, z), section.skyLight().getLevel(x, y, z));
    }
}
