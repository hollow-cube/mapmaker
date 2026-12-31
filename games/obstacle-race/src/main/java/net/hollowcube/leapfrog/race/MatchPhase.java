package net.hollowcube.leapfrog.race;

import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.mapmaker.map.MapPlayer;
import net.hollowcube.mapmaker.map.event.MapPlayerJoinEvent;
import net.hollowcube.mapmaker.runtime.phase.PhaseSeries;
import net.hollowcube.mapmaker.util.NumberUtil;
import net.kyori.adventure.text.Component;
import net.minestom.server.event.player.PlayerMoveEvent;
import net.minestom.server.timer.TaskSchedule;

import java.util.List;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;
import static net.kyori.adventure.text.Component.translatable;

/// Steps through [CountdownPhase] and [RoundPhase] for each round.
final class MatchPhase extends PhaseSeries {
    private final RaceWorld world;

    private boolean started;
    private long startTick;
    private int finished;

    /// @param rounds the obstacles of each round, the last one ends the match
    MatchPhase(RaceWorld world, int countdownSeconds, List<List<Obstacle>> rounds) {
        this.world = world;

        for (var round : rounds) {
            var end = round == rounds.getLast() ? Platform.Type.FINISH : Platform.Type.SAFE_ZONE;
            add(new CountdownPhase(world, countdownSeconds, round, end));
            add(new RoundPhase(world, this));
        }

        eventNode()
            .addListener(MapPlayerJoinEvent.class, this::handleJoin)
            .addListener(PlayerMoveEvent.class, this::handleMove);
    }

    @Override
    protected void start() {
        super.start();
        scheduler().scheduleTask(
            () -> {
                if (started && !isAnyoneRacing()) finish();
            },
            TaskSchedule.nextTick(),
            TaskSchedule.nextTick()
        );
    }

    /// Does nothing after the first round, everyone is already racing or spectating by then.
    void startRacing() {
        if (started) return;

        started = true;
        startTick = world.instance().getWorldAge();
        var start = world.course().first();
        for (var player : world.players())
            world.changePlayerState(player, new RaceState.Racing(start));
    }

    private boolean isAnyoneRacing() {
        for (var player : world.players()) {
            if (world.getPlayerState(player) instanceof RaceState.Racing) return true;
        }
        return false;
    }

    private void handleJoin(MapPlayerJoinEvent event) {
        if (started) world.changePlayerState(event.player(), new RaceState.Spectating());
    }

    private void handleMove(PlayerMoveEvent event) {
        var player = event.getPlayer();
        if (!(world.getPlayerState(player) instanceof RaceState.Racing racing)) return;
        if (!event.isOnGround()) return;

        var next = world.course().after(racing.checkpoint());
        if (next == null || !next.contains(event.getNewPosition())) return;

        racing.setCheckpoint(next);
        world.callEvent(new PlatformReachedEvent(world, (MapPlayer) player, next));
        if (next.type() != Platform.Type.FINISH) return;

        finished++;
        long millis = (world.instance().getWorldAge() - startTick) * 50;
        world.instance().sendMessage(
            translatable(
                "obstacle_race.finished",
                localPlayer(player).displayName(),
                Component.text(finished),
                Component.text(NumberUtil.formatDuration(millis).trim())
            )
        );
        world.changePlayerState(player, new RaceState.Spectating());
    }
}
