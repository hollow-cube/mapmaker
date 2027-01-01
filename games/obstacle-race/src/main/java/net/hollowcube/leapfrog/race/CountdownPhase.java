package net.hollowcube.leapfrog.race;

import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.mapmaker.runtime.phase.Phase;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import net.minestom.server.entity.Player;
import net.minestom.server.timer.TaskSchedule;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;

final class CountdownPhase extends Phase {
    private static final Title.Times TIMES = Title.Times.times(
        Duration.ZERO,
        Duration.ofSeconds(1),
        Duration.ofMillis(250)
    );

    private static final int HIDE_PLAYERS_TICKS = 3 * 20;

    private final RaceWorld world;
    private final MatchPhase match;
    private final Queue<Obstacle> remaining;
    private final Platform.Type end;
    private @Nullable Platform gate;
    private int ticksLeft;

    /// @param end the platform the round ends with
    CountdownPhase(
        RaceWorld world,
        MatchPhase match,
        int seconds,
        List<Obstacle> obstacles,
        Platform.Type end
    ) {
        this.world = world;
        this.match = match;
        this.remaining = new ArrayDeque<>(obstacles);
        this.end = end;
        this.ticksLeft = seconds * 20;
    }

    @Override
    protected void start() {
        gate = world.course().last();
        scheduler().scheduleTask(this::tick, TaskSchedule.nextTick(), TaskSchedule.nextTick());
    }

    private void tick() {
        if (gate == null) return;

        var obstacle = remaining.poll();
        if (obstacle != null) {
            world.course().add(obstacle, remaining.isEmpty() ? end : Platform.Type.CHECKPOINT);
        } else if (ticksLeft <= 0) {
            world.course().openGate(gate);
            finish();
        }

        if (ticksLeft > 0 && ticksLeft % 20 == 0) {
            var title = Title.title(Component.text(ticksLeft / 20), Component.empty(), TIMES);
            for (var player : world.players()) {
                if (!isBehind(player, gate)) player.showTitle(title);
            }
        }
        if (ticksLeft <= HIDE_PLAYERS_TICKS) match.hideWaitingPlayers();
        ticksLeft--;
    }

    private boolean isBehind(Player player, Platform gate) {
        return world.getPlayerState(player) instanceof RacingState racing
            && racing.checkpoint().index() < gate.index();
    }
}
