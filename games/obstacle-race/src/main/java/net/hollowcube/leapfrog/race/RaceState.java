package net.hollowcube.leapfrog.race;

import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.leapfrog.race.item.ReturnToCheckpointItem;
import net.hollowcube.leapfrog.race.item.StartMatchItem;
import net.hollowcube.mapmaker.map.PlayerState;
import net.hollowcube.mapmaker.map.block.ghost.GhostBlockHolder;
import net.hollowcube.mapmaker.map.timer.PlayerTimers;
import net.hollowcube.mapmaker.player.Permission;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.RelativeFlags;
import net.minestom.server.event.player.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;

public sealed interface RaceState extends PlayerState<RaceState, RaceWorld> {

    static void setup(RaceWorld world) {
        world.eventNode(Waiting.class)
            .addListener(PlayerTickEvent.class, event -> Waiting.handleTick(world, event));
        world.eventNode(Racing.class)
            .addListener(PlayerTickEvent.class, event -> Racing.handleTick(world, event));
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

    final class Racing implements RaceState {
        private Platform checkpoint;

        Racing(Platform checkpoint) {
            this.checkpoint = checkpoint;
        }

        public Platform checkpoint() {
            return checkpoint;
        }

        void setCheckpoint(Platform checkpoint) {
            this.checkpoint = checkpoint;
        }

        @Override
        public void configurePlayer(RaceWorld world, Player player, @Nullable RaceState lastState) {
            RaceState.super.configurePlayer(world, player, lastState);
            player.addEffect(Obstacle.DOLPHINS_GRACE);
            world.itemRegistry().setItemStack(player, ReturnToCheckpointItem.ID, 0);
        }

        @Override
        public void resetPlayer(RaceWorld world, Player player, @Nullable RaceState nextState) {
            GhostBlockHolder.clear(player, true);
            PlayerTimers.clear(player, true);
        }

        public void returnToCheckpoint(Player player) {
            GhostBlockHolder.clear(player, true);
            PlayerTimers.clear(player, true);
            var _ = player.teleport(checkpoint.spawnPoint(), Vec.ZERO, null, RelativeFlags.NONE);
        }

        private static void handleTick(RaceWorld world, PlayerTickEvent event) {
            var player = event.getPlayer();
            if (!(world.getPlayerState(player) instanceof Racing racing)) return;

            var timers = PlayerTimers.forPlayerOptional(player);
            if (timers != null) timers.tick();

            if (!world.course().inBounds(racing.checkpoint, player.getPosition()))
                racing.returnToCheckpoint(player);
        }
    }

    record Spectating() implements RaceState {
        @Override
        public void configurePlayer(RaceWorld world, Player player, @Nullable RaceState lastState) {
            RaceState.super.configurePlayer(world, player, lastState);
            player.setAllowFlying(true);
        }
    }
}
