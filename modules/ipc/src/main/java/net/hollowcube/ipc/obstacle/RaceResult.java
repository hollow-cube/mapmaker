package net.hollowcube.ipc.obstacle;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/// @param id picked by the caller (random uuid)
/// @param players everyone who was there at the start
public record RaceResult(
    UUID id,
    Layout layout,
    Instant startedAt,
    Instant endedAt,
    List<PlayerResult> players
) {

    /// The parts of [RaceLayout] which affect how the match went.
    public record Layout(
        List<Round> rounds,
        int intermissionSeconds,
        int countdownSeconds,
        int lateHeartSeconds
    ) {}

    public record Round(List<Integer> obstacleIds, int seconds, int requiredPercent) {}

    /// @param round from 1, the one being played when they were done
    public record PlayerResult(
        UUID playerId,
        int place,
        int round,
        int playtimeTicks,
        int hearts,
        int protocolVersion,
        List<Attempt> attempts
    ) {}

    /// @param courseIndex from 0, over every round
    public record Attempt(int obstacleId, int courseIndex, ObstacleAttempt attempt) {}
}
