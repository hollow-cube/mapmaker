package net.hollowcube.ipc.session;

import net.hollowcube.ipc.util.Payload;

import java.util.List;
import java.util.UUID;

/// What a game server reports about itself every few seconds, as a core NATS publish: a lost one is
/// replaced by the next.
///
/// @param server          the pod name, the same id as `server_states`
/// @param protocolVersion what the server speaks
/// @param players         every connected player, in play or still configuring
/// @param lastTickAgeMs   how long ago the server last finished a tick, so a server whose tick
///                        loop is stuck can be told apart from one that is only quiet
@Payload(Heartbeat.SUBJECT)
public record Heartbeat(
    String server,
    ServerStatus status,
    int protocolVersion,
    List<UUID> players,
    long lastTickAgeMs
) {
    public static final String SUBJECT = "server.heartbeat";
}
