package net.hollowcube.mapmaker.map.block;

import net.hollowcube.mapmaker.map.block.ghost.GhostBlockHolder;
import net.hollowcube.mapmaker.map.timer.PlayerTimers;
import net.hollowcube.mapmaker.map.block.vanilla.DripleafBlock;
import net.hollowcube.mapmaker.runtime.PlayState;
import net.hollowcube.mapmaker.test.AbstractMapWorldTest;
import net.hollowcube.mapmaker.test.TestMapWorld;
import net.minestom.server.codec.Transcoder;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.block.Block;
import net.minestom.testing.Env;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DripleafTest extends AbstractMapWorldTest<TestMapWorld> {
    private static final BlockVec LEAF = new BlockVec(5, 39, 5);

    @Override
    protected @NotNull TestMapWorld createWorld(@NotNull Env env) {
        var world = new TestMapWorld();
        world.setTriggersTimedBlocks(true);
        world.instance().loadChunk(0, 0).join();
        return world;
    }

    @Test
    void tiltRunsOnTicksAndResumesFromASavedStateWithItsRemainingDelay() {
        world.instance().setBlock(LEAF, Block.BIG_DRIPLEAF);
        var player = spawnTestPlayer(new Pos(5.5, 40, 5.5));
        var ghostBlocks = GhostBlockHolder.forPlayer(player);
        timers = PlayerTimers.forPlayer(player);

        DripleafBlock.INSTANCE.createTrigger(LEAF, Block.BIG_DRIPLEAF).onEnter(world, player);
        assertEquals("unstable", tilt(ghostBlocks));
        assertEquals(10, ticksWhile(() -> "unstable".equals(tilt(ghostBlocks))));
        assertEquals("partial", tilt(ghostBlocks));
        for (int i = 0; i < 4; i++) timers.tick();

        var leftState = new PlayState();
        leftState.setGhostBlocks(ghostBlocks.save());
        leftState.setTimers(timers.snapshot());
        var rejoinedState = PlayState.CODEC.decode(Transcoder.JSON, PlayState.CODEC.encode(Transcoder.JSON, leftState).orElseThrow())
            .orElseThrow();

        ghostBlocks.load(Map.of());
        timers.clear();
        for (int i = 0; i < 50; i++) timers.tick();
        assertEquals(Block.BIG_DRIPLEAF, ghostBlocks.getBlock(LEAF));

        ghostBlocks.load(rejoinedState.ghostBlocks());
        timers.load(rejoinedState.timers());
        assertEquals("partial", tilt(ghostBlocks));
        assertEquals(6, ticksWhile(() -> "partial".equals(tilt(ghostBlocks))));
        assertEquals(100, ticksWhile(() -> "full".equals(tilt(ghostBlocks))));
        assertEquals(Block.BIG_DRIPLEAF, ghostBlocks.getBlock(LEAF));
        assertEquals(Map.of(), ghostBlocks.save());
    }

    @Test
    void arrowHitDropsTheLeafStraightToFullTilt() {
        world.instance().setBlock(LEAF, Block.BIG_DRIPLEAF);
        var player = spawnTestPlayer(new Pos(5.5, 40, 5.5));
        var ghostBlocks = GhostBlockHolder.forPlayer(player);
        timers = PlayerTimers.forPlayer(player);

        DripleafBlock.INSTANCE.createTrigger(LEAF, Block.BIG_DRIPLEAF).onEnter(world, player);
        DripleafBlock.INSTANCE.handleProjectileCollision(new CollidableBlock.Collision(world, player, LEAF, Block.BIG_DRIPLEAF));
        assertEquals("full", tilt(ghostBlocks));
        assertEquals(100, ticksWhile(() -> "full".equals(tilt(ghostBlocks))));
        assertEquals(Map.of(), ghostBlocks.save());
    }

    private PlayerTimers timers;

    private static String tilt(GhostBlockHolder ghostBlocks) {
        return ghostBlocks.getBlock(LEAF).getProperty("tilt");
    }

    private int ticksWhile(BooleanSupplier condition) {
        int ticks = 0;
        while (condition.getAsBoolean()) {
            timers.tick();
            if (++ticks > 1000) throw new AssertionError("condition never changed");
        }
        return ticks;
    }
}
