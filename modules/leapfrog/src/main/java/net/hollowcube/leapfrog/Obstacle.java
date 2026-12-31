package net.hollowcube.leapfrog;

import com.github.luben.zstd.Zstd;
import com.github.luben.zstd.ZstdInputStream;
import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.obstacle.ObstacleData;
import net.hollowcube.ipc.obstacle.ObstacleInfo;
import net.hollowcube.ipc.player.PlayerStub;
import net.hollowcube.terraform.buffer.EditBuffer;
import net.hollowcube.terraform.legacy.schem.SchemUpgrader;
import net.minestom.server.MinecraftServer;
import net.minestom.server.network.NetworkBuffer;
import net.minestom.server.potion.Potion;
import net.minestom.server.potion.PotionEffect;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
    public static final int HEIGHT = 40;
    public static final int START_Y = 16;

    public static final int MAX_LENGTH = 54;
    public static final int MAX_END_OFFSET = 5;

    public static final Potion DOLPHINS_GRACE = new Potion(
        PotionEffect.DOLPHINS_GRACE,
        0,
        Potion.INFINITE_DURATION,
        Potion.ICON_FLAG
    );

    // Changing either of these changes the short id of every existing obstacle
    private static final String SHORT_ID_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int[] SHORT_ID_KEYS = {0x2F1B, 0x71C3, 0x5A9D, 0x13E7};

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

    /// Reads the obstacles from the blocks returned for them, which must be in the same order.
    public static List<Obstacle> readAll(List<ObstacleInfo> infos, Blob blocks) throws IOException {
        byte[] bytes;
        try (var in = new ZstdInputStream(blocks.stream())) {
            bytes = in.readNBytes(MAX_BLOCKS_BYTES * infos.size());
        }

        var buffer = NetworkBuffer.wrap(bytes, 0, bytes.length);
        var type = blocksType();
        var obstacles = new ArrayList<Obstacle>();
        for (var info : infos) {
            obstacles.add(
                new Obstacle(
                    info.id(),
                    info.owner(),
                    info.name(),
                    buffer.read(type),
                    info.endX(),
                    info.endY()
                )
            );
        }
        return obstacles;
    }

    public static String toShortId(int id) {
        int left = id >> 10, right = id & 1023;
        for (int key : SHORT_ID_KEYS) {
            int next = left ^ mix(right, key);
            left = right;
            right = next;
        }

        int bits = left << 10 | right;
        var out = new char[4];
        for (int i = 3; i >= 0; i--, bits >>= 5) {
            out[i] = SHORT_ID_ALPHABET.charAt(bits & 31);
        }
        return new String(out);
    }

    public static int fromShortId(String shortId) {
        if (shortId.length() != 4) return -1;

        int bits = 0;
        for (char c : shortId.toUpperCase(Locale.ROOT).toCharArray()) {
            // The alphabet leaves these out because they are easily misread
            int digit = SHORT_ID_ALPHABET.indexOf(switch (c) {
                case 'O' -> '0';
                case 'I', 'L' -> '1';
                default -> c;
            });
            if (digit == -1) return -1;
            bits = bits << 5 | digit;
        }

        int left = bits >> 10, right = bits & 1023;
        for (int i = SHORT_ID_KEYS.length - 1; i >= 0; i--) {
            int previous = right ^ mix(left, SHORT_ID_KEYS[i]);
            right = left;
            left = previous;
        }
        return left << 10 | right;
    }

    private static int mix(int half, int key) {
        return ((half + key) * 0x9E3779B1) >>> 22;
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
