package net.hollowcube.ipc.obstacle;

import java.util.UUID;

/// @param id picked by the caller (random uuid)
/// @param progress the furthest reached, from 0 at the start to 1 at the end platform
/// @param playtimeTicks from first leaving the start until completing it, over every run
/// @param completionTicks the successful run alone, -1 if there was none
public record ObstacleAttempt(
    UUID id,
    double progress,
    int playtimeTicks,
    int completionTicks,
    int resets,
    int protocolVersion
) {

    public boolean completed() {
        return completionTicks >= 0;
    }
}
