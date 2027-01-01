package net.hollowcube.leapfrog.race;

import net.hollowcube.mapmaker.runtime.phase.Phase;
import net.minestom.server.timer.TaskSchedule;

/// Lasts until enough players have reached the end, nobody is left to reach it or the time runs out.
final class RoundPhase extends Phase {
    private final RaceWorld world;
    private final MatchPhase match;
    private final Round round;

    RoundPhase(RaceWorld world, MatchPhase match, Round round) {
        this.world = world;
        this.match = match;
        this.round = round;
    }

    @Override
    protected void start() {
        match.startRound(world.course().last(), round);
        scheduler().scheduleTask(this::tick, TaskSchedule.nextTick(), TaskSchedule.nextTick());
    }

    private void tick() {
        if (match.isRoundOver()) finish();
    }
}
