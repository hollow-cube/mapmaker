package net.hollowcube.mapmaker.map.block;

import net.hollowcube.mapmaker.map.block.ghost.GhostBlockHolder;
import net.hollowcube.mapmaker.map.timer.PlayerTimers;
import net.hollowcube.mapmaker.runtime.PlayState;
import net.hollowcube.mapmaker.test.AbstractMapWorldTest;
import net.hollowcube.mapmaker.test.TestMapWorld;
import net.minestom.server.codec.Transcoder;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.block.Block;
import net.minestom.testing.Env;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BrittleIceTest extends AbstractMapWorldTest<TestMapWorld> {
    private static final BlockVec ICE = new BlockVec(5, 39, 5);
    private static final BlockVec NEIGHBOUR = new BlockVec(6, 39, 5);
    private static final BlockVec CRACKED_NEIGHBOUR = new BlockVec(4, 39, 5);

    private Player player;
    private GhostBlockHolder ghostBlocks;
    private PlayerTimers timers;

    @Override
    protected @NotNull TestMapWorld createWorld(@NotNull Env env) {
        var world = new TestMapWorld();
        world.setTriggersTimedBlocks(true);
        world.instance().loadChunk(0, 0).join();
        return world;
    }

    @Test
    void standingCracksOncePerCooldownThenBreaksAndCracksNeighboursOnlyForThePlayer() {
        world.instance().setBlock(ICE, Block.BRITTLE_ICE);
        world.instance().setBlock(NEIGHBOUR, Block.BRITTLE_ICE);
        world.instance().setBlock(CRACKED_NEIGHBOUR, Block.BRITTLE_ICE.withProperty("age", "3"));
        standOnIce();

        tick();
        assertEquals("1", age(ICE));
        assertEquals(Block.BRITTLE_ICE, world.instance().getBlock(ICE));

        assertEquals(24, ticksWhile(() -> "1".equals(age(ICE))));
        assertEquals(48, ticksWhile(() -> ghostBlocks.getBlock(ICE).id() == Block.BRITTLE_ICE.id()));

        assertEquals(Block.AIR, ghostBlocks.getBlock(ICE));
        assertEquals("1", age(NEIGHBOUR));
        assertEquals(Block.AIR, ghostBlocks.getBlock(CRACKED_NEIGHBOUR));

        // The neighbour cracked by the break is on its own cooldown.
        assertEquals(Block.BRITTLE_ICE, world.instance().getBlock(NEIGHBOUR));
        player.teleport(new Pos(6.5, 40, 5.5)).join();
        player.refreshOnGround(true);
        assertEquals(24, ticksWhile(() -> "1".equals(age(NEIGHBOUR))));
    }

    @Test
    void crackingResumesFromASavedStateWithItsRemainingCooldown() {
        world.instance().setBlock(ICE, Block.BRITTLE_ICE);
        standOnIce();
        for (int i = 0; i < 11; i++) tick();

        var leftState = new PlayState();
        leftState.setGhostBlocks(ghostBlocks.save());
        leftState.setTimers(timers.snapshot());
        var rejoinedState = PlayState.CODEC.decode(Transcoder.JSON, PlayState.CODEC.encode(Transcoder.JSON, leftState).orElseThrow())
            .orElseThrow();

        ghostBlocks.load(Map.of());
        timers.clear();
        ghostBlocks.load(rejoinedState.ghostBlocks());
        timers.load(rejoinedState.timers());
        assertEquals("1", age(ICE));
        assertEquals(14, ticksWhile(() -> "1".equals(age(ICE))));
    }

    private void standOnIce() {
        player = spawnTestPlayer(new Pos(5.5, 40, 5.5));
        player.refreshOnGround(true);
        ghostBlocks = GhostBlockHolder.forPlayer(player);
        timers = PlayerTimers.forPlayer(player);
    }

    private String age(BlockVec position) {
        return ghostBlocks.getBlock(position).getProperty("age");
    }

    /// Timers tick before the player in a real play tick.
    private void tick() {
        timers.tick();
        env.tick();
    }

    private int ticksWhile(BooleanSupplier condition) {
        int ticks = 0;
        while (condition.getAsBoolean()) {
            tick();
            if (++ticks > 1000) throw new AssertionError("condition never changed");
        }
        return ticks;
    }
}
