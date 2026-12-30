package net.hollowcube.leapfrog;

import com.github.luben.zstd.Zstd;
import net.hollowcube.ipc.obstacle.ObstacleData;
import net.hollowcube.ipc.player.PlayerStub;
import net.hollowcube.terraform.buffer.EditBuffer;
import net.hollowcube.terraform.legacy.schem.SchemUpgrader;
import net.minestom.server.MinecraftServer;
import net.minestom.server.network.NetworkBuffer;

import java.io.IOException;

/// An obstacle, running from 0,0,0 towards +x.
///
/// @param endX the first block of the end platform
/// @param endY the height the player stands at on the end platform
public record Obstacle(
    int id,
    PlayerStub owner,
    String name,
    EditBuffer blocks,
    int endX,
    int endY
) {
    private static final int MAX_BLOCKS_BYTES = 16 << 20;

    public static final int WIDTH = 25;
    public static final int START_Y = 16;

    public static Obstacle of(ObstacleData data) throws IOException {
        return new Obstacle(
            data.id(),
            data.owner(),
            data.name(),
            decode(data.blocks().readAllBytes()),
            data.endX(),
            data.endY()
        );
    }

    public static byte[] encode(EditBuffer blocks) {
        return Zstd.compress(NetworkBuffer.makeArray(blocksType(), blocks));
    }

    private static EditBuffer decode(byte[] compressed) {
        long size = Zstd.getFrameContentSize(compressed);
        if (size <= 0 || size > MAX_BLOCKS_BYTES)
            throw new IllegalArgumentException("invalid obstacle size: " + size);
        var bytes = Zstd.decompress(compressed, (int) size);
        return NetworkBuffer.wrap(bytes, 0, bytes.length).read(blocksType());
    }

    private static NetworkBuffer.Type<EditBuffer> blocksType() {
        return EditBuffer.serializer(SchemUpgrader.INSTANCE, MinecraftServer.getBiomeRegistry());
    }
}
