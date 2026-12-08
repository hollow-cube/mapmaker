package net.hollowcube.terraform.legacy.instance;

import net.hollowcube.terraform.apply.ChangeTracker;
import net.hollowcube.terraform.legacy.util.ProtocolUtil;
import net.minestom.server.MinecraftServer;
import net.minestom.server.instance.Chunk;
import net.minestom.server.instance.LegacyChunkHack;
import net.minestom.server.instance.Section;
import net.minestom.server.instance.palette.Palette;
import net.minestom.server.network.packet.server.play.ChunkBiomesPacket;
import net.minestom.server.registry.RegistryKey;
import net.minestom.server.world.biome.Biome;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

import static net.minestom.server.coordinate.CoordConversion.globalToSectionRelative;

public final class TerraformBiomeChunk {

    private TerraformBiomeChunk() {
    }

    public static @Nullable RegistryKey<Biome> getBiome(
            @NotNull Chunk chunk,
            int x, int y, int z
    ) {
        var biomes = TerraformInstanceBiomes.forInstance(chunk.getInstance());
        if (biomes != null) {
            var section = chunk.getSectionAt(y);
            var palette = section.biomePalette();
            var index = palette.get(globalToSectionRelative(x),
                    globalToSectionRelative(y),
                    globalToSectionRelative(z));
            return Objects.requireNonNull(biomes.getKey(index), "no such biome for index: " + index);
        }
        return null;
    }

    public static boolean setBiome(
            @NotNull Chunk chunk,
            int x, int y, int z,
            @NotNull RegistryKey<Biome> biome
    ) {
        return setBiome(chunk, x, y, z, biome, 1);
    }

    /// Sets the biome of the whole 4x4x4 cell containing the given block.
    public static boolean setBiomeCell(
            @NotNull Chunk chunk,
            int x, int y, int z,
            @NotNull RegistryKey<Biome> biome
    ) {
        return setBiome(chunk, x & ~3, y & ~3, z & ~3, biome, 4);
    }

    private static boolean setBiome(
            @NotNull Chunk chunk,
            int x, int y, int z,
            @NotNull RegistryKey<Biome> biome,
            int size
    ) {
        assert Thread.holdsLock(chunk) : "Chunk must be locked before access";
        LegacyChunkHack.invalidateChunk(chunk);

        var biomes = TerraformInstanceBiomes.forInstance(chunk.getInstance());
        if (biomes != null) {
            var section = chunk.getSectionAt(y);
            var palette = section.biomePalette();
            var index = biomes.getId(biome);

            if (index != -1) {
                int localX = globalToSectionRelative(x), localY = globalToSectionRelative(y), localZ = globalToSectionRelative(z);
                for (int dy = 0; dy < size; dy++) {
                    for (int dz = 0; dz < size; dz++) {
                        for (int dx = 0; dx < size; dx++) palette.set(localX + dx, localY + dy, localZ + dz, index);
                    }
                }
                var tracker = ChangeTracker.of(chunk.getInstance());
                if (tracker != null) tracker.markBiome(
                        chunk.getChunkX() << 4 | globalToSectionRelative(x), y,
                        chunk.getChunkZ() << 4 | globalToSectionRelative(z));
                return true;
            }
        }
        return false;
    }

    public static void fillBiome(
            @NotNull Chunk chunk,
            @NotNull RegistryKey<Biome> biome
    ) {
        assert Thread.holdsLock(chunk) : "Chunk must be locked before access";
        LegacyChunkHack.invalidateChunk(chunk);

        var biomes = TerraformInstanceBiomes.forInstance(chunk.getInstance());
        int id = biomes != null ? biomes.getId(biome) : -1;
        if (id == -1) throw new IllegalStateException("Biome has not been registered: " + biome.key());

        for (Section section : chunk.getSections()) {
            section.biomePalette().fill(id);
        }
        markAllBiomes(chunk);
    }

    public static void fillBiome(
            @NotNull Chunk chunk,
            @NotNull RegistryKey<Biome> biome,
            @NotNull BiomePredicate predicate
    ) {
        assert Thread.holdsLock(chunk) : "Chunk must be locked before access";
        LegacyChunkHack.invalidateChunk(chunk);

        var biomes = TerraformInstanceBiomes.forInstance(chunk.getInstance());
        int id = biomes != null ? biomes.getId(biome) : -1;
        if (id == -1) throw new IllegalStateException("Biome has not been registered: " + biome.key());

        int xOffset = chunk.getChunkX() * 16;
        int yOffset = chunk.getMinSection();
        int zOffset = chunk.getChunkZ() * 16;

        int i = 0;
        for (Section section : chunk.getSections()) {
            final int index = i;
            section.biomePalette().replaceAll((x, y, z, old) -> {
                var oldBiome = biomes.getKey(old);
                return predicate.test(x + xOffset, y + (index + yOffset) * 16, z + zOffset, oldBiome) ? id : old;
            });
            i++;
        }
        markAllBiomes(chunk);
    }

    private static void markAllBiomes(@NotNull Chunk chunk) {
        var tracker = ChangeTracker.of(chunk.getInstance());
        if (tracker == null) return;
        int baseX = chunk.getChunkX() << 4, baseZ = chunk.getChunkZ() << 4;
        for (int y = chunk.getMinSection() << 4; y < chunk.getMaxSection() << 4; y += 4) {
            for (int z = 0; z < 16; z += 4) {
                for (int x = 0; x < 16; x += 4) tracker.markBiome(baseX + x, y, baseZ + z);
            }
        }
    }

    public static void sendBiomeUpdates(@NotNull TerraformInstanceBiomes biomes, @NotNull List<Chunk> chunks) {
        List<ChunkBiomesPacket.ChunkBiomeData> data = new ArrayList<>();
        var serializer = Palette.biomeSerializer(MinecraftServer.getBiomeRegistry().size() + biomes.size());
        for (Chunk chunk : chunks) {
            data.add(new ChunkBiomesPacket.ChunkBiomeData(
                    chunk.getChunkX(), chunk.getChunkZ(),
                    ProtocolUtil.makeArray(1024, buffer -> {
                        for (Section section : chunk.getSections()) {
                            buffer.write(serializer, section.biomePalette());
                        }
                    })
            ));
        }

        var packet = new ChunkBiomesPacket(data);

        Set<UUID> hasSent = new HashSet<>();

        for (Chunk chunk : chunks) {
            for (var viewer : chunk.getViewers()) {
                if (!hasSent.add(viewer.getUuid())) continue;
                viewer.sendPacket(packet);
            }
        }
    }

    @FunctionalInterface
    public interface BiomePredicate {
        boolean test(int x, int y, int z, @Nullable RegistryKey<Biome> old);
    }
}
