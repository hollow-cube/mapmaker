package net.hollowcube.leapfrog.race;

import net.hollowcube.leapfrog.race.item.StartMatchItem;
import net.hollowcube.mapmaker.map.MapPlayer;
import net.hollowcube.mapmaker.map.PlayerState;
import net.hollowcube.mapmaker.map.util.PlayerVisibility;
import net.hollowcube.mapmaker.player.Permission;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.RelativeFlags;
import net.minestom.server.event.player.PlayerTickEndEvent;
import net.minestom.server.event.player.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;

public sealed interface RaceState extends
    PlayerState<RaceState, RaceWorld> permits RaceState.Waiting, RacingState, RaceState.Spectating {

    static void setup(RaceWorld world) {
        world.eventNode(Waiting.class)
            .addListener(PlayerTickEvent.class, event -> Waiting.handleTick(world, event));
        world.eventNode(RacingState.class)
            .addListener(PlayerTickEvent.class, event -> RacingState.handleTick(world, event))
            .addListener(
                PlayerTickEndEvent.class,
                event -> RacingState.handleClientTick(world, event)
            );
    }

    record Waiting() implements RaceState {
        @Override
        public void configurePlayer(RaceWorld world, Player player, @Nullable RaceState lastState) {
            RaceState.super.configurePlayer(world, player, lastState);
            var _ = player.teleport(
                world.course().first().spawnPoint(),
                Vec.ZERO,
                null,
                RelativeFlags.NONE
            );

            if (localPlayer(player).has(Permission.GENERIC_STAFF)) {
                world.itemRegistry().setItemStack(player, StartMatchItem.ID, 4);
            }
        }

        private static void handleTick(RaceWorld world, PlayerTickEvent event) {
            var player = event.getPlayer();
            var start = world.course().first();
            if (start.contains(player.getPosition().add(0, 1, 0))) return;

            var _ = player.teleport(start.spawnPoint(), Vec.ZERO, null, RelativeFlags.NONE);
        }
    }

    record Spectating() implements RaceState {
        @Override
        public void configurePlayer(RaceWorld world, Player player, @Nullable RaceState lastState) {
            RaceState.super.configurePlayer(world, player, lastState);
            player.setAllowFlying(true);

            var mp = (MapPlayer) player;
            mp.setVisibilityFunc(_ -> PlayerVisibility.SPECTATOR);
            mp.updateVisibility();
        }

        @Override
        public void resetPlayer(RaceWorld world, Player player, @Nullable RaceState nextState) {
            ((MapPlayer) player).setVisibilityFunc(null);
        }
    }
}
