package net.hollowcube.mapmaker.map.runtime;

import io.nats.client.Connection;
import net.hollowcube.ipc.Wire;
import net.hollowcube.ipc.session.Heartbeat;
import net.hollowcube.ipc.session.ServerStatus;
import net.hollowcube.mapmaker.ExceptionReporter;
import net.minestom.server.MinecraftServer;
import net.minestom.server.event.server.ServerTickMonitorEvent;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.Supplier;

/// Publishes a [Heartbeat] every [#INTERVAL] until the nats connection closes, draining included.
final class HeartbeatSender {
    private static final Duration INTERVAL = Duration.ofSeconds(2);

    private final Connection nc;
    private final String server;
    private final Supplier<ServerStatus> status;

    private volatile long lastTickNanos = System.nanoTime();

    HeartbeatSender(Connection nc, String server, Supplier<ServerStatus> status) {
        this.nc = nc;
        this.server = server;
        this.status = status;
    }

    void start() {
        MinecraftServer.getGlobalEventHandler().addListener(ServerTickMonitorEvent.class,
            _ -> lastTickNanos = System.nanoTime());
        // not shut down by shutdowner so we can keep reporting while shutting down (it doesnt block vm exit anyway)
        Thread.ofVirtual().name("heartbeat").start(this::run);
    }

    /// Ends only when nats closes at the end of shutdown; anything else is reported.
    private void run() {
        try {
            while (nc.getStatus() != Connection.Status.CLOSED) {
                publish();
                Thread.sleep(INTERVAL);
            }
        } catch (Throwable t) {
            ExceptionReporter.reportException(t);
        }
    }

    private void publish() {
        var connections = MinecraftServer.getConnectionManager();
        var players = new ArrayList<UUID>();
        for (var player : connections.getOnlinePlayers()) players.add(player.getUuid());
        for (var player : connections.getConfigPlayers()) players.add(player.getUuid());

        var tickAge = Duration.ofNanos(System.nanoTime() - lastTickNanos).toMillis();
        var heartbeat = new Heartbeat(server, status.get(), MinecraftServer.PROTOCOL_VERSION, players, tickAge);
        try {
            // Buffered by the client while it reconnects, so this does not block on the broker.
            nc.publish(Heartbeat.SUBJECT, Wire.gson().toJson(heartbeat, Heartbeat.class).getBytes(StandardCharsets.UTF_8));
        } catch (IllegalStateException e) {
            // Closed between the status check and the publish, at the very end of shutdown.
        }
    }
}
