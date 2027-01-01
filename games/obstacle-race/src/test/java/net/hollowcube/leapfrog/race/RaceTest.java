package net.hollowcube.leapfrog.race;

import com.google.gson.JsonObject;
import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.ipc.obstacle.*;
import net.hollowcube.ipc.player.DisplayName;
import net.hollowcube.ipc.player.PlayerStub;
import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.leapfrog.race.item.StartMatchItem;
import net.hollowcube.mapmaker.map.MockMapServer;
import net.hollowcube.mapmaker.map.block.ghost.GhostBlockHolder;
import net.hollowcube.mapmaker.map.runtime.NoopServerBridge;
import net.hollowcube.mapmaker.runtime.MapWorlds;
import net.hollowcube.mapmaker.test.AbstractMapWorldTest;
import net.hollowcube.terraform.buffer.EditBuffer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.entity.attribute.Attribute;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.player.PlayerMoveEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.instance.block.Block;
import net.minestom.server.potion.PotionEffect;
import net.minestom.testing.Env;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class RaceTest extends AbstractMapWorldTest<RaceWorld> {

    private final BlockingQueue<Player> sentToHub = new LinkedBlockingQueue<>();
    private final BlockingQueue<RaceResult> results = new LinkedBlockingQueue<>();

    @Override
    protected RaceWorld createWorld(Env env) {
        MapWorlds.initGlobalReferences();
        var server = new MockMapServer();
        server.bridge = new NoopServerBridge() {
            @Override
            public void joinHub(Player player) {
                sentToHub.add(player);
            }
        };
        return new RaceWorld(
            server,
            MapData.draft(UUID.randomUUID(), UUID.randomUUID()),
            new FakeObstacles(results)
        );
    }

    @Test
    void match_runsUntilSomeoneFinishes() throws InterruptedException {
        var course = world.course();
        var start = course.first();
        var fast = spawnTestPlayer();
        var slow = spawnTestPlayer();
        env.tick();
        assertEquals(start.spawnPoint(), fast.getPosition());

        var startItem = world.itemRegistry().getItemStack(StartMatchItem.ID, null);
        EventDispatcher.call(new PlayerUseItemEvent(fast, PlayerHand.MAIN, startItem, 0));
        awaitGate(start);
        assertEquals(start, checkpoint(fast));
        assertEquals(start, checkpoint(slow));

        var late = spawnTestPlayer();
        env.tick();
        assertInstanceOf(RaceState.Spectating.class, world.getPlayerState(late));

        var first = Objects.requireNonNull(course.after(start));
        var second = Objects.requireNonNull(course.after(first));

        // Each player has their own ice and dripleaf, which come back when they fall
        var ice = start.origin().add(10, 15, 12);
        var dripleaf = start.origin().add(12, 15, 12);
        var ghostBlocks = GhostBlockHolder.forPlayer(fast);
        moveTo(fast, ice.add(0.5, 1, 0.5).asPos(), true);
        assertEquals("1", ghostBlocks.getBlock(ice).getProperty("age"));
        moveTo(fast, dripleaf.add(0.5, 15 / 16.0, 0.5).asPos(), true);
        for (int i = 0; i < 15; i++) env.tick();
        assertEquals("partial", ghostBlocks.getBlock(dripleaf).getProperty("tilt"));
        assertTrue(slow.isViewer(fast));
        assertFalse(late.isViewer(fast));
        assertNull(GhostBlockHolder.forPlayerOptional(slow));
        moveTo(fast, start.spawnPoint().sub(0, 40, 0), false);
        assertEquals(start.spawnPoint(), fast.getPosition());
        for (int i = 0; i < 30; i++) env.tick();
        assertNull(GhostBlockHolder.forPlayerOptional(fast));

        // Racers can't see anyone close to them, unlike spectators
        assertFalse(slow.isViewer(fast));
        assertTrue(slow.isViewer(late));

        // Skipping ahead to the second checkpoint only puts them back
        moveTo(fast, second.spawnPoint(), true);
        assertEquals(start.spawnPoint(), fast.getPosition());

        // Over the platform but not on it yet
        moveTo(fast, first.spawnPoint().add(0, 1, 0), false);
        assertEquals(start, checkpoint(fast));

        // The first to the safe zone makes the cut, so falling afterwards is free
        var safeZone = course.last();
        raceTo(slow, first);
        raceTo(fast, safeZone);
        assertHearts(9, 9, fast);
        assertHearts(10, 10, slow);

        // That starts the next round, but the other one is only late once the time runs out
        awaitGate(safeZone);
        assertHearts(10, 10, slow);
        assertTrue(env.tickWhile(() -> slow.getHealth() == 20, Duration.ofSeconds(10)));
        assertEquals(first, checkpoint(slow));
        assertHearts(9, 10, slow);

        // They missed the cut, so the fall once they are there costs a heart
        raceTo(slow, safeZone);
        assertHearts(8, 9, slow);
        for (int i = 0; i < 30; i++) env.tick();
        assertHearts(8, 9, slow);

        // They fall twice more on the way, until making the next cut ends that
        var secondEnd = course.last();
        raceTo(slow, secondEnd);
        assertHearts(6, 8, slow);
        assertFalse(slow.hasEffect(PotionEffect.WITHER));
        raceTo(fast, secondEnd);
        assertHearts(8, 8, fast);
        awaitGate(secondEnd);
        assertEquals(Platform.Type.FINISH, course.last().type());

        // The first to finish ends it for everyone
        raceTo(slow, course.last());
        env.tick();
        assertInstanceOf(RaceState.Spectating.class, world.getPlayerState(slow));
        assertInstanceOf(RaceState.Spectating.class, world.getPlayerState(fast));
        assertTrue(sentToHub.isEmpty());

        // Whoever joined late wasn't in it
        var result = Objects.requireNonNull(results.poll(5, TimeUnit.SECONDS));
        assertEquals(2, result.players().size());
        var won = playerResult(result, slow);
        assertEquals(1, won.place());
        assertTrue(won.attempts().stream().allMatch(it -> it.attempt().completed()));
        assertEquals(
            List.of(0, 1, 2, 3, 4, 5, 6, 7),
            won.attempts().stream().map(RaceResult.Attempt::courseIndex).toList()
        );
        var raced = playerResult(result, fast);
        assertEquals(2, raced.place());
        assertEquals(2, raced.attempts().getFirst().attempt().resets());
        assertEquals(7, raced.attempts().size());
        assertFalse(raced.attempts().getLast().attempt().completed());

        for (int i = 0; i < 40; i++) env.tick();
        var sent = new HashSet<Player>();
        for (int i = 0; i < 3; i++) sent.add(sentToHub.poll(5, TimeUnit.SECONDS));
        assertEquals(Set.of(fast, slow, late), sent);
    }

    @Test
    void final_takesTwoAndWhoeverMakesTheLastChance() {
        var course = world.course();
        var start = course.first();
        var first = spawnTestPlayer();
        var second = spawnTestPlayer();
        var clutch = spawnTestPlayer();
        var slow = spawnTestPlayer();
        env.tick();

        var startItem = world.itemRegistry().getItemStack(StartMatchItem.ID, null);
        EventDispatcher.call(new PlayerUseItemEvent(first, PlayerHand.MAIN, startItem, 0));
        awaitGate(start);
        var safeZone = course.last();
        for (var player : List.of(first, second, clutch, slow)) raceTo(player, safeZone);
        awaitGate(safeZone);

        // Running out of time doesn't start the final without its finalists
        var finalStart = course.last();
        raceTo(first, finalStart);
        for (int i = 0; i < 10 * 20; i++) env.tick();
        assertEquals(finalStart, course.last());
        assertInstanceOf(RacingState.class, world.getPlayerState(slow));

        var checkpoint = Objects.requireNonNull(course.after(safeZone));
        raceTo(clutch, Objects.requireNonNull(course.after(checkpoint)));
        raceTo(second, finalStart);
        for (int i = 0; i < 5; i++) env.tick();
        moveTo(clutch, finalStart.spawnPoint(), true);
        assertHearts(1, 8, clutch);
        assertInstanceOf(RacingState.class, world.getPlayerState(slow));

        awaitGate(finalStart);
        assertInstanceOf(RaceState.Spectating.class, world.getPlayerState(slow));

        // Only the first two can fall in the final
        for (var player : List.of(first, second, clutch))
            moveTo(player, finalStart.spawnPoint().sub(0, 40, 0), false);
        env.tick();
        assertInstanceOf(RacingState.class, world.getPlayerState(first));
        assertInstanceOf(RacingState.class, world.getPlayerState(second));
        assertInstanceOf(RaceState.Spectating.class, world.getPlayerState(clutch));

        moveTo(clutch, slow.getPosition(), false);
        for (int i = 0; i < 5; i++) env.tick();
        assertTrue(clutch.isViewer(slow));
    }

    private static RaceResult.PlayerResult playerResult(RaceResult result, Player player) {
        return result.players()
            .stream()
            .filter(it -> it.playerId().equals(player.getUuid()))
            .findFirst()
            .orElseThrow();
    }

    private static void assertHearts(int hearts, int max, Player player) {
        assertEquals(2 * hearts, player.getHealth());
        assertEquals(2 * max, player.getAttributeValue(Attribute.MAX_HEALTH));
    }

    /// Goes from platform to platform, falling back to each one on the way.
    private void raceTo(Player player, Platform end) {
        while (world.getPlayerState(player) instanceof RacingState racing
            && !racing.checkpoint().equals(end)) {
            var next = Objects.requireNonNull(world.course().after(racing.checkpoint()));
            var spawnPoint = next.spawnPoint();
            assertNotEquals(Block.AIR, world.instance().getBlock(spawnPoint.sub(0, 1, 0)));
            moveTo(player, spawnPoint, true);
            if (next.type() == Platform.Type.FINISH) return;

            moveTo(player, spawnPoint.sub(0, 40, 0), false);
            assertEquals(spawnPoint, player.getPosition());
        }
    }

    private Platform checkpoint(Player player) {
        return assertInstanceOf(RacingState.class, world.getPlayerState(player)).checkpoint();
    }

    private void awaitGate(Platform safeZone) {
        var gate = safeZone.origin().add(-1, Obstacle.START_Y, 0);
        assertEquals(Block.BARRIER, world.instance().getBlock(gate));
        assertTrue(
            env.tickWhile(
                () -> world.instance().getBlock(gate) == Block.BARRIER,
                Duration.ofSeconds(10)
            )
        );
        env.tick();
    }

    private void moveTo(Player player, Pos position, boolean onGround) {
        EventDispatcher.call(new PlayerMoveEvent(player, position, onGround));
        player.refreshPosition(position);
        player.refreshOnGround(onGround);
        env.tick();
    }

    /// Every obstacle is the same 30 blocks, ending 1 higher than it starts.
    private static final class FakeObstacles implements ObstacleService {
        private final BlockingQueue<RaceResult> results;
        private final PlayerStub owner = new PlayerStub(
            UUID.randomUUID(),
            "author",
            DisplayName.of("author"),
            0,
            new JsonObject()
        );

        private FakeObstacles(BlockingQueue<RaceResult> results) {
            this.results = results;
        }

        @Override
        public void recordRace(RaceResult result) {
            results.add(result);
        }

        @Override
        public RaceLayout createRace() {
            var round = new RaceLayout.Round(
                List.of(obstacle(1), obstacle(2), obstacle(1)),
                10,
                50
            );
            var last = new RaceLayout.Round(List.of(obstacle(2), obstacle(2)), 60, 50);
            return new RaceLayout(List.of(round, round, last), 1, 1, 1, 1);
        }

        private ObstacleInfo obstacle(int id) {
            return new ObstacleInfo(id, owner, "Flat", 30, 17);
        }

        @Override
        public Blob getBlocks(List<Integer> obstacleIds) {
            assertEquals(List.of(1, 2), obstacleIds);
            var blocks = EditBuffer.builder();
            for (int x = 0; x < 30; x++) blocks.setBlockState(x, 15, 12, Block.SMOOTH_STONE);
            blocks.setBlockState(10, 15, 12, Block.BRITTLE_ICE);
            blocks.setBlockState(12, 15, 12, Block.BIG_DRIPLEAF);
            var encoded = Obstacle.encode(blocks.build());
            return Blob.of(
                ByteBuffer.allocate(encoded.length * 2).put(encoded).put(encoded).array()
            );
        }

        @Override
        public int submit(ObstacleSubmission submission, Blob blocks) {
            throw new UnsupportedOperationException();
        }

        @Override
        public @Nullable ObstacleData beginReview(UUID playerId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void completeReview(
            int obstacleId,
            UUID playerId,
            ObstacleReview review,
            @Nullable ObstacleAttempt attempt
        ) {
            throw new UnsupportedOperationException();
        }
    }
}
