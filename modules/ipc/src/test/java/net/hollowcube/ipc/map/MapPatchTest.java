package net.hollowcube.ipc.map;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MapPatchTest {
    @Test
    void builtPatchesAndRenderedMapsRemainStableAfterFurtherEdits() {
        var unknown = new JsonObject();
        unknown.addProperty("future_setting", 42);
        var defaults = MapData.Settings.defaults();
        var original = MapData.draft(UUID.randomUUID(), UUID.randomUUID())
            .withSettings(
                new MapData.Settings(
                    defaults.name(),
                    defaults.icon(),
                    defaults.size(),
                    defaults.variant(),
                    defaults.subvariant(),
                    defaults.spawnPoint(),
                    defaults.tags(),
                    defaults.leaderboard(),
                    unknown
                )
            );
        var builder = new MapPatch.Builder(original);
        var value = new JsonObject();
        value.addProperty("nested", 1);
        builder.setExtra("custom", value);
        builder.addTag("future_tag");
        var patch = builder.build();
        var snapshot = builder.map();
        value.addProperty("nested", 2);
        builder.setName("Later");
        builder.removeTag("future_tag");
        builder.setExtra("other", value);

        assertEquals(1, patch.extra().getAsJsonObject("custom").get("nested").getAsInt());
        assertFalse(patch.extra().has("other"));
        assertFalse(patch.extra().has("future_setting"));
        assertNull(patch.name());
        assertEquals(List.of("future_tag"), patch.tags());
        assertEquals(original.name(), snapshot.name());
        assertEquals(List.of("future_tag"), snapshot.settings().tags());
        assertEquals(42, snapshot.settings().extra().get("future_setting").getAsInt());
        assertFalse(original.settings().extra().has("custom"));
    }

    @Test
    void failedSavesRetainEditsAndASuccessfulSaveRebasesOnTheReturnedSnapshot() {
        var builder = new MapPatch.Builder(MapData.draft(UUID.randomUUID(), UUID.randomUUID()));
        builder.setName("Local name");
        builder.save(patch -> null);
        assertThrows(
            IllegalStateException.class,
            () -> builder.save(patch -> {
                throw new IllegalStateException("write failed");
            })
        );

        var server = new MapPatch.Builder(builder.map());
        server.setName("Accepted name");
        server.setProtocolVersion(774);
        builder.save(patch -> {
            assertEquals("Local name", patch.name());
            return server.map();
        });

        assertSame(server.map(), builder.map());
        assertTrue(builder.build().isEmpty());
        builder.save(patch -> fail("a successful save clears pending edits"));
        builder.setListed(false);
        assertEquals("Accepted name", builder.map().name());
        assertEquals(774, builder.map().protocolVersion());
        assertNull(builder.build().name());
        assertEquals(false, builder.build().listed());
    }

    @Test
    void editsDuringWriteRemainPendingForNextWrite() throws Exception {
        var editor = new MapPatch.Builder(MapData.draft(UUID.randomUUID(), UUID.randomUUID()));
        editor.setName("First");
        var writing = new CountDownLatch(1);
        var releaseWrite = new CountDownLatch(1);
        var editing = new CountDownLatch(1);
        var sent = new AtomicReference<String>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var write = executor.submit(
                () -> editor.save(request -> {
                    sent.set(request.name());
                    writing.countDown();
                    try {
                        assertTrue(releaseWrite.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                    return editor.map();
                })
            );
            assertTrue(writing.await(5, TimeUnit.SECONDS));
            var edit = executor.submit(() -> {
                editing.countDown();
                editor.setName("Second");
            });
            assertTrue(editing.await(5, TimeUnit.SECONDS));
            releaseWrite.countDown();
            write.get(5, TimeUnit.SECONDS);
            edit.get(5, TimeUnit.SECONDS);
        } finally {
            releaseWrite.countDown();
        }
        assertEquals("First", sent.get());
        assertEquals("Second", editor.map().name());
        editor.save(request -> {
            assertEquals("Second", request.name());
            return editor.map();
        });
    }

    @Test
    void explicitClearsAndZeroValuesDifferFromUnchangedFields() {
        var builder = new MapPatch.Builder(MapData.draft(UUID.randomUUID(), UUID.randomUUID()));
        builder.setSubVariant("speedrun");
        builder.reset(builder.map());
        assertNull(builder.build().subvariant());
        builder.setSubVariant(null);
        builder.setProtocolVersion(0);
        builder.setListed(false);
        builder.setTags(List.of());

        var patch = builder.build();
        assertEquals("none", patch.subvariant());
        assertEquals(0, patch.protocolVersion());
        assertEquals(false, patch.listed());
        assertEquals(List.of(), patch.tags());
        assertNull(builder.map().settings().subvariant());
        assertFalse(patch.isEmpty());
    }
}
