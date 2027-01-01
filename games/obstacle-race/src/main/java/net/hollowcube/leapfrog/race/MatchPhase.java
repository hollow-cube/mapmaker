package net.hollowcube.leapfrog.race;

import net.hollowcube.common.hud.PlayerHud;
import net.hollowcube.mapmaker.map.MapPlayer;
import net.hollowcube.mapmaker.map.event.MapPlayerJoinEvent;
import net.hollowcube.mapmaker.map.util.PlayerVisibility;
import net.hollowcube.mapmaker.runtime.phase.PhaseSeries;
import net.kyori.adventure.text.Component;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerMoveEvent;
import net.minestom.server.timer.TaskSchedule;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;
import static net.hollowcube.mapmaker.util.NumberUtil.formatMapPlaytime;
import static net.kyori.adventure.text.Component.translatable;

/// Steps through [CountdownPhase] and [RoundPhase] for each round.
final class MatchPhase extends PhaseSeries {
    private static final double HIDE_DISTANCE_SQR = 5 * 5;

    private final RaceWorld world;
    private final int lateHeartTicks;
    private final int totalRounds;
    private final RaceDebugHud debugHud;

    /// How many more players can reach each safe zone before hearts become fragile.
    private final Map<Platform, Integer> spotsLeft = new HashMap<>();
    /// The world age after which players are late to each round's end, in order.
    private final Map<Platform, Long> deadlines = new LinkedHashMap<>();

    /// The end of the last round to start. Players there are waiting for the next one.
    private @Nullable Platform currentEnd;
    private int round;
    private int required;
    private boolean hideWaiting;

    private boolean started, ended;
    private int finished;

    /// @param rounds the last one ends the match
    MatchPhase(RaceWorld world, int countdownSeconds, int lateHeartSeconds, List<Round> rounds) {
        this.world = world;
        this.lateHeartTicks = lateHeartSeconds * 20;
        this.totalRounds = rounds.size();
        this.debugHud = new RaceDebugHud(world, this);

        for (var round : rounds) {
            var end = round == rounds.getLast() ? Platform.Type.FINISH : Platform.Type.SAFE_ZONE;
            add(new CountdownPhase(world, this, countdownSeconds, round.obstacles(), end));
            add(new RoundPhase(world, this, round));
        }

        eventNode()
            .addListener(MapPlayerJoinEvent.class, this::handleJoin)
            .addListener(PlayerMoveEvent.class, this::handleMove);
    }

    @Override
    protected void start() {
        super.start();
        for (var player : world.players()) addPlayer(player);
        scheduler().scheduleTask(this::tick, TaskSchedule.nextTick(), TaskSchedule.nextTick());
        scheduler().scheduleTask(
            this::updateVisibility,
            TaskSchedule.nextTick(),
            TaskSchedule.tick(5)
        );
    }

    private void addPlayer(Player player) {
        PlayerHud.forPlayer(player).addModule(debugHud);
        ((MapPlayer) player)
            .setVisibilityFunc(
                viewer -> isParkouring(viewer)
                        && viewer.getDistanceSquared(player) <= HIDE_DISTANCE_SQR
                    ? PlayerVisibility.INVISIBLE
                    : PlayerVisibility.VISIBLE
            );
    }

    private void updateVisibility() {
        for (var player : world.players()) {
            ((MapPlayer) player).updateVisibility();
        }
    }

    private boolean isParkouring(Player player) {
        if (ended) return false;
        return switch (world.getPlayerState(player)) {
            case RacingState racing -> hideWaiting || !racing.checkpoint().equals(currentEnd);
            case RaceState.Waiting _ -> hideWaiting;
            case RaceState.Spectating _ -> false;
            case null -> false;
        };
    }

    void hideWaitingPlayers() {
        hideWaiting = true;
    }

    @Override
    protected void end() {
        super.end();
        ended = true;
        updateVisibility();
        for (var player : world.players()) {
            PlayerHud.forPlayer(player).removeModule(debugHud);
            if (world.getPlayerState(player) instanceof RacingState)
                world.changePlayerState(player, new RaceState.Spectating());
        }
    }

    private void tick() {
        if (!started) return;
        if (countRacing() == 0) {
            finish();
            return;
        }

        for (var player : world.players()) {
            if (world.getPlayerState(player) instanceof RacingState racing && isLate(player))
                racing.tickLate(world, player, lateHeartTicks);
        }
    }

    int round() {
        return round;
    }

    int totalRounds() {
        return totalRounds;
    }

    int ticksLeft(Player player) {
        int checkpoint = world.getPlayerState(player) instanceof RacingState racing
            ? racing.checkpoint().index()
            : -1;
        for (var entry : deadlines.entrySet()) {
            boolean ahead = checkpoint >= 0 && entry.getKey().index() > checkpoint;
            if (ahead || entry.getKey().equals(currentEnd))
                return (int) Math.max(0, entry.getValue() - world.instance().getWorldAge());
        }
        return 0;
    }

    int required() {
        return required;
    }

    int arrived() {
        return currentEnd == null ? 0 : required - spotsLeft.getOrDefault(currentEnd, 0);
    }

    boolean isLate(Player player) {
        return world.getPlayerState(player) instanceof RacingState racing
            && !racing.checkpoint().equals(currentEnd)
            && !deadlines.isEmpty()
            && ticksLeft(player) == 0;
    }

    int place(RacingState self, Player player) {
        int place = finished + 1;
        for (var other : world.players()) {
            if (world.getPlayerState(other) instanceof RacingState racing
                && isAhead(racing, other, self, player))
                place++;
        }
        return place;
    }

    private static boolean isAhead(
        RacingState racing,
        Player player,
        RacingState other,
        Player otherPlayer
    ) {
        int platform = Integer.compare(racing.checkpoint().index(), other.checkpoint().index());
        if (platform != 0) return platform > 0;

        int edge = racing.checkpoint().origin().blockX();
        int distance = Double.compare(
            Math.max(edge, player.getPosition().x()),
            Math.max(edge, otherPlayer.getPosition().x())
        );
        if (distance != 0) return distance > 0;
        return racing.checkpointTick() < other.checkpointTick();
    }

    void startRound(Platform end, Round next) {
        currentEnd = end;
        hideWaiting = false;
        round++;
        deadlines.put(end, world.instance().getWorldAge() + next.seconds() * 20L);
        if (!started) startRacing();
        for (var player : world.players()) {
            if (world.getPlayerState(player) instanceof RacingState racing) racing.startObstacle();
        }

        required = 0;
        if (end.type() != Platform.Type.SAFE_ZONE) return;

        int remaining = 0;
        for (var player : world.players()) {
            if (!(world.getPlayerState(player) instanceof RaceState.Spectating)) remaining++;
        }
        required = Math.ceilDiv(remaining * next.requiredPercent(), 100);
        spotsLeft.put(end, required);
    }

    boolean isRoundOver() {
        if (currentEnd == null) return false;
        if (required > 0 && arrived() >= required) return true;
        if (world.instance().getWorldAge() >= deadlines.getOrDefault(currentEnd, 0L)) return true;

        for (var player : world.players()) {
            if (world.getPlayerState(player) instanceof RacingState racing
                && racing.checkpoint().index() < currentEnd.index())
                return false;
        }
        return true;
    }

    private void startRacing() {
        started = true;
        var start = world.course().first();
        for (var player : world.players()) world.changePlayerState(player, new RacingState(start));
    }

    int countRacing() {
        int racing = 0;
        for (var player : world.players()) {
            if (world.getPlayerState(player) instanceof RacingState) racing++;
        }
        return racing;
    }

    private void handleJoin(MapPlayerJoinEvent event) {
        addPlayer(event.player());
        if (started) world.changePlayerState(event.player(), new RaceState.Spectating());
    }

    private void handleMove(PlayerMoveEvent event) {
        var player = event.getPlayer();
        if (!(world.getPlayerState(player) instanceof RacingState racing)) return;
        if (!event.isOnGround()) return;

        var next = world.course().after(racing.checkpoint());
        if (next == null || !next.contains(event.getNewPosition())) return;

        racing.setCheckpoint(next, world.instance().getWorldAge());
        player.sendMessage(
            translatable(
                "obstacle_race.obstacle_finished",
                Component.text(world.course().obstacleBefore(next).name()),
                Component.text(formatMapPlaytime(racing.finishObstacle() * 50L, true))
            )
        );
        if (!next.equals(currentEnd)) racing.startObstacle();

        if (next.type() == Platform.Type.SAFE_ZONE) {
            int spots = spotsLeft.getOrDefault(next, 0);
            spotsLeft.put(next, spots - 1);
            racing.reachSafeZone(player, spots <= 0);
        }
        if (next.type() != Platform.Type.FINISH) return;

        finished++;
        world.instance().sendMessage(
            translatable(
                "obstacle_race.finished",
                localPlayer(player).displayName(),
                Component.text(finished),
                Component.text(formatMapPlaytime(racing.raceTicks() * 50L, true))
            )
        );
        world.changePlayerState(player, new RaceState.Spectating());
    }
}
