package net.hollowcube.leapfrog.review;

import net.hollowcube.ipc.obstacle.ObstacleAttempt;
import net.hollowcube.leapfrog.AttemptTimer;
import net.minestom.server.coordinate.Pos;

import java.util.UUID;

final class ObstacleRun {
    private final UUID id = UUID.randomUUID();
    private final ObstacleSlot slot;

    private final AttemptTimer totalTimer = new AttemptTimer();
    private AttemptTimer runTimer = new AttemptTimer();
    private boolean started;
    private boolean completed;
    private double progress;
    private int resets;

    ObstacleRun(ObstacleSlot slot) {
        this.slot = slot;
    }

    boolean started() {
        return started;
    }

    /// Returns whether this move completed the obstacle.
    boolean move(Pos from, Pos to, boolean onGround) {
        if (completed || from.samePoint(to)) return false;

        started = true;
        totalTimer.start();
        runTimer.start();

        if (!slot.contains(to)) return false;
        progress = Math.max(progress, slot.progress(to));
        completed = onGround && slot.isEnd(to);
        if (completed) {
            totalTimer.stop();
            runTimer.stop();
        }
        return completed;
    }

    void clientTick() {
        totalTimer.clientTick();
        runTimer.clientTick();
    }

    /// Does nothing if they have not moved since the last one, or already completed it.
    void reset() {
        if (!runTimer.running()) return;
        resets++;
        runTimer = new AttemptTimer();
    }

    ObstacleAttempt attempt(int protocolVersion) {
        return new ObstacleAttempt(
            id,
            completed ? 1 : progress,
            totalTimer.elapsedTicks(),
            completed ? runTimer.elapsedTicks() : -1,
            resets,
            protocolVersion
        );
    }
}
