package net.hollowcube.apiserver.session;

import io.nats.client.Connection;
import io.nats.client.Dispatcher;
import net.hollowcube.apiserver.common.NatsPublisher;
import net.hollowcube.apiserver.db.ApiDatabase;
import net.hollowcube.apiserver.db.ServerStatus;
import net.hollowcube.ipc.Wire;
import net.hollowcube.ipc.session.Heartbeat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;

public final class HeartbeatConsumer implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(HeartbeatConsumer.class);

    private static final String QUEUE_GROUP = "api-server";

    private final Connection nc;
    private final Dispatcher dispatcher;

    public static HeartbeatConsumer start(NatsPublisher nats, ApiDatabase db) {
        return new HeartbeatConsumer(nats.connection(), db);
    }

    private HeartbeatConsumer(Connection nc, ApiDatabase db) {
        this.nc = nc;
        this.dispatcher = nc.createDispatcher(message -> {
            try {
                var json = new String(message.getData(), StandardCharsets.UTF_8);
                record(db, Wire.gson().fromJson(json, Heartbeat.class));
            } catch (Exception e) {
                logger.warn("dropping a heartbeat on {}", message.getSubject(), e);
            }
        });
        dispatcher.subscribe(Heartbeat.SUBJECT, QUEUE_GROUP);
    }

    static void record(ApiDatabase db, Heartbeat heartbeat) {
        var status = switch (heartbeat.status()) {
            case STARTING -> ServerStatus.STARTING;
            case READY -> ServerStatus.READY;
            case DRAINING -> ServerStatus.DRAINING;
            case UNKNOWN -> throw new IllegalArgumentException(
                "unknown server status from " + heartbeat.server()
            );
        };
        db.servers.upsertHeartbeat(
            heartbeat.server(),
            status,
            heartbeat.protocolVersion(),
            heartbeat.lastTickAgeMs()
        );
        if (!heartbeat.players().isEmpty())
            db.sessions.touchPlayerSessions(heartbeat.server(), heartbeat.players());
    }

    @Override
    public void close() {
        if (nc.getStatus() == Connection.Status.CLOSED) return;
        nc.closeDispatcher(dispatcher);
    }
}
