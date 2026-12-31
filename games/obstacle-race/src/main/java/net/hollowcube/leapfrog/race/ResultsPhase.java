package net.hollowcube.leapfrog.race;

import net.hollowcube.mapmaker.runtime.phase.Phase;
import net.minestom.server.timer.TaskSchedule;

final class ResultsPhase extends Phase {
    private final int seconds;

    ResultsPhase(int seconds) {
        this.seconds = seconds;
    }

    @Override
    protected void start() {
        int ticks = Math.max(1, seconds * 20);
        scheduler().buildTask(this::finish).delay(TaskSchedule.tick(ticks)).schedule();
    }
}
