package net.hollowcube.mapmaker.map.block.vanilla;

import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.block.ghost.GhostBlockHolder;
import net.hollowcube.mapmaker.map.timer.PlayerTimer;
import net.hollowcube.mapmaker.map.timer.PlayerTimers;
import net.kyori.adventure.sound.Sound;
import net.minestom.server.codec.Codec;
import net.minestom.server.codec.StructCodec;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Point;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;
import net.minestom.server.network.packet.server.play.WorldEventPacket;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.worldevent.WorldEvent;
import org.jetbrains.annotations.Nullable;

/// Brittle ice breaking logic. Unfortunately the trigger is implemented in MapPlayer which is kinda gross but
/// i guess we will survive.
public final class BrittleIceBlock {
    private static final int CRACK_COOLDOWN = 24;
    private static final int MAX_AGE = 3;

    public static void stepOn(MapWorld world, Player player, BlockVec blockPosition) {
        if (!world.shouldTriggerTimedBlocks(player)) return;

        var timers = PlayerTimers.forPlayer(player);
        if (timers.get(blockPosition) != null) return;
        var ghostBlocks = GhostBlockHolder.forPlayer(player);
        var block = ghostBlocks.getBlock(blockPosition);
        if (block.id() != Block.BRITTLE_ICE.id()) return;

        if (crack(player, ghostBlocks, blockPosition, block)) {
            for (var face : BlockFace.values()) {
                var neighbourPosition = blockPosition.relative(face);
                var neighbour = ghostBlocks.getBlock(neighbourPosition);
                if (neighbour.id() == Block.BRITTLE_ICE.id() && !crack(player, ghostBlocks, neighbourPosition, neighbour))
                    timers.start(new Cooldown(neighbourPosition), CRACK_COOLDOWN, false);
            }
        }

        timers.start(new Cooldown(blockPosition), CRACK_COOLDOWN, false);
    }

    /// Returns true if the ice broke.
    private static boolean crack(Player player, GhostBlockHolder ghostBlocks, Point blockPosition, Block block) {
        int age = Integer.parseInt(block.getProperty("age"));
        if (age < MAX_AGE) {
            ghostBlocks.setBlock(blockPosition, block.withProperty("age", String.valueOf(age + 1)));
            player.playSound(
                Sound.sound(SoundEvent.BLOCK_BRITTLE_ICE_CRACK, Sound.Source.BLOCK, 1f, 1f),
                blockPosition.add(0.5)
            );
            if (age == 0)
                player.sendPacket(new WorldEventPacket(WorldEvent.PARTICLES_DESTROY_BLOCK.id(), blockPosition, block.stateId(), false));
            return false;
        }

        ghostBlocks.setBlock(blockPosition, Block.AIR);
        player.sendPacket(new WorldEventPacket(WorldEvent.PARTICLES_AND_SOUND_DESTROY_BLOCK.id(), blockPosition, block.stateId(), false));
        return true;
    }

    /// If present the ice is on cooldown and cant break again yet
    public record Cooldown(BlockVec position) implements PlayerTimer.GhostBlock {

        public static final StructCodec<? extends PlayerTimer> CODEC = StructCodec.struct(
                "position", Codec.BLOCK_POSITION.transform(Point::asBlockVec, pos -> pos), Cooldown::position,
                Cooldown::new
        );

        @Override
        public StructCodec<? extends PlayerTimer> codec() {
            return CODEC;
        }

        @Override
        public PlayerTimer.@Nullable Next run(Player player) {
            return null;
        }
    }

    private BrittleIceBlock() {
    }
}
