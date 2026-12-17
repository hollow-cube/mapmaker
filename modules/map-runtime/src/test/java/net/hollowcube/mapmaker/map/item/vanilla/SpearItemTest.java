package net.hollowcube.mapmaker.map.item.vanilla;

import net.hollowcube.mapmaker.map.MapPlayer;
import net.hollowcube.mapmaker.map.item.handler.ItemHandler;
import net.hollowcube.mapmaker.test.AbstractMapWorldTest;
import net.hollowcube.mapmaker.test.TestMapWorld;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.testing.Env;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpearItemTest extends AbstractMapWorldTest<TestMapWorld> {
    private static final double LUNGE_2 = 0.916;

    @Override
    protected @NotNull TestMapWorld createWorld(@NotNull Env env) {
        var world = new TestMapWorld();
        world.instance().loadChunk(0, 0).join();
        return world;
    }

    @Test
    void lungeNeedsAFullChargeAndAddsToTheCurrentVelocity() {
        var player = (MapPlayer) spawnTestPlayer(new Pos(0.5, 40, 0.5, 0, 0));
        player.setItemInMainHand(SpearItem.get(2, 19));

        var before = player.getVelocity();
        stab(player);
        assertVelocity(before.add(0, 0, LUNGE_2 * 20), player.getVelocity());

        // Not charged yet, vanilla allows the stab 5 ticks early.
        for (int i = 0; i < 13; i++) env.tick();
        before = player.getVelocity();
        stab(player);
        assertEquals(before, player.getVelocity());

        env.tick();
        player.setView(180, 0);
        before = player.getVelocity();
        stab(player);
        assertVelocity(before.add(0, 0, -LUNGE_2 * 20), player.getVelocity());

        // Can't lunge while gliding, but the stab still used up the charge. Food doesn't matter.
        player.setFood(0);
        for (int i = 0; i < 19; i++) env.tick();
        player.setChestplate(ItemStack.of(Material.ELYTRA));
        player.setFlyingWithElytra(true);
        before = player.getVelocity();
        stab(player);
        assertEquals(before, player.getVelocity());
        player.setFlyingWithElytra(false);
        stab(player);
        assertEquals(before, player.getVelocity());
    }

    private static void stab(MapPlayer player) {
        var stack = player.getItemInMainHand();
        SpearItem.INSTANCE.stabbed(new ItemHandler.Click(SpearItem.INSTANCE, player, stack, PlayerHand.MAIN, null));
    }

    private static void assertVelocity(Vec expected, Vec actual) {
        assertEquals(expected.x(), actual.x(), 1e-4);
        assertEquals(expected.y(), actual.y(), 1e-4);
        assertEquals(expected.z(), actual.z(), 1e-4);
    }
}
