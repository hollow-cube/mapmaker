package net.hollowcube.leapfrog.race;

import net.hollowcube.common.hud.PlayerHud;
import net.hollowcube.common.util.ProtocolVersions;
import net.hollowcube.ipc.obstacle.RaceLayout;
import net.hollowcube.mapmaker.cosmetic.impl.victory.AbstractVictoryEffectImpl;
import net.hollowcube.mapmaker.map.event.MapPlayerJoinEvent;
import net.hollowcube.mapmaker.map.event.MapPlayerLeaveEvent;
import net.hollowcube.mapmaker.map.event.MapPlayerStateChangeEvent;
import net.hollowcube.mapmaker.runtime.phase.PhaseSeries;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerMoveEvent;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.particle.Particle;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.timer.TaskSchedule;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.*;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;
import static net.hollowcube.mapmaker.runtime.parkour.ParkourMapWorld.PLAYER_DEATH_SOUND;
import static net.hollowcube.mapmaker.runtime.parkour.node.CheckpointPlayerInput.CHECKPOINT_SOUND;
import static net.hollowcube.mapmaker.util.NumberUtil.formatMapPlaytime;
import static net.kyori.adventure.text.Component.translatable;

/// Steps through [CountdownPhase] and [RoundPhase] for each round.
final class MatchPhase extends PhaseSeries {
    private static final double HIDE_DISTANCE_SQR = 5 * 5;
    private static final double SHOW_DISTANCE_SQR = 6 * 6;
    private static final int WARNING_SECONDS = 10;

    private static final int FINALISTS = 2;
    private static final Duration ELIMINATED_TITLE_DURATION = Duration.ofSeconds(3);
    private static final Duration OBSTACLE_TITLE_DURATION = Duration.ofSeconds(2);

    private final RaceWorld world;
    private final RaceLayout layout;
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
    private @Nullable RaceRecorder recorder;
    private @Nullable Player winner;
    private int racers;
    private long lastEliminationTick = -1;

    /// @param rounds the last one ends the match
    MatchPhase(RaceWorld world, RaceLayout layout, List<Round> rounds) {
        this.world = world;
        this.layout = layout;
        this.lateHeartTicks = layout.lateHeartSeconds() * 20;
        this.totalRounds = rounds.size();
        this.debugHud = new RaceDebugHud(world, this);

        for (var round : rounds) {
            var end = round == rounds.getLast() ? Platform.Type.FINISH : Platform.Type.SAFE_ZONE;
            add(new CountdownPhase(world, this, layout.countdownSeconds(), round.obstacles(), end));
            add(new RoundPhase(world, this, round));
            if (end != Platform.Type.FINISH)
                add(new IntermissionPhase(world, this, layout.intermissionSeconds()));
        }

        eventNode()
            .addListener(MapPlayerJoinEvent.class, this::handleJoin)
            .addListener(MapPlayerLeaveEvent.class, this::handleLeave)
            .addListener(MapPlayerStateChangeEvent.class, this::handleStateChange)
            .addListener(PlayerEliminatedEvent.class, this::handleEliminated)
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
        if (recorder != null) saveResult(recorder);
        ended = true;
        updateVisibility();
        if (winner != null) AbstractVictoryEffectImpl.trigger(winner);
        for (var player : world.players()) {
            PlayerHud.forPlayer(player).removeModule(debugHud);
            if (world.getPlayerState(player) instanceof RacingState)
                world.changePlayerState(player, new RaceState.Spectating());
        }
    }

    private void saveResult(RaceRecorder recorder) {
        for (var player : world.players()) {
            if (!(world.getPlayerState(player) instanceof RacingState racing)
                || racing.hearts() <= 0)
                continue;
            recorder.add(player, racing, place(player), round);
        }
        recorder.save();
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

    int place(Player player) {
        if (!(world.getPlayerState(player) instanceof RacingState self)) return 0;

        int place = 1;
        for (var other : world.players()) {
            if (world.getPlayerState(other) instanceof RacingState racing
                && racing.hearts() > 0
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
        if (!isFinalNext() && isOutOfTime()) return true;

        for (var player : world.players()) {
            if (isBehind(player)) return false;
        }
        return true;
    }

    private boolean isOutOfTime() {
        return world.instance().getWorldAge() >= deadlines.getOrDefault(currentEnd, 0L);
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
        // The furthest behind goes first so that everyone gets the right place
        var behind = world.players()
            .stream()
            .filter(this::isBehind)
            .sorted(Comparator.comparingInt(this::place).reversed())
            .toList();
        for (var player : behind) {
            if (world.getPlayerState(player) instanceof RacingState racing)
                racing.eliminate(world, player);
        }
    }

    private void startRacing() {
        started = true;
        racers = world.players().size();
        recorder = new RaceRecorder(world, layout);
        var start = world.course().first();
        for (var player : world.players()) world.changePlayerState(player, new RacingState(start));
    }

    int countRacing() {
        int racing = 0;
        for (var player : world.players()) {
            if (world.getPlayerState(player) instanceof RacingState state && state.hearts() > 0)
                racing++;
        }
        return racing;
    }

    private void handleJoin(MapPlayerJoinEvent event) {
        addPlayer(event.player());
        if (started) world.changePlayerState(event.player(), new RaceState.Spectating());
    }

    private void handleLeave(MapPlayerLeaveEvent event) {
        var player = event.player();
        if (recorder == null
            || !(world.getPlayerState(player) instanceof RacingState racing)
            || racing.hearts() <= 0)
            return;

        recorder.add(player, racing, countRacing(), round);
    }

    private void handleEliminated(PlayerEliminatedEvent event) {
        var player = event.player();
        int left = countRacing();
        if (recorder != null && world.getPlayerState(player) instanceof RacingState racing)
            recorder.add(player, racing, left + 1, round);

        world.instance().sendMessage(
            translatable(
                "obstacle_race.eliminated",
                localPlayer(player).displayName(),
                Component.text(left)
            )
        );
        player.playSound(PLAYER_DEATH_SOUND);
        player.showTitle(
            RaceHud.title(
                translatable("obstacle_race.out"),
                translatable(
                    "obstacle_race.out.place",
                    Component.text(RaceHud.ordinal(left + 1)),
                    Component.text(racers)
                ),
                ELIMINATED_TITLE_DURATION
            )
        );
        world.instance().sendGroupedPacket(
            new ParticlePacket(
                Particle.POOF,
                false,
                true,
                player.getPosition().add(0, 1, 0),
                new Vec(0.3, 0.5, 0.3),
                0.15f,
                50
            )
        );

        // Lots of players can go at once, and the same sound stacks up
        long tick = world.instance().getWorldAge();
        if (tick == lastEliminationTick) return;
        lastEliminationTick = tick;
    }

    private void handleMove(PlayerMoveEvent event) {
        var player = event.getPlayer();
        if (!(world.getPlayerState(player) instanceof RacingState racing)) return;

        var course = world.course();
        var position = event.getNewPosition();
        var next = course.after(racing.checkpoint());
        if (next == null) return;

        if (course.inBounds(racing.checkpoint(), position))
            racing.reach(course.progress(racing.checkpoint(), position));
        if (!event.isOnGround() || !next.contains(position)) return;

        var obstacle = course.obstacleBefore(next);
        int ticks = racing.finishObstacle(
            obstacle,
            next.index() - 1,
            ProtocolVersions.getProtocolVersion(player)
        );
        racing.setCheckpoint(next, world.instance().getWorldAge());
        player.sendMessage(
            translatable(
                "obstacle_race.obstacle_finished",
                Component.text(obstacle.name()),
                Component.text(formatMapPlaytime(ticks * 50L, true))
            )
        );
        if (!next.equals(currentEnd)) racing.startObstacle();

        if (next.type() == Platform.Type.CHECKPOINT) {
            player.playSound(CHECKPOINT_SOUND);
            player.showTitle(
                RaceHud.title(
                    Component.text(course.obstacleAfter(next).name()),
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
        if (next.type() != Platform.Type.FINISH || winner != null) return;

        winner = player;
        world.instance().sendMessage(
            translatable(
                "obstacle_race.won",
                localPlayer(player).displayName(),
                Component.text(formatMapPlaytime(racing.raceTicks() * 50L, true))
            )
        );
        finish();
    }
}
