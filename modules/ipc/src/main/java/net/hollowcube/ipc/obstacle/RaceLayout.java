package net.hollowcube.ipc.obstacle;

import java.util.List;

/// @param lateHeartSeconds how often a player loses a heart while late to a safe zone
public record RaceLayout(
    List<Round> rounds,
    int countdownSeconds,
    int lateHeartSeconds,
    int resultsSeconds
) {
    /// @param requiredPercent how many of the remaining players can reach the safe zone before
    /// hearts become fragile
    public record Round(List<ObstacleInfo> obstacles, int seconds, int requiredPercent) {}
}
