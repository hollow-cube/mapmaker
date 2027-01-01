package net.hollowcube.leapfrog.race;

import net.hollowcube.ipc.obstacle.RaceResult;
import net.hollowcube.leapfrog.AttemptRecorder;
import net.hollowcube.leapfrog.AttemptTimer;
import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.mapmaker.map.MapPlayer;
import net.hollowcube.mapmaker.map.block.ghost.GhostBlockHolder;
import net.hollowcube.mapmaker.map.timer.PlayerTimers;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.RelativeFlags;
import net.minestom.server.entity.attribute.Attribute;
import net.minestom.server.event.player.PlayerTickEndEvent;
import net.minestom.server.event.player.PlayerTickEvent;
import net.minestom.server.potion.Potion;
import net.minestom.server.potion.PotionEffect;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static net.hollowcube.mapmaker.runtime.parkour.ParkourMapWorld.PLAYER_HURT_SOUND;

public final class RacingState implements RaceState {
    private static final Potion FRAGILE_HEARTS = new Potion(
        PotionEffect.WITHER,
        0,
        Potion.INFINITE_DURATION
    );

    private final AttemptTimer raceTimer = new AttemptTimer();
    private final List<RaceResult.Attempt> attempts = new ArrayList<>();
    private AttemptRecorder recorder = new AttemptRecorder();

    private Platform checkpoint;
    private long checkpointTick;
    private int maxHearts = 10;
    private int hearts = maxHearts;
    private boolean fragile;
    private int lateTicks;

    RacingState(Platform checkpoint) {
        this.checkpoint = checkpoint;
        raceTimer.start();
        recorder.start();
    }

    public Platform checkpoint() {
        return checkpoint;
    }

    /// The world age at which they reached the checkpoint.
    long checkpointTick() {
        return checkpointTick;
    }

    void setCheckpoint(Platform checkpoint, long tick) {
        this.checkpoint = checkpoint;
        this.checkpointTick = tick;
    }

    int raceTicks() {
        return raceTimer.elapsedTicks();
    }

    /// Does nothing if they are already on one.
    void startObstacle() {
        recorder.start();
    }

    void reach(double progress) {
        if (recorder.running()) recorder.reach(progress);
    }

    /// Returns how long the obstacle took in ticks, including every fall.
    int finishObstacle(Obstacle obstacle, int courseIndex, int protocolVersion) {
        recorder.complete();
        attempts.add(
            new RaceResult.Attempt(obstacle.id(), courseIndex, recorder.attempt(protocolVersion))
        );
        int ticks = recorder.elapsedTicks();
        recorder = new AttemptRecorder();
        return ticks;
    }

    List<RaceResult.Attempt> attempts(Course course, int protocolVersion) {
        var all = new ArrayList<>(attempts);
        if (recorder.running()) {
            all.add(
                new RaceResult.Attempt(
                    course.obstacleAfter(checkpoint).id(),
                    checkpoint.index(),
                    recorder.attempt(protocolVersion)
                )
            );
        }
        return all;
    }

    int hearts() {
        return hearts;
    }

    int maxHearts() {
        return maxHearts;
    }

    boolean fragile() {
        return fragile;
    }

    @Override
    public void configurePlayer(RaceWorld world, Player player, @Nullable RaceState lastState) {
        RaceState.super.configurePlayer(world, player, lastState);
        player.addEffect(Obstacle.DOLPHINS_GRACE);
    }

    @Override
    public void resetPlayer(RaceWorld world, Player player, @Nullable RaceState nextState) {
        GhostBlockHolder.clear(player, true);
        PlayerTimers.clear(player, true);
    }

    private void returnToCheckpoint(RaceWorld world, Player player) {
        GhostBlockHolder.clear(player, true);
        PlayerTimers.clear(player, true);
        var _ = player.teleport(checkpoint.spawnPoint(), Vec.ZERO, null, RelativeFlags.NONE);

        if (recorder.running()) {
            recorder.reset();
            recorder.start();
        }
        if (fragile) loseHeart(world, player);
    }

    void reachSafeZone(Player player, boolean fragile) {
        maxHearts = Math.max(1, maxHearts - 1);
        hearts = Math.min(hearts, maxHearts);
        player.getAttribute(Attribute.MAX_HEALTH).setBaseValue(2 * maxHearts);
        sendHearts(player);

        lateTicks = 0;
        this.fragile = fragile;
        if (fragile) {
            player.addEffect(FRAGILE_HEARTS);
        } else {
            player.removeEffect(PotionEffect.WITHER);
        }
    }

    void setLastLife(Player player) {
        hearts = 1;
        sendHearts(player);
    }

    void tickLate(RaceWorld world, Player player, int ticksPerHeart) {
        lateTicks++;
        if (lateTicks % ticksPerHeart != 0) return;

        player.playSound(PLAYER_HURT_SOUND);
        loseHeart(world, player);
    }

    private void loseHeart(RaceWorld world, Player player) {
        if (hearts <= 1) {
            eliminate(world, player);
            return;
        }

        hearts--;
        sendHearts(player);
    }

    void eliminate(RaceWorld world, Player player) {
        if (hearts <= 0) return;

        hearts = 0;
        world.changePlayerState(player, new Spectating());
        world.callEvent(new PlayerEliminatedEvent(world, (MapPlayer) player));
    }

    private void sendHearts(Player player) {
        // Hacky way to avoid the camera tilt/damage tick
        player.getPlayerMeta().setHealth(2 * hearts);
        player.setHealth(2 * hearts);
    }

    static void handleTick(RaceWorld world, PlayerTickEvent event) {
        var player = event.getPlayer();
        if (!(world.getPlayerState(player) instanceof RacingState racing)) return;

        var timers = PlayerTimers.forPlayerOptional(player);
        if (timers != null) timers.tick();

        if (!world.course().inBounds(racing.checkpoint, player.getPosition()))
            racing.returnToCheckpoint(world, player);
    }

    static void handleClientTick(RaceWorld world, PlayerTickEndEvent event) {
        if (!(world.getPlayerState(event.getPlayer()) instanceof RacingState racing)) return;

        racing.raceTimer.clientTick();
        racing.recorder.clientTick();
    }
}
