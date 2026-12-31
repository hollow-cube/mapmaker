package net.hollowcube.leapfrog.race;

import net.hollowcube.leapfrog.Obstacle;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.block.Block;

public record Platform(int index, BlockVec origin, Type type) {

    @SuppressWarnings("ImmutableEnumChecker") // Block is immutable
    public enum Type {
        CHECKPOINT(5, 5, Block.STONE_BRICKS),
        SAFE_ZONE(9, 11, Block.LIME_CONCRETE),
        FINISH(9, 11, Block.GOLD_BLOCK),
        ;

        final int length;
        final int width;
        final Block block;

        Type(int length, int width, Block block) {
            this.length = length;
            this.width = width;
            this.block = block;
        }
    }

    public Pos spawnPoint() {
        return new Pos(minX() + 0.5, floorY(), origin.z() + Obstacle.WIDTH / 2.0, -90, 0);
    }

    /// Whether `position` is on or above the platform.
    boolean contains(Point position) {
        return position.x() >= minX()
            && position.x() <= origin.x()
            && position.y() >= floorY()
            && position.z() >= origin.z()
            && position.z() <= origin.z() + Obstacle.WIDTH;
    }

    double minX() {
        return origin.x() - type.length;
    }

    private double floorY() {
        return origin.y() + Obstacle.START_Y;
    }
}
