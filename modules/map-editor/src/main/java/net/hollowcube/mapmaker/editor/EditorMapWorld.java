package net.hollowcube.mapmaker.editor;

import net.hollowcube.common.ServerRuntime;
import net.hollowcube.common.hud.PlayerHud;
import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.common.util.ProtocolVersions;
import net.hollowcube.datafix.DataFixer;
import net.hollowcube.ipc.map.*;
import net.hollowcube.mapmaker.ExceptionReporter;
import net.hollowcube.mapmaker.api.ApiClient;
import net.hollowcube.mapmaker.editor.command.navigation.BackCommand;
import net.hollowcube.mapmaker.editor.entity.SpawnMarkerEntity;
import net.hollowcube.mapmaker.editor.entity.editor.EntityEditor;
import net.hollowcube.mapmaker.editor.entity.editor.EntityEditorDialog;
import net.hollowcube.mapmaker.editor.gui.LeaderboardEditorView;
import net.hollowcube.mapmaker.editor.item.BuilderMenuItem;
import net.hollowcube.mapmaker.editor.item.EnterTestModeItem;
import net.hollowcube.mapmaker.editor.item.ExitTestModeItem;
import net.hollowcube.mapmaker.editor.item.SpawnPointItem;
import net.hollowcube.mapmaker.editor.parkour.TriggerEditor;
import net.hollowcube.mapmaker.editor.scripting.NatsChangeSource;
import net.hollowcube.mapmaker.editor.scripting.ReloadingScriptSession;
import net.hollowcube.mapmaker.editor.scripting.ScriptChangeSource;
import net.hollowcube.mapmaker.editor.terraform.TerraformInstanceStorageImpl;
import net.hollowcube.mapmaker.editor.vanilla.DisplayEntityEditor;
import net.hollowcube.mapmaker.editor.vanilla.PickBlock;
import net.hollowcube.mapmaker.editor.vanilla.SignEditor;
import net.hollowcube.mapmaker.map.*;
import net.hollowcube.mapmaker.map.MapServer;
import net.hollowcube.mapmaker.map.entity.interaction.InteractionEditorScreen;
import net.hollowcube.mapmaker.map.entity.interaction.InteractionEntity;
import net.hollowcube.mapmaker.map.event.MapPlayerTeleportingEvent;
import net.hollowcube.mapmaker.map.item.vanilla.DebugStickItem;
import net.hollowcube.mapmaker.map.polar.ReadWriteWorldAccess;
import net.hollowcube.mapmaker.map.wal.JetStreamWalSink;
import net.hollowcube.mapmaker.map.wal.WalBatch;
import net.hollowcube.mapmaker.map.wal.WalWriter;
import net.hollowcube.mapmaker.misc.TitleHud;
import net.hollowcube.mapmaker.panels.Button;
import net.hollowcube.mapmaker.panels.Panel;
import net.hollowcube.mapmaker.runtime.MapWorlds;
import net.hollowcube.mapmaker.runtime.parkour.ParkourMapWorld;
import net.hollowcube.mapmaker.runtime.parkour.action.Action;
import net.hollowcube.mapmaker.runtime.parkour.action.ActionTriggerData;
import net.hollowcube.mapmaker.runtime.parkour.action.gui.ActionEditorView;
import net.hollowcube.mapmaker.runtime.parkour.marker.TriggerMarkerHandler;
import net.hollowcube.terraform.buffer.EditBuffer;
import net.hollowcube.terraform.legacy.Terraform;
import net.hollowcube.terraform.legacy.TerraformImpl;
import net.hollowcube.terraform.legacy.instance.TerraformInstanceBiomes;
import net.hollowcube.terraform.legacy.schem.SchemUpgrader;
import net.hollowcube.terraform.legacy.storage.TerraformInstanceStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.*;
import net.minestom.server.item.ItemStack;
import net.minestom.server.network.NetworkBuffer;
import net.minestom.server.tag.Tag;
import net.minestom.server.tag.TagReadable;
import net.minestom.server.tag.TagWritable;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;
import net.minestom.server.utils.time.TimeUnit;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.BlockingExecutor;
import org.jetbrains.annotations.NonBlocking;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;
import static net.hollowcube.mapmaker.runtime.parkour.ParkourMapWorld.SPAWN_CHECKPOINT_EFFECTS;

public class EditorMapWorld extends AbstractMapWorld<EditorState, EditorMapWorld> {
    private static final Logger logger = LoggerFactory.getLogger(EditorMapWorld.class);

    private static final int MAP_AUTOSAVE_INTERVAL_SEC = ServerRuntime.getRuntime().isDevelopment() ? 60 : 5 * 60;
    private static final int WORLD_BORDER_WARNING_DISTANCE = 5;

    public static @Nullable EditorMapWorld forPlayer(Player player) {
        return MapWorld.forPlayer(EditorMapWorld.class, player);
    }

    private final SpawnMarkerEntity spawnEntity;

    private final ReentrantLock saveLock = new ReentrantLock();
    private volatile boolean worldLost;
    private volatile @Nullable WalWriter wal;
    private @Nullable Task autoSaveTask = null;

    private final ReentrantLock testWorldLock = new ReentrantLock();
    private @Nullable AbstractMapWorld<?, ?> testWorld;

    private final @Nullable Terraform terraform;
    private final @Nullable TerraformInstanceStorage terraformInstanceStorage;

    private final @Nullable ReloadingScriptSession scriptSession;
    private final @Nullable ScriptChangeSource scriptChangeSource;

    public EditorMapWorld(MapServer server, MapData map, @Nullable Terraform terraform) {
        super(server, map, makeMapInstance(map, 'e'), EditorState.class);

        this.spawnEntity = new SpawnMarkerEntity();
        instance().scheduleNextTick(_ -> this.spawnEntity.setInstance(instance(), MapSettings.getSpawnPoint(map().settings())));

        itemRegistry().register(BuilderMenuItem.INSTANCE);
        itemRegistry().register(DebugStickItem.INSTANCE);
        itemRegistry().register(SpawnPointItem.INSTANCE);
        itemRegistry().register(EnterTestModeItem.INSTANCE);
        itemRegistry().register(ExitTestModeItem.INSTANCE);

        itemRegistry().register(TriggerEditor.CHECKPOINT_PLATE_ITEM);
        itemRegistry().register(TriggerEditor.STATUS_PLATE_ITEM);
        itemRegistry().register(TriggerEditor.FINISH_PLATE_ITEM);

        ParkourMapWorld.registerMarkers(objectEntityHandlers());
        objectEntityHandlers().registerEditor(TriggerMarkerHandler.ID, TriggerEditor.MARKER_EDITOR);
        objectEntityHandlers().registerDefaultEditor(InteractionEntity.class, InteractionEditorScreen.MARKER_EDITOR);
        MapWorlds.configureEditor(this);

        eventNode(EditorState.Building.class)
            .addListener(PlayerTickEvent.class, this::handlePlayerTick)
            .addListener(PlayerBlockPlaceEvent.class, this::handleBlockPlace)
            .addListener(MapPlayerTeleportingEvent.class, this::handlePlayerSavedTeleport)
            .addListener(PlayerEntityInteractEvent.class, this::handleSpawnEntityInteraction)
            .addListener(PlayerPickBlockEvent.class, PickBlock::handlePickBlock)
            .addListener(PlayerBlockInteractEvent.class, EntityEditor::handleItemUse)
            .addListener(PlayerPickEntityEvent.class, EntityEditor::handlePickEntity)
            .addListener(PlayerCustomClickEvent.class, EntityEditorDialog::handleDialogSubmit)
            .addChild(SignEditor.EVENT_NODE)
            .addChild(TriggerEditor.EVENT_NODE);

        eventNode().addChild(DisplayEntityEditor.EVENT_NODE);

        // Terraform initialization
        this.terraform = terraform;
        if (terraform != null) {
            terraformInstanceStorage = new TerraformInstanceStorageImpl();
            instance().setTag(TerraformInstanceBiomes.BIOMES, biomes());
            instance().setTag(TerraformInstanceStorage.TERRAFORM_INSTANCE_STORAGE_TAG, terraformInstanceStorage);
        } else {
            terraformInstanceStorage = null;
        }

        if (MapSettings.get(map.settings(), MapSettings.HAS_SCRIPT_BUNDLE)) {
            this.scriptSession = ReloadingScriptSession.reloading(server.api().maps, map.id().toString());
            this.scriptChangeSource = new NatsChangeSource(server.jetStream(), map.id().toString(), scriptSession);
        } else {
            this.scriptSession = null;
            this.scriptChangeSource = null;
        }
    }

    public Terraform terraform() {
        return Objects.requireNonNull(terraform);
    }

    @Override
    public boolean canEdit(@Nullable Player player) {
        return player == null || getPlayerState(player) instanceof EditorState.Building;
    }

    /// Changes the map spawn point
    ///
    /// Note that the validity is not checked, you could set the spawn outside the world border if not careful.
    public void setSpawnPoint(Pos newSpawnPoint) {
        mapPatch().setSpawnPoint(MapSettings.position(newSpawnPoint));

        spawnEntity.setView(newSpawnPoint.yaw(), newSpawnPoint.pitch());
        spawnEntity.teleport(newSpawnPoint);
    }

    //region World Lifecycle

    @Override
    protected void configureInstance() {
        super.configureInstance();

        // Warning distance creates the red border when nearby the world border.
        instance().setWorldBorder(instance().getWorldBorder()
            .withWarningTime(WORLD_BORDER_WARNING_DISTANCE)
            .withWarningDistance(WORLD_BORDER_WARNING_DISTANCE));
    }

    @Override
    public void loadWorld() {
        var opened = server().api().maps.openWorld(map().id().toString(), worldId());
        if (opened instanceof OpenWorldResult.OpenElsewhere(var serverId))
            throw new IllegalStateException("map is open for editing on " + serverId);
        if (!(opened instanceof OpenWorldResult.Opened(long headSeq, long savedSeq)))
            throw new IllegalStateException("could not open the map for editing: " + opened);
        var isBehindWal = headSeq > savedSeq;

        var edits = EditBuffer.serializer(SchemUpgrader.INSTANCE, MinecraftServer.getBiomeRegistry());
        try {
            super.loadWorld();
            if (isBehindWal) recover(edits, savedSeq, headSeq);
        } catch (RuntimeException e) {
            server().api().maps.closeWorld(worldId());
            throw e;
        }

        var wal = new WalWriter(
            instance(),
            TerraformImpl.ENTITIES,
            edits,
            headSeq,
            new JetStreamWalSink(server().jetStream(), server().api().maps, mapId(), worldId()),
            FutureUtil.wrapVirtual(() -> save(true))
        );
        this.wal = wal;
        wal.start();
        if (isBehindWal) {
            try {
                // Save the missed state immediately so next open doesnt have to recover
                save(true);
            } catch (RuntimeException e) {
                // If we failed its kinda fine we will continue to try, or next load will rerun wal recovery
                logger.error("Failed to save map {} after recovering it", mapId(), e);
                ExceptionReporter.reportException(e);
            }
        }

        var scriptSession = this.scriptSession;
        if (scriptSession != null) scriptSession.bootstrap();
        var changeSource = this.scriptChangeSource;
        if (changeSource != null) changeSource.start();

        // Kick off autosave
        if (map().verification() == MapVerification.UNVERIFIED) {
            autoSaveTask = instance().scheduler().buildTask(FutureUtil.wrapVirtual(() -> save(true)))
                .delay(MAP_AUTOSAVE_INTERVAL_SEC, TimeUnit.SECOND)
                .repeat(MAP_AUTOSAVE_INTERVAL_SEC, TimeUnit.SECOND)
                .schedule();
        }
    }

    private void recover(NetworkBuffer.Type<EditBuffer> edits, long savedSeq, long headSeq) {
        var engine = Objects.requireNonNull(terraform, "terraform").applyEngine();
        setLoadProgress(0);
        try (var log = server().api().maps.getWal(mapId(), savedSeq, headSeq)) {
            logger.info("Recovering map {} from records {} to {} ({} bytes)", mapId(), savedSeq + 1, headSeq, log.length());
            var in = new DataInputStream(log.stream());
            for (long read = 0; read < log.length(); ) {
                int length = in.readInt();
                byte[] batch = in.readNBytes(length);
                if (batch.length != length) throw new EOFException("write-ahead log ended inside a batch");
                read += 4 + length;
                WalBatch.decode(NetworkBuffer.wrap(batch, 0, length), edits).apply(engine, instance(), savedSeq);
                setLoadProgress((int) (read * 100 / log.length()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        ParkourMapWorld.applyGlobalSpawnActions(this);
        setLoadProgress(-1);
    }

    @Override
    protected PlayerHud.@Nullable Module createTitleHud() {
        return TitleHud.editing(map());
    }

    @Override
    public void loadWorldTag(TagReadable tag) {
        super.loadWorldTag(tag);

        if (terraformInstanceStorage != null) terraformInstanceStorage.load(tag);

        instance().setTag(SPAWN_CHECKPOINT_EFFECTS, tag.getTag(SPAWN_CHECKPOINT_EFFECTS));
        ParkourMapWorld.applyGlobalSpawnActions(this);
    }

    @Override
    public CompletableFuture<Void> close() {
        if (autoSaveTask != null) autoSaveTask.cancel();
        autoSaveTask = null;

        if (scriptChangeSource != null) scriptChangeSource.close();
        if (scriptSession != null) scriptSession.close();

        testWorldLock.lock();
        try {
            testWorld = null;
        } finally {
            testWorldLock.unlock();
        }

        var future = new CompletableFuture<Void>();
        FutureUtil.submitVirtual(() -> {
            // Let queued terraform edits finish, so the last save doesn't catch one half-written.
            if (terraform != null) {
                terraform.closeInstance(instance())
                    .orTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                    .exceptionally(e -> {
                        logger.warn("terraform edits still applying at close of {}", map().id(), e);
                        return null;
                    })
                    .join();
            }
            save(false);
            var wal = this.wal;
            if (wal != null) wal.close();
            try {
                server().api().maps.closeWorld(worldId());
            } catch (Exception e) {
                logger.error("Failed to release map {} from world {}", map().id(), worldId(), e);
                ExceptionReporter.reportException(e);
            }

            MinecraftServer.getSchedulerManager()
                .scheduleEndOfTick(() -> {
                    try {
                        super.close();
                    } finally {
                        future.complete(null);
                    }
                });
        });
        return future;
    }

    @Blocking
    public void save(boolean isAutoSave) {
        saveLock.lock();
        try {
            if (isAutoSave) logger.info("Autosaving world {}", map().id().toString());
            if (!isAutoSave) logger.info("Manually saving world {}", map().id().toString());

            // Save the map settings
            mapPatch().save(updates -> {
                try {
                    server().api().maps.update(map().id().toString(), updates);
                    return map();
                } catch (Exception e) {
                    logger.error("Failed to save map settings for {}", map().id().toString(), e);
                    ExceptionReporter.reportException(e);
                    return null;
                }
            });

            // Save the world data (if it is unverified only)
            if (!worldLost && map().verification() != MapVerification.PENDING) {
                var wal = this.wal;
                // Before the world is read, so that it holds every record up to this sequence.
                long walSeq = wal != null ? wal.flush() : 0;
                var worldData = instance().save(new ReadWriteWorldAccess(this));
                var saved = server().api().maps.saveWorld(map().id().toString(), worldId(), walSeq, worldData);
                if (saved instanceof SaveWorldResult.NotHeld) {
                    // Nothing this world does can be saved any more. Off this thread: closing the
                    // world saves once more, which waits on the save lock held here.
                    worldLost = true;
                    if (wal != null) wal.stop();
                    logger.error("World {} no longer holds map {} for editing, closing it", worldId(), map().id());
                    FutureUtil.submitVirtual(() -> server().destroyMapWorlds(
                        map().id().toString(),
                        Component.translatable("generic.map.closed.reason",
                            Component.text("it was published or opened elsewhere"))
                    ));
                    return;
                }
            }

            for (var player : Set.copyOf(players())) {
                // The following is a sanity check which should be removed. It almost certainly
                // indicates a bug if it ever happens, so report it to posthog.
                if (!player.isOnline()) {
                    ExceptionReporter.reportException(new IllegalStateException("player is not online during save"), player);
                    // Its kinda weird to remove someone we know is offline but they are somehow still in the map so we need them gone.
                    scheduleRemovePlayer(player);
                    continue;
                }

                savePlayerState(player, getPlayerState(player), false);
            }

            if (isAutoSave) instance().sendMessage(Component.translatable("build.world.save.success"));
        } catch (Exception e) {
            ExceptionReporter.reportException(new RuntimeException("failed to save world: " + map().id().toString(), e));
            instance().sendMessage(Component.translatable("build.world.save.failure"));
        } finally {
            saveLock.unlock();
        }
    }

    @Override
    public void saveWorldTag(TagWritable tag) {
        super.saveWorldTag(tag);

        if (terraformInstanceStorage != null) terraformInstanceStorage.save(tag);
        tag.setTag(SPAWN_CHECKPOINT_EFFECTS, instance().getTag(SPAWN_CHECKPOINT_EFFECTS));
    }

    //endregion World Lifecycle

    //region Test World Lifecycle

    @NonBlocking
    public <World extends AbstractMapWorld<?, ?> & SubWorld> void testWorldOrCreate(@BlockingExecutor Consumer<World> callback) {
        FutureUtil.submitVirtual(() -> {
            AbstractMapWorld<?, ?> testWorld = this.testWorld;
            testWorldLock.lock();
            try {
                if (this.testWorld == null) {
                    this.testWorld = testWorld = createTestWorld();
                    this.testWorld.loadWorld();

                    // Run the current scripts in the test world.
                    if (scriptSession != null) {
                        scriptSession.attach(this.testWorld);
                    }
                }
            } finally {
                testWorldLock.unlock();
            }

            if (testWorld != null) callback.accept((World) testWorld);
        });
    }

    public @Nullable AbstractMapWorld<?, ?> testWorld() {
        return testWorld;
    }

    protected AbstractMapWorld<?, ?> createTestWorld() {
        return new TestParkourMapWorld(this);
    }

    //endregion

    // region Player Lifecycle

    @Override
    public @Nullable MapWorld canonicalWorld(Player player, Class<? extends MapWorld> type) {
        if (type.isAssignableFrom(ParkourMapWorld.class) && getPlayerState(player) instanceof EditorState.Testing)
            return testWorld;
        return super.canonicalWorld(player, type);
    }

    @Override
    public EditorState configurePlayer(Player player) {
        final var playerData = localPlayer(player);
        SaveState saveState;
        try {
            saveState = server().api().maps.getLatestSaveState(map().id().toString(), playerData.id().toString(),
                SaveStateType.EDITING, EditState.SERIALIZER);
        } catch (ApiClient.NotFoundError _) {
            // No save state yet, create one locally.
            // We do an upsert to save, so it will be created in the map service at that point.
            saveState = new SaveState(UUID.randomUUID().toString(),
                map().id().toString(), playerData.id().toString(), SaveStateType.EDITING,
                EditState.SERIALIZER, new EditState());
            saveState.setProtocolVersion(ProtocolVersions.getProtocolVersion(player));
        }

        if (terraform != null) {
            terraform.initPlayerSession(player, playerData.id().toString());
            terraform.initLocalSession(player, instance(), playerData.id().toString());
        }

        player.setRespawnPoint(Objects.requireNonNullElseGet(
            saveState.state(EditState.class).pos(),
            () -> MapSettings.getSpawnPoint(map().settings())
        ));

        return new EditorState.Building(saveState);
    }

    @Override
    public void removePlayer(Player player) {
        // Capture the state here beforehand to avoid a potential race condition between
        // removing the state in super.removePlayer and saving the state async with the line
        // below this one
        var playerState = getPlayerState(player);
        FutureUtil.submitVirtual(() -> savePlayerState(player, playerState, true));

        super.removePlayer(player);
    }

    @Override
    public void changePlayerState(Player player, EditorState nextState, BiPredicate<Player, EditorState> predicate) {
        super.changePlayerState(player, nextState, predicate);
        spawnEntity.updateViewableRule();
    }

    private void handlePlayerTick(PlayerTickEvent event) {
        final var player = event.getPlayer();

        var minHeight = instance().getCachedDimensionType().minY() - 20;
        if (player.getPosition().y() < minHeight)
            player.teleport(MapSettings.getSpawnPoint(map().settings()));
    }

    private void handlePlayerSavedTeleport(MapPlayerTeleportingEvent event) {
        event.player().setTag(BackCommand.LAST_LOCATION, event.player().getPosition());
    }

    @Blocking
    private void savePlayerState(Player player, @Nullable EditorState state, boolean remove) {
        try {
            var saveState = switch (state) {
                case EditorState.Building(var ss) -> {
                    // Save building state as it is now, for testing state we don't need to
                    // save because it was saved when entering test mode.
                    var buildState = ss.state(EditState.class);
                    buildState.setPos(player.getPosition());
                    buildState.setFlying(player.isFlying());
                    var inventory = new HashMap<Integer, ItemStack>();
                    for (int i = 0; i < player.getInventory().getInnerSize(); i++) {
                        var itemStack = player.getInventory().getItemStack(i);
                        if (!itemStack.isAir()) inventory.put(i, itemStack);
                    }
                    buildState.setInventory(inventory);
                    buildState.setSelectedSlot(player.getHeldSlot());
                    yield ss;
                }
                case EditorState.Testing(var ss) -> ss;
                case null -> null;
            };
            if (saveState == null) return;

            saveState.updatePlaytime();
            saveState.setProtocolVersion(ProtocolVersions.getProtocolVersion(player));

            var playerData = localPlayer(player);
            var saveStateUpdate = saveState.createUpsertRequest();
            server().api().maps.updateSaveState(map().id().toString(), playerData.id().toString(), saveState.id(), saveStateUpdate);

            logger.info("Updated data for {}", player.getUuid());
        } catch (Exception e) {
            ExceptionReporter.reportException(new RuntimeException("Failed to save player state", e), player);
        }

        try {
            // Save terraform state
            if (terraform != null) {
                terraform.saveLocalSession(player, instance(), remove);
                terraform.savePlayerSession(player, remove);
            }
        } catch (Exception e) {
            ExceptionReporter.reportException(new RuntimeException("Failed to save terraform state", e), player);
        }
    }

    // endregion

    private void handleBlockPlace(PlayerBlockPlaceEvent event) {
        // Minestom only border-checks the clicked block, so placing against the edge would write outside the map.
        if (!instance().getWorldBorder().inBounds(event.getBlockPosition()))
            event.setCancelled(true);
    }

    private void handleSpawnEntityInteraction(PlayerEntityInteractEvent event) {
        if (!(event.getTarget() instanceof SpawnMarkerEntity entity))
            return;

        final var player = event.getPlayer();
        if (map().settings().variant() != MapVariant.PARKOUR) {
            player.sendMessage(Component.translatable("map.spawn_point.not_parkour"));
            return;
        }

        // Open checkpoint settings view
        var checkpointData = getTag(SPAWN_CHECKPOINT_EFFECTS).toMutable();
        var host = Panel.open(player, new SpawnActionEditorView(checkpointData));
        host.setTag(ActionEditorView.ACTION_LOCATION, entity.getPosition());
        host.onClose(() -> {
            instance().setTag(SPAWN_CHECKPOINT_EFFECTS, checkpointData.toImmutable());
            ParkourMapWorld.applyGlobalSpawnActions(this);
            var wal = this.wal;
            if (wal != null) wal.setWorldTag(
                DataFixer.maxVersion(),
                SPAWN_CHECKPOINT_EFFECTS.getKey(),
                instance().getTag(Tag.NBT(SPAWN_CHECKPOINT_EFFECTS.getKey()))
            );
        });
    }

    @Override
    public TaskSchedule safePointTick() {
        var nextSchedule = super.safePointTick();

        var testWorld = this.testWorld;
        if (testWorld != null) testWorld.safePointTick();

        return nextSchedule;
    }

    @Override
    public void appendDebugText(TextComponent.Builder builder) {
        super.appendDebugText(builder);

        builder.appendNewline().append(Component.text("  ʜᴀѕ_ᴛᴇѕᴛ: " + (testWorld != null)));
        if (testWorld != null) {
            testWorld.appendDebugText(builder);
        }
    }

    private class SpawnActionEditorView extends ActionEditorView {
        public SpawnActionEditorView(ActionTriggerData.Mutable data) {
            super(data, Action.Type.SPAWN);

            add(7, 0, new Button("gui.spawn.customized_leaderboard.title", 2, 1)
                .background("generic2/btn/default/2_1")
                .sprite("icon2/1_1/trophy", 10, 1)
                .onLeftClick(() -> {
                    // TODO: some overarching settings page? Or just a leaderboard icon
                    host.pushView(new LeaderboardEditorView(mapPatch()));
                })
            );
        }
    }
}
