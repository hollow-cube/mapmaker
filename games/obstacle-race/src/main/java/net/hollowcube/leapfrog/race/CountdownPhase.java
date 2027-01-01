package net.hollowcube.leapfrog.race;

import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.mapmaker.runtime.phase.Phase;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.timer.TaskSchedule;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;

final class CountdownPhase extends Phase {
    private static final Duration TITLE_DURATION = Duration.ofMillis(1250);

    private static final Sound COUNT_SOUND = Sound.sound(
        SoundEvent.BLOCK_NOTE_BLOCK_PLING,
        Sound.Source.MASTER,
        1f,
        1f
    );
    private static final Sound GO_SOUND = Sound.sound(
        SoundEvent.BLOCK_NOTE_BLOCK_PLING,
        Sound.Source.MASTER,
        1f,
        2f
    );

    private static final int HIDE_PLAYERS_TICKS = 3 * 20;

    private final RaceWorld world;
    private final MatchPhase match;
    private final Component firstObstacle;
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
        this.firstObstacle = Component.text(obstacles.getFirst().name());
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
            for (var player : world.players()) {
                if (!match.isBehind(player)) player.playSound(GO_SOUND);
            }
            finish();
        }

        if (ticksLeft > 0 && ticksLeft % 20 == 0) {
            var title = RaceHud.title(
                firstObstacle,
                Component.text(ticksLeft / 20),
                TITLE_DURATION
            );
            for (var player : world.players()) {
                if (match.isBehind(player)) continue;
                player.showTitle(title);
                if (ticksLeft <= 3 * 20) player.playSound(COUNT_SOUND);
            }
        }
        if (ticksLeft <= HIDE_PLAYERS_TICKS) match.hideWaitingPlayers();
        ticksLeft--;
    }
}
