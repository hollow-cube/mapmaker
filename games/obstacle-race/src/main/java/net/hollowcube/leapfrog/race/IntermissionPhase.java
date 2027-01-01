package net.hollowcube.leapfrog.race;

import net.hollowcube.mapmaker.runtime.phase.Phase;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.timer.TaskSchedule;

import java.time.Duration;

import static net.kyori.adventure.text.Component.translatable;

/// The break after a round. Before the final it is also the last chance to get in.
final class IntermissionPhase extends Phase {
    private static final Duration TITLE_DURATION = Duration.ofMillis(1250);

    private final RaceWorld world;
    private final MatchPhase match;
    private int ticksLeft;

    IntermissionPhase(RaceWorld world, MatchPhase match, int seconds) {
        this.world = world;
        this.match = match;
        this.ticksLeft = seconds * 20;
    }

    @Override
    protected void start() {
        if (match.isFinalNext()) match.startLastChance(ticksLeft);
        scheduler().scheduleTask(this::tick, TaskSchedule.nextTick(), TaskSchedule.nextTick());
    }

    private void tick() {
        if (ticksLeft <= 0) {
            if (match.isFinalNext()) match.eliminateBehind();
            finish();
            return;
        }

        if (match.isFinalNext() && ticksLeft % 20 == 0) {
            var title = RaceHud.title(
                translatable("obstacle_race.last_chance"),
                Component.text(ticksLeft / 20, NamedTextColor.RED),
                TITLE_DURATION
            );
            for (var player : world.players()) {
                if (match.isBehind(player)) player.showTitle(title);
            }
        }
        ticksLeft--;
    }
}
