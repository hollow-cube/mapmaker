package net.hollowcube.leapfrog.review;

import com.google.gson.JsonObject;
import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.ipc.obstacle.*;
import net.hollowcube.ipc.player.DisplayName;
import net.hollowcube.ipc.player.PlayerStub;
import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.mapmaker.map.MapServer;
import net.hollowcube.mapmaker.map.block.ghost.GhostBlockHolder;
import net.hollowcube.mapmaker.map.entity.MapEntities;
import net.hollowcube.mapmaker.map.entity.impl.DisplayEntity;
import net.hollowcube.mapmaker.runtime.MapWorlds;
import net.hollowcube.mapmaker.runtime.freeform.FreeformMapWorld;
import net.hollowcube.mapmaker.runtime.freeform.FreeformState;
import net.hollowcube.mapmaker.runtime.hub.entity.NpcPlayer;
import net.hollowcube.mapmaker.test.AbstractMapWorldTest;
import net.hollowcube.terraform.buffer.EditBuffer;
import net.hollowcube.terraform.entity.EntityEdit;
import net.hollowcube.terraform.util.TypedData;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.EventFilter;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.player.PlayerCustomClickEvent;
import net.minestom.server.event.player.PlayerMoveEvent;
import net.minestom.server.event.player.PlayerTickEndEvent;
import net.minestom.server.instance.block.Block;
import net.minestom.testing.Env;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

class ObstacleReviewTest extends AbstractMapWorldTest<FreeformMapWorld> {

    private final FakeObstacles obstacles = new FakeObstacles();

    @BeforeAll
    static void initEntities() {
        MapEntities.init(EventNode.type("obstacle-review-test", EventFilter.INSTANCE));
    }

    @Override
    @SuppressWarnings("DataFlowIssue") // nothing here reaches the server
    protected FreeformMapWorld createWorld(Env env) {
        MapWorlds.initGlobalReferences();
        MapServer server = null;
        return new FreeformMapWorld(
            server,
            MapData.draft(UUID.randomUUID(), UUID.randomUUID()),
            world -> new ObstacleReviewRuntime(world, obstacles)
        );
    }

    @Test
    void attempt_countsResetsAndCompletesOnTheEndPlatform() {
        var player = spawnTestPlayer();
        var session = session(player);
        assertEquals(session.slot().start(), player.getPosition());

        env.tick();
        assertNull(session.attempt());

        // Far more client ticks than could really pass here, so that they decide the times
        moveTo(player, 20, 0, true);
        clientTicks(player, 2000);
        moveTo(player, 20, -Obstacle.START_Y - 1, false);
        assertEquals(session.slot().start(), player.getPosition());
        assertEquals(1, attempt(session).resets());
        assertEquals(20 / 50.0, attempt(session).progress(), 0.001);

        // Over the end platform but not on it yet
        moveTo(player, 51, 1, false);
        clientTicks(player, 1000);
        assertFalse(attempt(session).completed());
        moveTo(player, 51, 0, true);
        var completed = attempt(session);
        assertTrue(completed.completed());
        assertEquals(1, completed.progress());
        assertEquals(1000, completed.completionTicks());
        assertEquals(3000, completed.playtimeTicks());

        // They can fly out of the box afterwards, which does not change the result
        assertTrue(player.isAllowFlying());
        moveTo(player, 100, 1, false);
        assertNotEquals(session.slot().start(), player.getPosition());
        moveTo(player, 20, -Obstacle.START_Y - 1, false);
        assertEquals(session.slot().start(), player.getPosition());
        assertTrue(player.isAllowFlying());
        assertEquals(completed, attempt(session));

        // Going again only replaces it once completed
        session.reset();
        assertFalse(player.isAllowFlying());
        moveTo(player, 20, 0, true);
        clientTicks(player, 500);
        assertEquals(completed, attempt(session));
        moveTo(player, 51, 0, true);
        assertEquals(500, attempt(session).completionTicks());
    }

    @Test
    void spectating_discardsTheRunUntilTheyReturnToTheStart() {
        var player = spawnTestPlayer();
        var session = session(player);
        moveTo(player, 10.5, 0, true);
        assertNotNull(session.attempt());
        assertNotNull(GhostBlockHolder.forPlayerOptional(player));

        session.spectate();
        assertTrue(player.isAllowFlying());
        env.tick();
        assertNull(GhostBlockHolder.forPlayerOptional(player));
        moveTo(player, 51, 0, true);
        assertNull(session.attempt());

        session.reset();
        assertFalse(player.isAllowFlying());
        assertEquals(session.slot().start(), player.getPosition());
        moveTo(player, 51, 0, true);
        assertTrue(attempt(session).completed());

        click(player, "verdict", "ACCEPT", 1);
        await(session);
        assertFalse(player.isAllowFlying());
        assertNull(session.attempt());
    }

    @Test
    void review_savesAndMovesOnToTheNextObstacle() {
        var player = spawnTestPlayer();
        var session = session(player);
        var firstStart = session.slot().start();
        assertEquals(1, currentObstacle(session));

        click(player, "verdict", "UNKNOWN", 1);
        assertFalse(session.busy());
        click(player, "quality", "GOOD", 1);
        click(player, "quality", "UNKNOWN", 1);

        moveTo(player, 20, 0, true);
        obstacles.failing = true;
        click(player, "verdict", "ACCEPT", 1);
        await(session);
        assertEquals(1, currentObstacle(session));

        obstacles.failing = false;
        click(player, "verdict", "ACCEPT", 1);
        // The same click twice
        click(player, "verdict", "ACCEPT", 1);
        await(session);
        assertEquals(List.of("review 1 ACCEPT GOOD with attempt"), obstacles.saved);
        assertEquals(2, currentObstacle(session));
        assertNull(session.attempt());
        assertEquals(session.slot().start(), player.getPosition());
        assertEquals(Block.STONE_BRICKS, floor(session.slot().start()));
        assertEquals(Block.AIR, floor(firstStart));
        assertEquals(1, authors());
        assertEquals(1, displays());

        // Never moved, so there is no attempt to save
        click(player, "verdict", "SKIP", 2);
        await(session);
        assertEquals("review 2 SKIP UNRATED", obstacles.saved.getLast());
        assertEquals(3, currentObstacle(session));

        click(player, "verdict", "DENY", 3);
        await(session);
        assertNull(session.slot().obstacle());
        assertEquals(0, authors());
        assertEquals(0, displays());
        assertEquals(Block.STONE_BRICKS, floor(session.slot().start()));
    }

    @Test
    void rows_areClearedAndReused() {
        var first = spawnTestPlayer();
        var second = spawnTestPlayer();
        var left = session(first);
        assertEquals(0, left.row());
        assertEquals(1, session(second).row());
        assertEquals(2, authors());

        // Leaves and joins again, tests can't remove a player from the world
        world.changePlayerState(first, new FreeformState.Playing());
        assertTrue(
            env.tickWhile(() -> ReviewSession.forPlayer(first) == left, Duration.ofSeconds(10))
        );
        assertEquals(0, session(first).row());
        assertEquals(2, authors());
    }

    private static ObstacleAttempt attempt(ReviewSession session) {
        return Objects.requireNonNull(session.attempt());
    }

    private void await(ReviewSession session) {
        assertTrue(env.tickWhile(() -> session.busy(), Duration.ofSeconds(10)));
    }

    private static int currentObstacle(ReviewSession session) {
        return Objects.requireNonNull(session.slot().obstacle()).id();
    }

    /// Three flat obstacles, 50 blocks long.
    private static final class FakeObstacles implements ObstacleService {
        @Override
        public void recordRace(RaceResult result) {
            throw new UnsupportedOperationException();
        }

        final List<String> saved = new CopyOnWriteArrayList<>();
        final Set<Integer> reviewed = ConcurrentHashMap.newKeySet();
        volatile boolean failing;

        @Override
        public int submit(ObstacleSubmission submission, Blob blocks) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Blob getBlocks(List<Integer> obstacleIds) {
            throw new UnsupportedOperationException();
        }

        @Override
        public RaceLayout createRace() {
            throw new UnsupportedOperationException();
        }

        @Override
        public @Nullable ObstacleData beginReview(UUID playerId) {
            var blocks = EditBuffer.builder();
            for (int x = 0; x < 50; x++) blocks.setBlockState(x, 15, 12, Block.SMOOTH_STONE);
            blocks.setBlockState(10, 15, 12, Block.BRITTLE_ICE);
            var text = CompoundBinaryTag.builder().putString("text", "hello").build();
            blocks.addEntityEdit(
                new EntityEdit(
                    UUID.randomUUID(),
                    new Pos(5, 17, 12),
                    new TypedData("minecraft:text_display", text)
                )
            );
            for (int id = 1; id <= 3; id++) {
                if (reviewed.contains(id)) continue;
                var encoded = Blob.of(Obstacle.encode(blocks.build()));
                var owner = new PlayerStub(
                    playerId,
                    "author",
                    DisplayName.of("author"),
                    0,
                    new JsonObject()
                );
                return new ObstacleData(id, owner, "Flat " + id, encoded, 50, 16);
            }
            return null;
        }

        @Override
        public void completeReview(
            int obstacleId,
            UUID playerId,
            ObstacleReview review,
            @Nullable ObstacleAttempt attempt
        ) {
            if (failing) throw new IllegalStateException("failing");
            saved.add(
                "review " + obstacleId + " " + review.verdict() + " " + review.quality()
                    + (attempt == null ? "" : " with attempt")
            );
            reviewed.add(obstacleId);
        }
    }

    private ReviewSession session(Player player) {
        var session = ReviewSession.forPlayer(player);
        await(session);
        return session;
    }

    /// Moves to `x` within the box and `dy` above the start, for one tick.
    private void moveTo(Player player, double x, double dy, boolean onGround) {
        var start = session(player).slot().start();
        var position = start.add(x - ObstacleSlot.START.x(), dy, 0);
        EventDispatcher.call(new PlayerMoveEvent(player, position, onGround));
        player.refreshPosition(position);
        player.refreshOnGround(onGround);
        env.tick();
    }

    private static void clientTicks(Player player, int count) {
        for (int i = 0; i < count; i++) EventDispatcher.call(new PlayerTickEndEvent(player));
    }

    private long authors() {
        return world.instance().getEntities().stream().filter(NpcPlayer.class::isInstance).count();
    }

    private long displays() {
        return world.instance()
            .getEntities()
            .stream()
            .filter(DisplayEntity.Text.class::isInstance)
            .count();
    }

    private Block floor(Pos pos) {
        return world.instance().getBlock(pos.sub(0, 1, 0));
    }

    private static void click(Player player, String action, String value, int obstacleId) {
        var payload = CompoundBinaryTag.builder()
            .putString("action", action)
            .putString("value", value)
            .putInt("obstacle", obstacleId)
            .build();
        EventDispatcher.call(new PlayerCustomClickEvent(player, ReviewDialog.KEY, payload));
    }
}
