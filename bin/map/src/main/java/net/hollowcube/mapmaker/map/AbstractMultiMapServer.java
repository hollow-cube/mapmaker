package net.hollowcube.mapmaker.map;

import io.nats.client.Message;
import io.nats.client.api.AckPolicy;
import io.nats.client.api.ConsumerConfiguration;
import io.nats.client.api.DeliverPolicy;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.Tracer;
import net.hollowcube.common.dialogs.DialogBuilder;
import net.hollowcube.common.dialogs.DialogButtons;
import net.hollowcube.common.util.font.FontSpacing;
import net.hollowcube.common.util.FontUtil;
import net.hollowcube.common.hud.HudText;
import net.hollowcube.common.hud.BackgroundSpriteSet;
import net.hollowcube.common.hud.HudAnchor;
import net.hollowcube.common.ServerRuntime;
import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.common.util.ProtocolVersions;
import net.hollowcube.common.util.RuntimeGson;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.mapmaker.ExceptionReporter;
import net.hollowcube.mapmaker.MapCommands;
import net.hollowcube.mapmaker.api.maps.MapWorldMessage;
import net.hollowcube.mapmaker.config.ConfigLoaderV3;
import net.hollowcube.mapmaker.config.VelocityConfig;
import net.hollowcube.mapmaker.editor.EditorMapWorld;
import net.hollowcube.mapmaker.event.PlayerInstanceLeaveEvent;
import net.hollowcube.mapmaker.map.command.DebugCommand;
import net.hollowcube.mapmaker.map.runtime.AbstractMapServer;
import net.hollowcube.mapmaker.misc.ResourcePackManager;
import net.hollowcube.mapmaker.runtime.MapWorlds;
import net.hollowcube.mapmaker.session.Presence;
import net.hollowcube.mapmaker.util.AbstractHttpService;
import net.hollowcube.mapmaker.util.ComponentUtil;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.network.packet.server.common.ClearDialogPacket;
import net.minestom.server.network.packet.server.common.ShowDialogPacket;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.player.PlayerConfigCustomClickEvent;
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent;
import net.minestom.server.event.player.PlayerDisconnectEvent;
import net.minestom.server.event.player.PlayerSpawnEvent;
import net.minestom.server.timer.ExecutionType;
import net.minestom.server.timer.TaskSchedule;
import net.minestom.server.utils.validate.Check;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;

public abstract class AbstractMultiMapServer extends AbstractMapServer {
    private static final Logger logger = LoggerFactory.getLogger(AbstractMultiMapServer.class);
    private static final long LOAD_PROGRESS_INTERVAL_MS = 250;
    private static final BackgroundSpriteSet LOAD_PROGRESS_BAR = new BackgroundSpriteSet("hud/progress");
    private static final String LOAD_PROGRESS_LABEL = "Restoring unsaved changes...";
    // Offsets from the middle of the screen of a title line, which is drawn 9 pixels below where the shader
    // expects its text. The bar is 5 pixels down its line, so these put its top 10 below the label's bottom.
    private static final int LOAD_PROGRESS_LABEL_Y = -19;
    private static final int LOAD_PROGRESS_BAR_Y = -6;
    private static final int LOAD_PROGRESS_BAR_WIDTH = 180;
    private static final TextColor LOAD_PROGRESS_COLOR = TextColor.color(56, 140, 249);
    private static final Key RETURN_TO_HUB = Key.key("hollowcube", "return_to_hub");
    private static final long WORLD_CLOSE_TIMEOUT_SEC = 15;

    private record MapKey(String mapId, boolean editing) {
    }

    private final ReentrantLock worldLock = new ReentrantLock();
    private final Map<MapKey, Future<AbstractMapWorld<?, ?>>> worlds = new HashMap<>();
    // Players which have selected a world during configuration, but have not reached PlayerSpawnEvent yet.
    // These players are not visible through either Instance#getPlayers or MapWorld#players, so world teardown
    // must account for them separately.
    private final PendingPlayerTracker<AbstractMapWorld<?, ?>, Player> pendingPlayers = new PendingPlayerTracker<>();
    private final Map<AbstractMapWorld<?, ?>, Component> deferredWorldDestructions = new IdentityHashMap<>();

    private static final String MAP_JOIN_STREAM = "MAP_JOINS";
    private static final ConsumerConfiguration MAP_JOIN_CONSUMER_CONFIG = ConsumerConfiguration.builder()
        .filterSubjects("map-join.>")
        .deliverPolicy(DeliverPolicy.New)
        .ackPolicy(AckPolicy.None)
        .inactiveThreshold(Duration.ofMinutes(5))
        .build();

    // A pending join is a map of player id to a future that will be completed when the server has the join info.
    // The future returned will never complete with an exception, but may complete with null indicating that we
    // timed out while waiting for the player info to be received.
    //
    // This will block the player from joining until the server has confirmed that it should have them and will
    // all happen during login (Minestom pre login event).
    // Note that we will separately hold them in the configuration phase until the map world is ready.
    private final Map<String, CompletableFuture<@Nullable MapJoinInfo>> pendingPlayerJoins = new ConcurrentHashMap<>();
    private final Set<AbstractMapWorld<?, ?>> loadingWorlds = ConcurrentHashMap.newKeySet();
    private final Set<AbstractMapWorld<?, ?>> closingWorlds = new ConcurrentHashMap<AbstractMapWorld<?, ?>, Integer>().keySet(1);

    private Tracer tracer;

    private volatile boolean isClosed = false;

    public AbstractMultiMapServer(@NotNull ConfigLoaderV3 config) {
        super(config);

        MapWorlds.initGlobalReferences();

        MinecraftServer.getGlobalEventHandler().addChild(EventNode.all("map-init")
            .addListener(AsyncPlayerConfigurationEvent.class, this::handleConfigPhase)
            .addListener(PlayerConfigCustomClickEvent.class, event -> {
                if (!event.getKey().equals(RETURN_TO_HUB)) return;
                // joinHub waits for the player to leave
                FutureUtil.submitVirtual(() -> bridge().joinHub(event.getPlayer()));
            })
            .addListener(PlayerSpawnEvent.class, this::handleSpawn)
            .addListener(PlayerDisconnectEvent.class, this::handleDisconnect));

        // We schedule on first tick end because submitTask invokes the executor immediately to determine
        // the first schedule. If we executed it here, that would be on the wrong thread.
        var scheduler = MinecraftServer.getSchedulerManager();
        scheduler.scheduleEndOfTick(() -> scheduler.submitTask(this::safePointTick, ExecutionType.TICK_END));
    }

    @Override
    protected void prepareStart() {
        super.prepareStart();

        if (!globalConfig.noop()) {
            var mapJoinConsumer = jetStream.subscribe(MAP_JOIN_STREAM, MAP_JOIN_CONSUMER_CONFIG, MapJoinInfoMessage.class, this::onMapJoinMessage);
            shutdowner().queue("map-join-listener", mapJoinConsumer::close);

            var mapMgmtConsumer = new MapMgmtConsumerImpl(jetStream, this);
            shutdowner().queue("map-mgmt-listener", mapMgmtConsumer::close);
        }

        shutdowner().queue("close-worlds", this::close);

        tracer = otel.getTracer(getClass().getName(), ServerRuntime.getRuntime().version());
    }

    //region Player Lifecycle

    public void addPendingJoin(@NotNull String playerId, @NotNull String mapId, @NotNull String state) {
        pendingPlayerJoins.put(playerId, CompletableFuture.completedFuture(new MapJoinInfo(playerId, mapId, state)));
    }

    protected @NotNull CompletableFuture<@Nullable MapJoinInfo> getPendingJoin(@NotNull String playerId, boolean deleteCompleted) {
        var pendingJoin = pendingPlayerJoins.computeIfAbsent(playerId, id -> {
            var future = new CompletableFuture<MapJoinInfo>();
            //todo the futures are never actually removed from the map.
            // invalid to do below because it will remove the future before we can handle it in login event.
//            future.whenComplete((v, e) -> pendingPlayerJoins.remove(id));
            return future;
        });
        if (deleteCompleted && pendingJoin.isDone()) {
            pendingPlayerJoins.remove(playerId);
            pendingJoin = pendingPlayerJoins.computeIfAbsent(playerId, id -> new CompletableFuture<>());
        }

        return pendingJoin;
    }

    protected void handleConfigPhase(@NotNull AsyncPlayerConfigurationEvent event) {
        var player = event.getPlayer();
        var pendingPlayerReserved = false;
        var keepPendingPlayerReservation = false;
        AbstractMapWorld<?, ?> mapWorld = null;
        try {
            if (config.get(VelocityConfig.class).secret().isEmpty()) {
                ProtocolVersions.unsafeSetProtocolVersion(player, MinecraftServer.PROTOCOL_VERSION);
            } else {
                ProtocolVersions.requestProtocolVersionFromProxy(player);
                if (!player.isOnline()) return;
            }

            // Queue resource pack download/apply while we do other things
            var resourcePackFuture = ResourcePackManager.sendResourcePack(player);

            logger.info("configuring player {}", player.getUuid());
            var playerId = player.getUuid().toString();
            var joinInfo = FutureUtil.getUnchecked(getPendingJoin(playerId, false));
            logger.info("got pending join {}", joinInfo);
            if (joinInfo == null) {
                logger.error("timed out waiting for join info for {}", playerId);
                player.kick(Component.text("Failed to join. Please try again later."));
                return;
            }

            var runtime = ServerRuntime.getRuntime();
            var instanceId = runtime.isDevelopment() ? "devserver" : runtime.hostname();
            var presence = MapData.SPAWN_MAP_ID.equals(joinInfo.mapId())
                ? new Presence(Presence.TYPE_MAPMAKER_HUB, "__hub_unused__", instanceId, "hub")
                : new Presence(Presence.TYPE_MAPMAKER_MAP, joinInfo.state(), instanceId, joinInfo.mapId());
            transferPlayerSession(player, presence);
            logger.info("transfered session {}", joinInfo);

            // Create the world, holding the player here until it is ready for them to join.
            // TODO: Why don't we start loading the world when we receive the join request? we can always close it if they dont end up joining.
            mapWorld = awaitWorld(player, joinInfo.mapId(), createWorldForRequest(joinInfo));
            if (mapWorld == null) {
                logger.error("Failed to create map world for {}: {}", joinInfo.playerId(), joinInfo.mapId());
                player.kick(Component.text("Failed to create map world. Please try again later."));
                return;
            }

            // Reserve the world before waiting for the resource pack. Once this succeeds, automatic cleanup
            // treats the player as present even though Minestom has not added it to the instance yet.
            pendingPlayerReserved = reservePendingPlayer(mapWorld, player);
            if (!pendingPlayerReserved) {
                logger.info("world closed while configuring player {}", player.getUuid());
                player.kick(Component.text("The map closed while you were joining. Please try again."));
                return;
            }

            // Ensure resource pack was applied before allowing the player in
            while (!resourcePackFuture.isDone() && player.isOnline())
                FutureUtil.getUnchecked(resourcePackFuture, 1000);
            if (!player.isOnline()) return;

            // Setup the player in the world
            mapWorld.configurePlayer(event);
            keepPendingPlayerReservation = true;
        } catch (Exception e) {
            logger.error("Error during config phase", e);
            player.kick(Component.text("An unknown error has occurred. Please try again later."));
        } finally {
            if (pendingPlayerReserved && !keepPendingPlayerReservation)
                releasePendingPlayer(player);
            if (mapWorld != null && !keepPendingPlayerReservation)
                destroyIfUnused(mapWorld);
        }
    }

    protected void handleSpawn(@NotNull PlayerSpawnEvent event) {
        if (!event.isFirstSpawn()) return;
        try {
            super.handleFirstSpawn(event.getPlayer());
        } finally {
            // The player is now visible through the normal world/instance ownership paths.
            releasePendingPlayer(event.getPlayer());
        }
    }

    protected void handleDisconnect(@NotNull PlayerDisconnectEvent event) {
        try {
            releasePendingPlayer(event.getPlayer());
        } finally {
            handlePlayerDisconnect(event.getPlayer());
        }
    }

    protected abstract @NotNull Future<AbstractMapWorld<?, ?>> createWorldForRequest(@NotNull MapJoinInfo joinInfo);

    /// Waits for the world, showing the player how far a slow load has got. The dialog is replaced each
    /// time the figure changes, which is the only way to update one.
    private @Nullable AbstractMapWorld<?, ?> awaitWorld(
        @NotNull Player player, @NotNull String mapId, @NotNull Future<AbstractMapWorld<?, ?>> future
    ) {
        int shown = -1;
        try {
            while (true) {
                try {
                    return future.get(LOAD_PROGRESS_INTERVAL_MS, TimeUnit.MILLISECONDS);
                } catch (TimeoutException _) {
                    int progress = -1;
                    for (var world : loadingWorlds) {
                        if (world.mapId().equals(mapId)) progress = Math.max(progress, world.loadProgress());
                    }
                    if (progress == shown || progress == -1 || !player.isOnline()) continue;
                    shown = progress;
                    showLoadProgress(player, progress);
                }
            }
        } catch (InterruptedException | ExecutionException e) {
            throw new RuntimeException(e);
        } finally {
            if (shown != -1) player.sendPacket(new ClearDialogPacket());
        }
    }

    private void showLoadProgress(@NotNull Player player, int percent) {
        // The body of a dialog is clipped to its own box, so the text is the title, which is not, moved to the
        // middle of the screen by the text shader. The title is laid out centred together with a 10 pixel gap
        // and the 20 pixel warning button, which this leading space cancels to start from the centre.
        int filled = LOAD_PROGRESS_BAR_WIDTH * Math.clamp(percent, 0, 100) / 100;
        var title = Component.text()
            .append(Component.text(FontSpacing.compute(30)))
            .append(centered(
                HudText.anchored(LOAD_PROGRESS_LABEL, HudAnchor.CENTER, LOAD_PROGRESS_LABEL_Y, NamedTextColor.WHITE),
                FontUtil.measureText(LOAD_PROGRESS_LABEL)
            ))
            .append(centered(
                Component.text()
                    .append(loadProgressBar(filled, LOAD_PROGRESS_COLOR))
                    .append(loadProgressBar(LOAD_PROGRESS_BAR_WIDTH - filled, NamedTextColor.BLACK))
                    .build(),
                LOAD_PROGRESS_BAR_WIDTH
            ))
            .build();
        player.sendPacket(new ShowDialogPacket(DialogBuilder.create()
            .title(title)
            .buildNotice(DialogButtons.button(Component.text("Return to Hub"), 150, RETURN_TO_HUB, null))));
    }

    private static Component loadProgressBar(int width, TextColor color) {
        if (width == 0) return Component.empty();
        return HudText.anchored(LOAD_PROGRESS_BAR.build(width, false, false), HudAnchor.CENTER, LOAD_PROGRESS_BAR_Y, color);
    }

    /// `component` drawn around the cursor, which it leaves where it found it.
    private static Component centered(Component component, int width) {
        return Component.text()
            .append(Component.text(FontSpacing.compute(-(width / 2))))
            .append(component)
            .append(Component.text(FontSpacing.compute(-(width - width / 2))))
            .build();
    }

    //endregion

    //region World Lifecycle

    @SuppressWarnings("unchecked")
    public <T extends AbstractMapWorld<?, ?>> Future<T> createWorld(
        @NotNull MapData map, boolean editing,
        @NotNull Function<MapData, T> worldFactory,
        boolean tracked
    ) {
        return FutureUtil.fork(() -> {
            Future<T> future;

            // Small note about locking here.
            // We only lock around specifically the `maps` get and put operations and NOT
            // the actual allocation of the world which is submitted in another thread, and then
            // we suspend waiting for it after the lock is released.

            worldLock.lock();
            try {
                Check.stateCondition(isClosed, "Cannot create worlds after server is closed");
                var key = new MapKey(map.id().toString(), editing);

                // Return existing world if present.
                future = (Future<T>) worlds.get(key);
                if (future == null) {
                    // No existing world, create a new one.
                    future = FutureUtil.fork(() -> createWorldInternal(key, map, worldFactory, tracked));
                    worlds.put(key, (Future<AbstractMapWorld<?, ?>>) future);
                }
            } finally {
                worldLock.unlock();
            }

            return future.get();
        });
    }

    private <T extends AbstractMapWorld<?, ?>> @Nullable T createWorldInternal(
        @NotNull MapKey key, @NotNull MapData map, @NotNull Function<MapData, T> worldFactory, boolean tracked
    ) {
        String announcedWorldId = null;
        try {
            var createdWorld = worldFactory.apply(map);
            if (tracked) {
                createdWorld.instance().eventNode().addListener(PlayerInstanceLeaveEvent.class, event -> {
                    // Get the world from the instance because 1: the player is no longer in a world, and 2: we care about the root world (editing, not testing)
                    var world = MapWorld.forInstance(event.getInstance());
                    if (world == null) return;

                    // If there is nobody left at all, always destroy the world
                    if (event.getInstance().getPlayers().size() == 1) {
                        FutureUtil.submitVirtual(() -> destroyIfNoPendingPlayers(key, Component.translatable("map.closed")));
                        return;
                    }

                    if (world.map().isPublished()) return;

                    // Try to close the map if there are no registered builders left.
                    var leavingId = localPlayer(event.getPlayer()).id();
                    FutureUtil.submitVirtual(() -> {
                        var builders = api().maps.getMapBuilders(world.map().id().toString(), true);
                        var leavingIsBuilder = false;
                        for (var builder : builders) {
                            if (world.hasPlayer(builder.id().toString()))
                                return; // dont need to close
                            if (builder.id().equals(leavingId))
                                leavingIsBuilder = true;
                        }

                        // If the person leaving also is not a builder (aka we never had a builder to begin with),
                        // then dont destroy the world. Mostly this is for editing org maps where the owner is fake.
                        // TODO: a better version of this is to add some global map edit permission which is given
                        //       to all staff members, allowing them to keep the world alive as if they are a builder.
                        if (!leavingIsBuilder) return;

                        // None of the builders are present, destroy it.
                        destroyIfNoPendingPlayers(key, Component.translatable("map.kicked"));
                    });
                });

                var worldMessage = MapWorldMessage.created(
                    createdWorld.worldId(), createdWorld.map().id().toString(), "todo");
                jetStream.publish(worldMessage.subject(), worldMessage);
                announcedWorldId = createdWorld.worldId();
            }

            loadingWorlds.add(createdWorld);
            try {
                createdWorld.loadWorld();
            } finally {
                loadingWorlds.remove(createdWorld);
            }

            return createdWorld;
        } catch (Exception e) {
            logger.error("Failed to allocate map " + map.id().toString(), e);
            ExceptionReporter.reportException(e);

            worldLock.lock();
            try {
                worlds.remove(key);
            } finally {
                worldLock.unlock();
            }

            if (announcedWorldId != null) {
                try {
                    var destroyMessage = MapWorldMessage.destroyed(announcedWorldId);
                    jetStream.publish(destroyMessage.subject(), destroyMessage);
                } catch (RuntimeException publishError) {
                    logger.error("Failed to announce the failed world {}", announcedWorldId, publishError);
                }
            }

            return null;
        }
    }

    @Override
    public void destroyMapWorlds(@NotNull String mapId, @NotNull Component reason) {
        List<MapKey> keys = new ArrayList<>();
        worldLock.lock();
        try {
            for (var key : worlds.keySet()) {
                if (!key.mapId().equals(mapId)) continue;
                keys.add(key);
            }
        } finally {
            worldLock.unlock();
        }

        for (var key : keys) {
            destroy(key, reason);
        }
    }

    private void destroy(@NotNull MapKey key, @NotNull Component reason) {
        destroy(key, reason, true);
    }

    private void destroyIfUnused(@NotNull AbstractMapWorld<?, ?> world) {
        MapKey key = null;
        worldLock.lock();
        try {
            for (var entry : worlds.entrySet()) {
                var future = entry.getValue();
                if (future.state() == Future.State.SUCCESS && future.resultNow() == world) key = entry.getKey();
            }
        } finally {
            worldLock.unlock();
        }
        if (key == null || !world.instance().getPlayers().isEmpty()) return;
        destroyIfNoPendingPlayers(key, Component.translatable("map.closed"));
    }

    private void destroyIfNoPendingPlayers(@NotNull MapKey key, @NotNull Component reason) {
        destroy(key, reason, false);
    }

    private void destroy(@NotNull MapKey key, @NotNull Component reason, boolean deferForPendingPlayers) {
        FutureUtil.assertThread();
        final Future<AbstractMapWorld<?, ?>> worldFuture;
        worldLock.lock();
        try {
            worldFuture = worlds.get(key);
            if (worldFuture == null) return;

            if (worldFuture.state() == Future.State.SUCCESS) {
                var world = worldFuture.resultNow();
                if (pendingPlayers.hasPendingPlayers(world)) {
                    if (!deferForPendingPlayers) return;

                    // Explicit drains stop accepting new arrivals immediately, but keep ticking the world until
                    // all already-admitted players either spawn or disconnect. The final release resumes teardown.
                    worlds.remove(key);
                    deferredWorldDestructions.putIfAbsent(world, reason);
                    closingWorlds.add(world);
                    return;
                }
            }

            worlds.remove(key);
        } finally {
            worldLock.unlock();
        }

        var world = FutureUtil.getUnchecked(worldFuture);
        if (world != null) destroyWorld(world, reason);
    }

    private void destroyWorld(@NotNull AbstractMapWorld<?, ?> world, @NotNull Component reason) {
        var span = tracer.spanBuilder("destroyWorld").setSpanKind(SpanKind.CLIENT).startSpan();
        try {
            closingWorlds.add(world);

            // Remove all players from the world.
            var players = List.copyOf(world.players());
            var futures = new CompletableFuture[players.size()];
            for (int i = 0; i < players.size(); i++) {
                var player = players.get(i);
                player.sendMessage(reason);
                futures[i] = world.scheduleRemovePlayer(player)
                    .thenRunAsync(() -> {
                        if (!player.isOnline()) return;
                        bridge().joinHub(player);
                    }, FutureUtil.VIRUTAL_EXECUTOR)
                    .exceptionally(e -> {
                        ExceptionReporter.reportException(new RuntimeException("failed to remove player", e), player);
                        player.kick(reason);
                        return null;
                    });
            }
            span.setAttribute("players", players.size());
            try {
                CompletableFuture.allOf(futures).get(15, TimeUnit.SECONDS);
            } catch (TimeoutException ignored) {
                logger.error("failed to drain players in 15s, exiting.");
            } catch (RuntimeException | InterruptedException | ExecutionException e) {
                logger.error("failed to drain players", e);
            }

            // Close the world itself. We wait for it: during shutdown the save inside close() runs
            // inline on the tick thread (see FutureUtil#createVirtual), and the next shutdown hook
            // stops minestom out from under it.
            var closed = new CompletableFuture<Void>();
            MinecraftServer.getSchedulerManager().scheduleEndOfTick(() -> {
                var future = world.close();
                future.whenComplete((result, error) -> {
                    if (error != null) closed.completeExceptionally(error);
                    else closed.complete(result);
                });
                future.thenRunAsync(() -> {
                    var destroyMessage = MapWorldMessage.destroyed(world.worldId());
                    jetStream.publish(destroyMessage.subject(), destroyMessage);
                });
            });
            try {
                closed.get(WORLD_CLOSE_TIMEOUT_SEC, TimeUnit.SECONDS);
            } catch (TimeoutException ignored) {
                logger.error("failed to close world {} in {}s, continuing.", world.map().id().toString(), WORLD_CLOSE_TIMEOUT_SEC);
            } catch (RuntimeException | InterruptedException | ExecutionException e) {
                logger.error("failed to close world {}", world.map().id().toString(), e);
            }
        } finally {
            closingWorlds.remove(world);
            span.end();
        }
    }

    private boolean reservePendingPlayer(@NotNull AbstractMapWorld<?, ?> world, @NotNull Player player) {
        worldLock.lock();
        try {
            var worldIsActive = worlds.values().stream().anyMatch(future ->
                future.state() == Future.State.SUCCESS && future.resultNow() == world);
            if (!worldIsActive) return false;

            return pendingPlayers.reserve(world, player);
        } finally {
            worldLock.unlock();
        }
    }

    private void releasePendingPlayer(@NotNull Player player) {
        final AbstractMapWorld<?, ?> world;
        final Component deferredReason;
        worldLock.lock();
        try {
            world = pendingPlayers.release(player);
            if (world == null) return;
            deferredReason = deferredWorldDestructions.remove(world);
        } finally {
            worldLock.unlock();
        }

        if (deferredReason != null)
            FutureUtil.submitVirtual(() -> destroyWorld(world, deferredReason));
    }

    public void close() {
        worldLock.lock();
        try {
            isClosed = true;
        } finally {
            worldLock.unlock();
        }

        for (var key : List.copyOf(worlds.keySet())) {
            try {
                destroy(key, Component.translatable("mapmaker.shutdown"));
            } catch (Exception e) {
                logger.error("Failed to destroy world for " + key.mapId(), e);
            }
        }
    }

    private @NotNull TaskSchedule safePointTick() {
        try {
            final List<Future<AbstractMapWorld<?, ?>>> worldsToTick;
            worldLock.lock();
            try {
                worldsToTick = List.copyOf(worlds.values());
            } finally {
                worldLock.unlock();
            }

            for (var worldToTick : worldsToTick) {
                if (worldToTick.state() != Future.State.SUCCESS) continue;

                worldToTick.resultNow().safePointTick();
            }
            for (var worldToTick : closingWorlds) {
                worldToTick.safePointTick();
            }
        } catch (Exception e) {
            ExceptionReporter.reportException(new SafePointTickException(e));
        }

        return TaskSchedule.nextTick();
    }

    //endregion

    @Override
    protected @NotNull DebugCommand createDebugCommand() {
        var cmd = super.createDebugCommand();

        cmd.createPermissionlessSubcommand("world", (player, _) -> {
            var world = MapWorld.forPlayer(player);
            if (world == null) {
                player.sendMessage("You are not in a map world!");
                return;
            }

            player.sendMessage(Component.text("Map: ")
                .append(ComponentUtil.createBasicCopy(world.map().id().toString())));
            player.sendMessage("Type: " + world.getClass().getSimpleName());
        }, "Shows information about the world you are in");

        cmd.createPermissionedSubcommand("worlds",
            (player, _) -> sendWorldDebug(player),
            "Show information about the currently loaded worlds.");

        cmd.createPermissionedSubcommand("enableprogressaddition", (player, context) -> {
            var world = MapWorld.forPlayer(player);
            if (world == null) {
                player.sendMessage("You are not in a map world!");
                return;
            }

            if (world.canEdit(player)) {
                MapSettings.set(world.mapPatch(), MapSettings.PROGRESS_INDEX_ADDITION, true);
                player.sendMessage("Enabled progress addition");
            } else {
                player.sendMessage("You are not in an editing world!");
            }
        }, "Enables progress index add mode for the current map");

        cmd.createPermissionedSubcommand(
            "save",
            (player, _) -> {
                var world = EditorMapWorld.forPlayer(player);
                if (world == null) {
                    player.sendMessage("You are not in an editor world!");
                    return;
                }

                world.save(true); // pretend to be auto save to get message
            },
            "Immediately saves the current (editor) world"
        );

        MapCommands.registerPlayingDebugSubcommands(cmd);

        return cmd;
    }

    private void sendWorldDebug(@NotNull Player player) {
        worldLock.lock();
        try {
            var builder = Component.text();
            builder.append(Component.text("Map Worlds (" + this.worlds.size() + " active maps)"));
            for (var entry : worlds.entrySet()) {
                builder.appendNewline().append(Component.text("»"));
                var key = entry.getKey();
                var mapIdShort = key.mapId().substring(0, Math.min(8, key.mapId().length()));

                builder.append(ComponentUtil.createBasicCopy(mapIdShort, key.mapId()));

                if (entry.getValue().isDone()) {
                    try {
                        var world = FutureUtil.getUnchecked(entry.getValue());
                        builder.append(Component.text(" (" + world.getClass().getSimpleName() + ")"));
                        world.appendDebugText(builder);
                    } catch (Throwable e) {
                        builder.append(Component.text(": (failed to allocate)"));
                        builder.append(Component.text("  ᴇʀʀᴏʀ: " + e.getMessage()));
                    }
                } else {
                    builder.append(Component.text(": (loading)"));
                }
            }
            player.sendMessage(builder);
        } finally {
            worldLock.unlock();
        }
    }

    private static final class SafePointTickException extends RuntimeException {
        public SafePointTickException(Throwable cause) {
            super(cause);
        }
    }

    @RuntimeGson
    private record MapJoinInfoMessage(
        @NotNull String serverId, @NotNull String playerId,
        @NotNull String mapId, @NotNull String state) {
    }

    private void onMapJoinMessage(@NotNull Message msg, @NotNull MapJoinInfoMessage message) {
        if (!AbstractHttpService.hostname.equals(message.serverId())) return; // Not for this server, ignore.

        logger.info("received join info for {}: {}", message.playerId(), message);
        var pendingJoin = getPendingJoin(message.playerId(), true);
        pendingJoin.complete(new MapJoinInfo(message.playerId(), message.mapId(), message.state()));
    }

}
