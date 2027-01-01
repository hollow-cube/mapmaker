package net.hollowcube.leapfrog.review;

import net.hollowcube.ipc.obstacle.ObstacleAttempt;
import net.hollowcube.leapfrog.AttemptRecorder;
import net.minestom.server.coordinate.Pos;

final class ObstacleRun {
    private final ObstacleSlot slot;
    private final AttemptRecorder recorder = new AttemptRecorder();
    private boolean started;

    ObstacleRun(ObstacleSlot slot) {
        this.slot = slot;
    }

    boolean started() {
        return started;
    }

    /// Returns whether this move completed the obstacle.
    boolean move(Pos from, Pos to, boolean onGround) {
        if (recorder.completed() || from.samePoint(to)) return false;

        started = true;
        recorder.start();

        if (!slot.contains(to)) return false;
        recorder.reach(slot.progress(to));
        if (!onGround || !slot.isEnd(to)) return false;

        recorder.complete();
        return true;
    }

    void clientTick() {
        recorder.clientTick();
    }

    void reset() {
        recorder.reset();
    }

    ObstacleAttempt attempt(int protocolVersion) {
        return recorder.attempt(protocolVersion);
    }
}
