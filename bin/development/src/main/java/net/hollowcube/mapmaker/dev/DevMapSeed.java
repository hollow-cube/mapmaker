package net.hollowcube.mapmaker.dev;

import net.hollowcube.apiserver.db.ApiDatabase;
import net.hollowcube.apiserver.db.MapSize;
import net.hollowcube.common.util.Uuids;
import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.Wire;
import net.hollowcube.ipc.map.MapPatch;
import net.hollowcube.ipc.map.MapService;
import net.minestom.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/// Puts a map which prod would already have (the hub, a game) into the local database and world
/// store, from a world file in the repository.
final class DevMapSeed {
    private static final Logger logger = LoggerFactory.getLogger(DevMapSeed.class);

    private DevMapSeed() {}

    static UUID gameMapId(String runtime) {
        return UUID.nameUUIDFromBytes(("game:" + runtime).getBytes(StandardCharsets.UTF_8));
    }

    /// The map row is only ever inserted, so `settings` does not reach a map which already exists.
    /// `mapJson` is a [MapPatch] applied on every start, when the file exists. The world is replaced
    /// whenever the file differs from the stored head.
    static void seed(
        ApiDatabase db, MapService maps, UUID mapId, Path world, @Nullable Path mapJson,
        Consumer<MapPatch.Builder> settings
    ) {
        if (db.maps.getMap(mapId) == null) {
            db.tx(tx -> {
                tx.maps.createMap(
                    mapId, UUID.fromString(Uuids.ZERO),
                    MapSize.UNLIMITED, MinecraftServer.PROTOCOL_VERSION);
            });
            var patch = new MapPatch.Builder(Objects.requireNonNull(maps.get(mapId.toString())));
            settings.accept(patch);
            maps.update(mapId, patch.build());
            logger.info("seeded map {}", mapId);
        }

        if (mapJson != null && Files.isRegularFile(mapJson)) {
            try {
                maps.update(mapId, Wire.gson().fromJson(Files.readString(mapJson), MapPatch.class));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        if (!Files.isRegularFile(world)) {
            logger.warn("no world file for map {} at {}", mapId, world.toAbsolutePath());
            return;
        }
        try {
            var bytes = Files.readAllBytes(world);
            var head = db.worldVersions.getHead(mapId);
            var sha256 = MessageDigest.getInstance("SHA-256").digest(bytes);
            if (head != null && Arrays.equals(head.sha256(), sha256)) return;

            maps.updateWorld(mapId, System.currentTimeMillis(), Blob.of(bytes));
            logger.info("seeded world of map {} from {}", mapId, world);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
