package net.hollowcube.ipc.session;

public enum ServerStatus {
    /// Up, but not yet taking players.
    STARTING,
    READY,
    /// Shutting down: keeps the players it has and takes no new ones.
    DRAINING,
    UNKNOWN,
}
