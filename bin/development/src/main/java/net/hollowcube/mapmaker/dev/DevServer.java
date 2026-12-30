package net.hollowcube.mapmaker.dev;

import io.opentelemetry.api.OpenTelemetry;
import net.hollowcube.apiserver.anticheat.AnticheatServiceImpl;
import net.hollowcube.apiserver.anticheat.AnticheatTraceStore;
import net.hollowcube.apiserver.chat.ChatServiceImpl;
import net.hollowcube.apiserver.common.NatsPublisher;
import net.hollowcube.apiserver.common.Pools;
import net.hollowcube.apiserver.common.PostgresUri;
import net.hollowcube.apiserver.db.ApiDatabase;
import net.hollowcube.apiserver.hdb.HeadDatabaseServiceImpl;
import net.hollowcube.apiserver.map.MapServiceImpl;
import net.hollowcube.apiserver.map.MapWalConsumer;
import net.hollowcube.apiserver.session.HeartbeatConsumer;
import net.hollowcube.apiserver.notification.NotificationServiceImpl;
import net.hollowcube.apiserver.obstacle.ObstacleServiceImpl;
import net.hollowcube.apiserver.player.PlayerServiceImpl;
import net.hollowcube.apiserver.player.SocialServiceImpl;
import net.hollowcube.apiserver.replay.ReplayServiceImpl;
import net.hollowcube.apiserver.s3.HttpS3Client;
import net.hollowcube.apiserver.session.SessionServiceImpl;
import net.hollowcube.apiworker.Jobs;
import net.hollowcube.apiworker.job.Worker;
import net.hollowcube.command.CommandManager;
import net.hollowcube.command.CommandManagerImpl;
import net.hollowcube.common.ServerRuntime;
import net.hollowcube.common.util.*;
import net.hollowcube.ipc.Wire;
import net.hollowcube.ipc.anticheat.AnticheatServer;
import net.hollowcube.ipc.chat.ChatServer;
import net.hollowcube.ipc.hdb.HeadDatabaseServer;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.ipc.map.MapServer;
import net.hollowcube.ipc.map.MapVariant;
import net.hollowcube.mapmaker.map.setting.TimeOfDay;
import net.hollowcube.ipc.notification.NotificationServer;
import net.hollowcube.ipc.obstacle.ObstacleServer;
import net.hollowcube.ipc.player.PlayerServer;
import net.hollowcube.ipc.player.SocialServer;
import net.hollowcube.ipc.replay.ReplayServer;
import net.hollowcube.ipc.session.GameServer;
import net.hollowcube.ipc.session.SessionServer;
import net.hollowcube.mapmaker.config.ConfigLoaderV3;
import net.hollowcube.mapmaker.dev.commands.AcDevCommand;
import net.hollowcube.mapmaker.dev.commands.PlayNbsCommand;
import net.hollowcube.mapmaker.editor.EditorMapWorld;
import net.hollowcube.mapmaker.editor.EditorState;
import net.hollowcube.mapmaker.map.*;
import net.hollowcube.mapmaker.map.command.DebugCommand;
import net.hollowcube.mapmaker.map.runtime.IpcServices;
import net.hollowcube.mapmaker.map.runtime.ServerBridge;
import net.hollowcube.mapmaker.player.PlayerSkin;
import net.hollowcube.mapmaker.player.SessionService;
import net.hollowcube.mapmaker.runtime.MapWorlds;
import net.hollowcube.mapmaker.runtime.freeform.FreeformMapWorld;
import net.hollowcube.mapmaker.runtime.hub.HubRuntime;
import net.hollowcube.mapmaker.session.Presence;
import net.hollowcube.mapmaker.util.HttpServerWrapper;
import net.hollowcube.mapmaker.util.nats.NatsConfig;
import net.hollowcube.posthog.PostHog;
import net.hollowcube.terraform.legacy.Terraform;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventFilter;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.player.AsyncPlayerPreLoginEvent;
import net.minestom.server.event.server.ServerListPingEvent;
import net.minestom.server.event.trait.InstanceEvent;
import net.minestom.server.event.trait.PlayerEvent;
import net.minestom.server.ping.Status;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.sql.DataSource;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Future;
import java.util.function.Predicate;

public class DevServer extends AbstractMultiMapServer {

    /// The minio `docker-compose.yml` publishes, and the credentials it comes up with. A fresh
    /// volume has no bucket, so one is made on startup as the Go api-server does.
    private static final String COMPOSE_MINIO = "http://localhost:9000";
    private static final String COMPOSE_MINIO_KEY = "mapmaker";
    private static final String REPLAY_BUCKET = "mapmaker-replays";
    private static final String MAP_BUCKET = "mapmaker";
    private static final String WORLD_STORE_BUCKET = "mapmaker-worlds";

    /// Fewer than the real worker's four: one developer is not going to queue enough to need them,
    /// and the threads are shared with a game server here.
    private static final int WORKER_SLOTS = 2;
    private static final long MAX_TRACE_BYTES = 512L << 20;
    private static final Duration WORKER_STOP_GRACE = Duration.ofSeconds(5);

    private static final UUID HUB_MAP_ID = UUID.fromString(MapData.SPAWN_MAP_ID);
    /// The runtime name of the game whose map players join first, in place of the hub. Set by a
    /// game project's `devServer` task.
    private static final @Nullable String GAME = System.getenv("MAPMAKER_DEV_GAME");

    // Map stuff
    private Terraform terraform;

    /// The database the ipc implementations and the worker share. Assigned from
    /// [#createIpcServices] during the superclass constructor, so it must not have an initializer —
    /// one would run afterwards and null it back out.
    private ApiDatabase db;
    private IpcServices ipc;

    // Common stuff
    private final CommandManager hubCommandManager = new CommandManagerImpl(super.commandManager());
    private final CommandManager mapCommandManager = new CommandManagerImpl(super.commandManager());

    public DevServer(@NotNull ConfigLoaderV3 config) {
        super(config);

        MinecraftServer.getGlobalEventHandler().addChild(EventNode.all("dev-init")
            .addListener(AsyncPlayerPreLoginEvent.class, this::handlePreLogin)
            .addListener(ServerListPingEvent.class, this::handleServerListPing));

        startApiWorker();
    }

    /// The api worker, in this process rather than beside it.
    ///
    /// Its jobs are how a map gets indexed after it is published, so a development server without
    /// one silently never indexes anything. It picks rows out of the same `jobs` table as the real
    /// worker, under a name that says which this is. The replay jobs are left to the real worker.
    private void startApiWorker() {
        var worker = new Worker(db, "dev-server", WORKER_SLOTS);
        Jobs.register(worker, db, api().maps, null);
        shutdowner().queue("api-worker", () -> worker.close(WORKER_STOP_GRACE));
        worker.start();
    }

    @Override
    protected @NotNull String name() {
        return "mapmaker-dev";
    }

    /// The api's own implementations, called directly.
    ///
    /// There is no java api-server in the compose stack — only the go one, on 9127 — so there is
    /// nothing listening on the ipc port to talk to, and running a second process to answer
    /// yourself is not worth it for a development server. It opens the same postgres compose
    /// brings up and answers its own calls; chat still fans out over NATS, because the consumer
    /// on the other side of that is the thing being developed.
    ///
    /// Called from the superclass constructor, so this reads its arguments and the shutdowner and
    /// nothing else.
    @Override
    protected @NotNull IpcServices createIpcServices(@NotNull ConfigLoaderV3 config, @NotNull OpenTelemetry otel) {
        var url = System.getenv("DATABASE_URL");
        if (url == null || url.isBlank()) url = PostgresUri.LOCAL_DEV;
        var pool = Pools.postgres(PostgresUri.parse(url), "dev");
        shutdowner().queue("dev-ipc-pool", pool::close);

        this.db = new ApiDatabase(pool);
        registerServerState(pool);

        var nats = NatsPublisher.connect(config.get(NatsConfig.class).servers(), Wire.gson());
        shutdowner().queue("dev-ipc-nats", nats::close);
        var mapWal = MapWalConsumer.start(nats, db);
        shutdowner().queue("dev-ipc-map-wal", mapWal::close);
        var heartbeats = HeartbeatConsumer.start(nats, db);
        shutdowner().queue("dev-ipc-heartbeats", heartbeats::close);

        var s3 = new HttpS3Client(HttpClient.newHttpClient(), otel, COMPOSE_MINIO, REPLAY_BUCKET,
            "us-east-1", COMPOSE_MINIO_KEY, COMPOSE_MINIO_KEY);
        s3.createBucketIfAbsent();

        var mapWorlds = new HttpS3Client(HttpClient.newHttpClient(), otel, COMPOSE_MINIO, MAP_BUCKET,
            "us-east-1", COMPOSE_MINIO_KEY, COMPOSE_MINIO_KEY);
        mapWorlds.createBucketIfAbsent();
        var worldStore = new HttpS3Client(HttpClient.newHttpClient(), otel, COMPOSE_MINIO, WORLD_STORE_BUCKET,
            "us-east-1", COMPOSE_MINIO_KEY, COMPOSE_MINIO_KEY);
        worldStore.createBucketIfAbsent();
        var redis = Pools.redis(System.getenv().getOrDefault("REDIS_ADDRESS", "localhost:6379"));
        shutdowner().queue("dev-ipc-map-redis", redis::close);

        var notifications = new NotificationServiceImpl(db, nats);
        this.ipc = new IpcServices(
            new HeadDatabaseServiceImpl(db),
            new ChatServiceImpl(db, nats, null),
            new ReplayServiceImpl(db, s3),
            new MapServiceImpl(db, mapWorlds, worldStore, nats, redis, PostHog.getClient(), Duration.ZERO),
            new PlayerServiceImpl(db), new SocialServiceImpl(db, notifications), notifications,
            new DevSessionService(new SessionServiceImpl(db)), new ObstacleServiceImpl(db));
        return ipc;
    }

    /// The same implementations, on the http side too, so a local `runProxy` has the whole
    /// api-server to talk to — sessions for the ping count, the trace store for the shipper.
    @Override
    public void registerHttpRoutes(@NotNull HttpServerWrapper http) {
        var store = new AnticheatTraceStore(
            Path.of(Objects.requireNonNullElse(System.getenv("ANTICHEAT_STORE_DIR"), "scratch/anticheat-store")),
            MAX_TRACE_BYTES);
        http.addRoute(HeadDatabaseServer.PATH, new HeadDatabaseServer(ipc.headDatabase()));
        http.addRoute(ChatServer.PATH, new ChatServer(ipc.chat()));
        http.addRoute(SessionServer.PATH, new SessionServer(ipc.sessions()));
        http.addRoute(AnticheatServer.PATH, new AnticheatServer(new AnticheatServiceImpl(db, store)));
        http.addRoute(MapServer.PATH, new MapServer(ipc.maps()));
        http.addRoute(ReplayServer.PATH, new ReplayServer(ipc.replays()));
        http.addRoute(PlayerServer.PATH, new PlayerServer(ipc.players()));
        http.addRoute(SocialServer.PATH, new SocialServer(ipc.social()));
        http.addRoute(NotificationServer.PATH, new NotificationServer(ipc.notifications()));
        http.addRoute(ObstacleServer.PATH, new ObstacleServer(ipc.obstacles()));
    }

    @Override
    protected @NotNull ServerBridge createBridge() {
        return new DevServerBridge(this);
    }

    @Override
    protected @NotNull DebugCommand createDebugCommand() {
        var cmd = super.createDebugCommand();
        // halt runs no shutdown hooks, so nothing is saved or released: the same as the process being killed.
        cmd.createLocalSubcommand("crash", (_, _) -> Runtime.getRuntime().halt(137),
            "kill the server without saving anything");
        return cmd;
    }

    @Override
    protected @NotNull Future<AbstractMapWorld<?, ?>> createWorldForRequest(@NotNull MapJoinInfo joinInfo) {
        var map = api().maps.get(joinInfo.mapId());

        final boolean isEditor = Presence.MAP_BUILDING_STATES.contains(joinInfo.state());
        return createWorld(map, isEditor, _ -> {
            if (isEditor) return new EditorMapWorld(this, map, terraform);
            return MapWorlds.forPlaying(this, map);
        }, true);
    }

    @Override
    protected void prepareStart() {
        super.prepareStart();

        MinecraftServer.getConnectionManager().setPlayerProvider((connection, gameProfile) -> new MapPlayer(connection, gameProfile) {
            @Override
            public @NotNull CommandManager getCommandManager() {
                var world = MapWorld.forPlayer(this);
                return world == null || world instanceof FreeformMapWorld freeform && freeform.runtime() instanceof HubRuntime
                    ? hubCommandManager : mapCommandManager;
            }
        });

        seedMaps();

        performMapInit(); // Map first so placements are registered
        performHubInit();

        AcDevCommand.installAutoFire();
    }

    private void seedMaps() {
        var hubWorld = Path.of("bin/development/hcspawn.polar");
        if (!Files.exists(hubWorld)) hubWorld = Path.of("hcspawn.polar");
        DevMapSeed.seed(db, ipc.maps(), HUB_MAP_ID, hubWorld, null, map -> {
            map.setVariant(MapVariant.FREEFORM);
            MapSettings.set(map, MapSettings.TIME_OF_DAY, TimeOfDay.NOON);
            MapSettings.set(map, MapSettings.LIGHTING, true);
            MapSettings.set(map, MapSettings.RUNTIME, HubRuntime.ID);
        });

        if (GAME == null) return;
        var dir = Path.of(Objects.requireNonNull(
            System.getenv("MAPMAKER_DEV_GAME_DIR"), "MAPMAKER_DEV_GAME_DIR"));
        var mapId = DevMapSeed.gameMapId(GAME);
        DevMapSeed.seed(db, ipc.maps(), mapId, dir.resolve("world.polar"), dir.resolve("map.json"), map -> {
            map.setVariant(MapVariant.FREEFORM);
            MapSettings.set(map, MapSettings.RUNTIME, GAME);
        });
    }

    private void performHubInit() {
        var hub = Objects.requireNonNull(api().maps.get(MapData.SPAWN_MAP_ID));
        Thread.ofVirtual().name("hub-load").start(() -> FutureUtil.getUnchecked(createWorld(
            hub, false, map -> MapWorlds.forPlaying(this, map), false)));

        HubRuntime.registerCommands(this, hubCommandManager, MinecraftServer.getSchedulerManager());
        hubCommandManager.register(PlayNbsCommand.INSTANCE);
        hubCommandManager.register(AcDevCommand.INSTANCE);
    }

    private void performMapInit() {
        Predicate<InstanceEvent> filter = event -> {
            if (!(MapWorld.forInstance(event.getInstance()) instanceof EditorMapWorld editor))
                return false;
            if (event instanceof PlayerEvent playerEvent && !(editor.getPlayerState(playerEvent.getPlayer()) instanceof EditorState.Building))
                return false;

            return true;
        };
        var terraformEvents = EventNode.event("tf-events", EventFilter.INSTANCE, filter);
        var interactionEvents = EventNode.event("tf-events", EventFilter.INSTANCE, filter);
        this.terraform = MapMapServer.initBuildLogic(mapCommandManager, terraformEvents, interactionEvents, globalConfig.noop());

        MinecraftServer.getGlobalEventHandler().addChild(terraformEvents).addChild(interactionEvents);

        mapCommandManager.register(PlayNbsCommand.INSTANCE);
        mapCommandManager.register(AcDevCommand.INSTANCE);
        MapMapServer.registerCommands(this, mapCommandManager);
    }

    protected void handlePreLogin(@NotNull AsyncPlayerPreLoginEvent event) {
        // DevServer is not running behind a proxy, so we need to handle the proxy side of the session interaction
        // on our own here.
        // Note that we dont transfer here, its deferred to config phase (and reconfig)

        var profile = event.getGameProfile();
        var playerId = profile.uuid().toString();
        net.minestom.server.entity.PlayerSkin skin = MojangUtil.getSkinFromUuid(playerId);

        try {
            sessionService().createSession(
                playerId,
                "devserver-integrated",
                profile.name(),
                "127.0.0.1",
                new PlayerSkin(
                    OpUtils.map(skin, net.minestom.server.entity.PlayerSkin::textures),
                    OpUtils.map(skin, net.minestom.server.entity.PlayerSkin::signature)
                ),
                ProtocolVersions.getProtocolName(event.getConnection().getProtocolVersion()),
                event.getConnection().getProtocolVersion()
            );

            var firstMap = GAME == null ? HUB_MAP_ID : DevMapSeed.gameMapId(GAME);
            addPendingJoin(playerId, firstMap.toString(), "playing");
        } catch (SessionService.SessionCreationDeniedError error) {
            PlayerUtil.disconnect(event.getConnection(), error.reason());
        }
    }

    @Override
    protected void handlePlayerDisconnect(@NotNull Player player) {
        super.handlePlayerDisconnect(player);

        // Again, need to implement the proxy part of the delete session flow
        FutureUtil.submitVirtual(() -> sessionService().deleteSession(player.getUuid().toString()));
    }

    protected void handleServerListPing(@NotNull ServerListPingEvent event) {
        var favicon = Base64.getDecoder().decode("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");
        var description = "                     <color:#dbdbdb>Hollow Cube</color> <color:#696969>|</color> <color:#bfbfbf>" + MinecraftServer.VERSION_NAME + "</color>\n                  <color:#fa4141>ᴍᴀᴘ ᴍᴀᴋᴇʀ ᴅᴇᴠ ѕᴇʀᴠᴇʀ</color>";
        event.setStatus(Status.builder()
            .favicon(favicon)
            .description(MiniMessage.miniMessage().deserialize(description))
            .build());
    }


    private static void registerServerState(DataSource pool) {
        try (
            var conn = pool.getConnection();
            var insert = conn.prepareStatement(
                "insert into server_states (id, role) values (?, 'map') on conflict (id) do nothing");
            // Worlds a previous run of this server still holds, which nothing else would ever release.
            var release = conn.prepareStatement("delete from map_worlds where server_id = ?")
        ) {
            var hostname = ServerRuntime.getRuntime().hostname();
            insert.setString(1, hostname);
            insert.executeUpdate();
            release.setString(1, hostname);
            release.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("could not register the dev server in server_states", e);
        }
    }

    /// The dev server is its own hub, and nothing tracks it in `server_states` as one, so a proxy in
    /// front of it (`runProxy`) is always handed this server.
    private record DevSessionService(SessionServiceImpl sessions) implements net.hollowcube.ipc.session.SessionService {
        @Override
        public int onlinePlayers() {
            return sessions.onlinePlayers();
        }

        @Override
        public GameServer findHub(@Nullable String exclude) {
            return new GameServer("devserver", "127.0.0.1", ProtocolVersions.CURRENT);
        }

        @Override
        public @Nullable GameServer findServer(String id) {
            return "devserver".equals(id) ? findHub(null) : null;
        }
    }
}
