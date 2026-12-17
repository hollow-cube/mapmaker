package net.hollowcube.mapmaker.map.block.ghost;

import it.unimi.dsi.fastutil.longs.Long2ObjectArrayMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.hollowcube.mapmaker.map.util.PositionUtil;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Chunk;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.network.packet.server.play.BlockChangePacket;
import net.minestom.server.tag.Tag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnknownNullability;

import java.util.HashMap;
import java.util.Map;

/**
 * <p>Handles per-player block states. Can be reset at will (eg on reset of a map). One manager exists per
 * player (and is created on demand).</p>
 *
 * <p>Note: block handlers and NBT are not necessarily preserved, so this should not be used where those are relevant.</p>
 *
 * <p>{@link GhostBlockHolder} is NOT thread-safe. It should be accessed from the player thread only.</p>
 */
public class GhostBlockHolder implements Block.Getter, Block.Setter {
    private static final Tag<GhostBlockHolder> TAG = Tag.Transient("ghost_block_manager");

    public static @Nullable GhostBlockHolder forPlayerOptional(@NotNull Player player) {
        var existing = player.getTag(TAG);
        if (existing != null) {
            // A disconnected player has no instance by the time the world removes them and saves their state.
            var instance = player.getInstance();
            if (instance == null || existing.instance.equals(instance)) {
                return existing;
            }

            // Sanity check but it was old, so remove it.
            existing.clear();
            player.removeTag(TAG);
        }
        return null;
    }

    public static @NotNull GhostBlockHolder forPlayer(@NotNull Player player) {
        var existing = forPlayerOptional(player);
        if (existing != null) return existing;

        var manager = new GhostBlockHolder(player);
        player.setTag(TAG, manager);
        return manager;
    }

    public static void clear(@NotNull Player player, boolean delete) {
        var manager = forPlayerOptional(player);
        if (manager != null) manager.clear();
        if (delete) player.removeTag(TAG);
    }

    private final Player player;
    private final Instance instance;

    private Long2ObjectMap<Block> blocks = new Long2ObjectArrayMap<>();

    private GhostBlockHolder(@NotNull Player player) {
        this.player = player;
        this.instance = player.getInstance();
    }

    /**
     * Returns the overridden block at the given position, or the block from the instance
     * if there is no override.
     *
     * @param x       the x coordinate
     * @param y       the y coordinate
     * @param z       the z coordinate
     * @param ignored always unused, see class javadoc
     * @return the block at the position (from instance if not overridden)
     */
    @Override
    public @UnknownNullability Block getBlock(int x, int y, int z, @NotNull Block.Getter.Condition ignored) {
        final Block overridden = blocks.get(PositionUtil.packPosition(x, y, z));
        return overridden != null ? overridden : instance.getBlock(x, y, z, Block.Getter.Condition.TYPE);
    }

    @Override
    public void setBlock(int x, int y, int z, @Nullable Block block) {
        setBlock(new Vec(x, y, z), block);
    }

    @Override
    public void setBlock(@NotNull Point blockPosition, @Nullable Block block) {
        if (block != null) {
            blocks.put(PositionUtil.packPosition(blockPosition), block);
            player.sendPacket(new BlockChangePacket(blockPosition, block));
        } else {
            blocks.remove(PositionUtil.packPosition(blockPosition));
            player.sendPacket(new BlockChangePacket(blockPosition, instance.getBlock(blockPosition, Condition.TYPE)));
        }
    }

    public void resendChunk(@NotNull Chunk chunk) {
        for (var entry : this.blocks.long2ObjectEntrySet()) {
            var blockPosition = PositionUtil.unpackPosition(entry.getLongKey());
            if (blockPosition.chunkX() != chunk.getChunkX() || blockPosition.chunkZ() != chunk.getChunkZ())
                continue;

            player.sendPacket(new BlockChangePacket(blockPosition, entry.getValue()));
        }
    }

    public void clear() {
        var oldBlocks = this.blocks;
        this.blocks = new Long2ObjectArrayMap<>();

        for (var entry : oldBlocks.long2ObjectEntrySet()) {
            var blockPosition = PositionUtil.unpackPosition(entry.getLongKey());
            if (!instance.isChunkLoaded(blockPosition)) continue;

            var instanceBlock = instance.getBlock(blockPosition, Condition.TYPE);
            player.sendPacket(new BlockChangePacket(blockPosition, instanceBlock));
        }
    }

    public @NotNull Map<Long, Block> save() {
        var map = new HashMap<Long, Block>(blocks.size());
        for (var entry : blocks.long2ObjectEntrySet()) {
            map.put(entry.getLongKey(), entry.getValue());
        }
        return map;
    }

    public void load(@NotNull Map<Long, Block> blocks) {
        clear();
        for (var entry : blocks.entrySet()) {
            var blockPosition = PositionUtil.unpackPosition(entry.getKey());
            setBlock(blockPosition, entry.getValue());
        }
    }

}
