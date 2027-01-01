package net.hollowcube.leapfrog;

import net.hollowcube.ipc.obstacle.ObstacleAttempt;

import java.util.UUID;

public final class AttemptRecorder {
    private final UUID id = UUID.randomUUID();

    private final AttemptTimer totalTimer = new AttemptTimer();
    private AttemptTimer runTimer = new AttemptTimer();
    private boolean completed;
    private double progress;
    private int resets;

    public void start() {
        if (completed) return;
        totalTimer.start();
        runTimer.start();
    }

    public boolean running() {
        return runTimer.running();
    }

    public boolean completed() {
        return completed;
    }

    public void reach(double progress) {
        this.progress = Math.max(this.progress, progress);
    }

    public void complete() {
        completed = true;
        progress = 1;
        totalTimer.stop();
        runTimer.stop();
    }

    public void reset() {
        if (!runTimer.running()) return;
        resets++;
        runTimer = new AttemptTimer();
    }

    public void clientTick() {
        totalTimer.clientTick();
        runTimer.clientTick();
    }

    public int elapsedTicks() {
        return totalTimer.elapsedTicks();
    }

    public ObstacleAttempt attempt(int protocolVersion) {
        return new ObstacleAttempt(
            id,
            progress,
            totalTimer.elapsedTicks(),
            completed ? runTimer.elapsedTicks() : -1,
            resets,
            protocolVersion
        );
    }
}
