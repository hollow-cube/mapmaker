package net.hollowcube.leapfrog.race;

import net.hollowcube.common.hud.PlayerHud;
import net.hollowcube.mapmaker.map.event.MapPlayerJoinEvent;
import net.hollowcube.mapmaker.map.event.MapPlayerStateChangeEvent;
import net.hollowcube.mapmaker.runtime.phase.PhaseSeries;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerMoveEvent;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.timer.TaskSchedule;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;
import static net.hollowcube.mapmaker.runtime.parkour.node.CheckpointPlayerInput.CHECKPOINT_SOUND;
import static net.hollowcube.mapmaker.util.NumberUtil.formatMapPlaytime;
import static net.kyori.adventure.text.Component.translatable;

/// Steps through [CountdownPhase] and [RoundPhase] for each round.
final class MatchPhase extends PhaseSeries {
    private static final double HIDE_DISTANCE_SQR = 5 * 5;
    private static final double SHOW_DISTANCE_SQR = 6 * 6;
    private static final int WARNING_SECONDS = 10;

    private static final int FINALISTS = 2;
    private static final Duration OBSTACLE_TITLE_DURATION = Duration.ofSeconds(2);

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
    MatchPhase(
        RaceWorld world,
        int intermissionSeconds,
        int countdownSeconds,
        int lateHeartSeconds,
        List<Round> rounds
    ) {
        this.world = world;
        this.lateHeartTicks = lateHeartSeconds * 20;
        this.totalRounds = rounds.size();
        this.debugHud = new RaceDebugHud(world, this);

        for (var round : rounds) {
            var end = round == rounds.getLast() ? Platform.Type.FINISH : Platform.Type.SAFE_ZONE;
            add(new CountdownPhase(world, this, countdownSeconds, round.obstacles(), end));
            add(new RoundPhase(world, this, round));
            if (end != Platform.Type.FINISH)
                add(new IntermissionPhase(world, this, intermissionSeconds));
        }

        eventNode()
            .addListener(MapPlayerJoinEvent.class, this::handleJoin)
            .addListener(MapPlayerStateChangeEvent.class, this::handleStateChange)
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
        setViewerRule(player);
    }

    private void handleStateChange(MapPlayerStateChangeEvent event) {
        setViewerRule(event.player());
        if (isSpectating(event.player())) updateVisibility();
    }

    private void setViewerRule(Player player) {
        player.updateViewerRule(entity -> {
            if (!(entity instanceof Player other)) return true;
            if (isSpectating(player)) return true;
            if (isSpectating(other)) return false;
            if (!isParkouring(player)) return true;

            double distance = other.isViewer(player) ? HIDE_DISTANCE_SQR : SHOW_DISTANCE_SQR;
            return other.getDistanceSquared(player) > distance;
        });
    }

    private void updateVisibility() {
        for (var player : world.players()) player.updateViewerRule();
    }

    private boolean isSpectating(Player player) {
        return world.getPlayerState(player) instanceof RaceState.Spectating;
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
            if (!(world.getPlayerState(player) instanceof RacingState racing)) continue;
            if (isLate(player)) racing.tickLate(world, player, lateHeartTicks);
            if (!racing.checkpoint().equals(currentEnd)) playTimeWarning(player);
        }
    }

    private void playTimeWarning(Player player) {
        int ticks = ticksLeft(player);
        int seconds = ticks / 20;
        if (ticks % 20 != 0 || seconds < 1 || seconds > WARNING_SECONDS) return;

        float pitch = 1 + 0.15f * Math.max(0, 6 - seconds);
        player.playSound(
            Sound.sound(SoundEvent.BLOCK_NOTE_BLOCK_HAT, Sound.Source.MASTER, 1f, pitch)
        );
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
        required = isFinalNext()
            ? Math.min(remaining, FINALISTS)
            : Math.ceilDiv(remaining * next.requiredPercent(), 100);
        spotsLeft.put(end, required);
    }

    boolean isRoundOver() {
        if (currentEnd == null) return false;
        if (required > 0 && arrived() >= required) return true;
        // The final needs its finalists, so being late only costs hearts
        if (!isFinalNext()
            && world.instance().getWorldAge() >= deadlines.getOrDefault(currentEnd, 0L))
            return true;

        for (var player : world.players()) {
            if (isBehind(player)) return false;
        }
        return true;
    }

    boolean isFinalNext() {
        return round == totalRounds - 1;
    }

    /// Whether they are still racing to the end of the last round to start.
    boolean isBehind(Player player) {
        return currentEnd != null
            && world.getPlayerState(player) instanceof RacingState racing
            && racing.checkpoint().index() < currentEnd.index();
    }

    void startLastChance(int ticks) {
        deadlines.put(currentEnd, world.instance().getWorldAge() + ticks);
    }

    void eliminateBehind() {
        for (var player : world.players()) {
            if (isBehind(player) && world.getPlayerState(player) instanceof RacingState racing)
                racing.eliminate(world, player);
        }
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

        if (next.type() == Platform.Type.CHECKPOINT) {
            player.playSound(CHECKPOINT_SOUND);
            player.showTitle(
                RaceHud.title(
                    Component.text(world.course().obstacleAfter(next).name()),
                    Component.empty(),
                    OBSTACLE_TITLE_DURATION
                )
            );
        }
        if (next.type() == Platform.Type.SAFE_ZONE) {
            int spots = spotsLeft.getOrDefault(next, 0);
            spotsLeft.put(next, spots - 1);
            racing.reachSafeZone(player, spots <= 0);
            if (spots <= 0) {
                boolean lastLife = isFinalNext() && next.equals(currentEnd);
                if (lastLife) racing.setLastLife(player);
                player.sendMessage(
                    translatable(lastLife ? "obstacle_race.last_life" : "obstacle_race.fragile")
                );
            }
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
