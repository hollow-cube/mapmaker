package net.hollowcube.mapmaker.map.block.vanilla;

import net.hollowcube.mapmaker.map.block.CollidableBlock;
import net.hollowcube.mapmaker.map.block.Trigger;
import net.hollowcube.mapmaker.map.block.ghost.GhostBlockHolder;
import net.hollowcube.mapmaker.map.timer.PlayerTimer;
import net.hollowcube.mapmaker.map.timer.PlayerTimers;
import net.kyori.adventure.key.Key;
import net.minestom.server.codec.Codec;
import net.minestom.server.codec.StructCodec;
import net.minestom.server.collision.BoundingBox;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockHandler;
import net.minestom.server.network.packet.server.play.BlockChangePacket;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

public class DripleafBlock implements BlockHandler, CollidableBlock {
    private static final Key KEY = Key.key("minecraft:dripleaf");

    private static final BoundingBox COLLISION_BOX = new BoundingBox(1, 5 / 16.0, 1, new Vec(-0.5, 11 / 16.0, -0.5));

    public static final DripleafBlock INSTANCE = new DripleafBlock();

    private DripleafBlock() {
    }

    @Override
    public Key getKey() {
        return KEY;
    }

    @Override
    public BoundingBox collisionBox() {
        return COLLISION_BOX;
    }

    @Override
    public Trigger createTrigger(BlockVec position, Block block) {
        return (world, player) -> {
            if (!world.shouldTriggerTimedBlocks(player)) return;

            startTilt(player, position, Tilt.NONE, false);
        };
    }

    public void handleProjectileCollision(Collision collision) {
        if (!collision.world().shouldTriggerTimedBlocks(collision.player())) {
            // The client predicted the hit we need to revert it to the server state
            collision.player().sendPacket(new BlockChangePacket(collision.blockPosition(), collision.block()));
            return;
        }

        // Otherwise it should immediately go to last state and reset as normal
        startTilt(collision.player(), collision.blockPosition(), Tilt.PARTIAL, true);
    }

    private static void startTilt(Player player, BlockVec position, Tilt from, boolean replace) {
        var timers = PlayerTimers.forPlayer(player);
        timers.start(new TiltTimer(position, from), 0, replace);
    }

    private enum Tilt {
        NONE(0),
        UNSTABLE(10),
        PARTIAL(10),
        FULL(100);

        private static final Tilt[] VALUES = values();
        private final int delay;

        Tilt(int delay) {
            this.delay = delay;
        }

        public Tilt next() {
            return VALUES[(ordinal() + 1) % VALUES.length];
        }
    }

    public record TiltTimer(BlockVec position, Tilt tilt) implements PlayerTimer.GhostBlock {

        public static final StructCodec<? extends PlayerTimer> CODEC = StructCodec.struct(
                "position", Codec.BLOCK_POSITION.transform(Point::asBlockVec, pos -> pos), TiltTimer::position,
                "tilt", Codec.Enum(Tilt.class), TiltTimer::tilt,
                TiltTimer::new
        );

        @Override
        public StructCodec<? extends PlayerTimer> codec() {
            return CODEC;
        }

        @Override
        public PlayerTimer.@Nullable Next run(Player player) {
            var ghostBlocks = GhostBlockHolder.forPlayer(player);
            var next = tilt.next();
            if (next == Tilt.NONE) {
                ghostBlocks.setBlock(position, null);
                return null;
            }

            var block = ghostBlocks.getBlock(position, Block.Getter.Condition.TYPE);
            ghostBlocks.setBlock(position, block.withProperty("tilt", next.name().toLowerCase(Locale.ROOT)));
            return new PlayerTimer.Next(next.delay, new TiltTimer(position, next));
        }
    }
}
