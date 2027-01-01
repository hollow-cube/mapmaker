package net.hollowcube.leapfrog;

/// Same timing logic as parkour, probably could merge them
/// but I (matt) dont want to touch play state right now.
public final class AttemptTimer {
    private static final double MILLIS_PER_TICK = 50;

    private boolean running;
    private long startTime;
    private int clientTicks;
    private int elapsedTicks;

    public void start() {
        if (running) return;
        running = true;
        startTime = System.nanoTime() / 1_000_000;
    }

    public void clientTick() {
        if (running) clientTicks++;
    }

    public void stop() {
        elapsedTicks = elapsedTicks();
        running = false;
    }

    public int elapsedTicks() {
        if (!running) return elapsedTicks;
        long millis = System.nanoTime() / 1_000_000 - startTime;
        return Math.max((int) Math.round(millis / MILLIS_PER_TICK), clientTicks);
    }

    public boolean running() {
        return running;
    }
}
