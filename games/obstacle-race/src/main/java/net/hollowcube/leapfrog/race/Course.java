package net.hollowcube.leapfrog.race;

import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.leapfrog.ObstaclePlacer;
import net.minestom.server.coordinate.Area;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Point;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

final class Course {
    private static final BlockVec ORIGIN = new BlockVec(0, 100, 0);

    private final Instance instance;
    private final List<Platform> platforms = new ArrayList<>();
    private final List<Obstacle> obstacles = new ArrayList<>();

    Course(Instance instance) {
        this.instance = instance;
        addPlatform(ORIGIN, Platform.Type.SAFE_ZONE);
    }

    void add(Obstacle obstacle, Platform.Type end) {
        var origin = last().origin();
        ObstaclePlacer.place(instance, origin, obstacle.blocks());
        obstacles.add(obstacle);
        addPlatform(
            origin.add(obstacle.endX() + end.length, obstacle.endY() - Obstacle.START_Y, 0),
            end
        );
    }

    private void addPlatform(BlockVec origin, Platform.Type type) {
        var blocks = ObstaclePlacer.platform(
            -type.length,
            Obstacle.START_Y,
            type.length,
            type.width,
            type.block
        );
        ObstaclePlacer.place(instance, origin, blocks);

        var platform = new Platform(platforms.size(), origin, type);
        platforms.add(platform);
        if (type == Platform.Type.SAFE_ZONE) fillGate(platform, Block.BARRIER);
    }

    void openGate(Platform platform) {
        fillGate(platform, Block.AIR);
    }

    private void fillGate(Platform platform, Block block) {
        var min = platform.origin().add(-1, Obstacle.START_Y, 0);
        var max = platform.origin().add(-1, Obstacle.HEIGHT - 1, Obstacle.WIDTH - 1);
        ObstaclePlacer.fill(instance, Area.cuboid(min, max), block);
    }

    Platform first() {
        return platforms.getFirst();
    }

    /// The end of what has been built so far.
    Platform last() {
        return platforms.getLast();
    }

    Obstacle obstacleBefore(Platform platform) {
        return obstacles.get(platform.index() - 1);
    }

    Obstacle obstacleAfter(Platform platform) {
        return obstacles.get(platform.index());
    }

    @Nullable Platform after(Platform platform) {
        int next = platform.index() + 1;
        return next < platforms.size() ? platforms.get(next) : null;
    }

    /// How far through the obstacle after the platform `position` is, from 0 to 1.
    double progress(Platform from, Point position) {
        double distance = position.x() - from.origin().x();
        return Math.clamp(distance / obstacleAfter(from).endX(), 0, 1);
    }

    /// Whether `position` is somewhere between the platform and the end of the one after it. The
    /// top is open.
    boolean inBounds(Platform from, Point position) {
        var next = after(from);
        var to = next == null ? from : next;
        return position.x() >= from.minX()
            && position.x() <= to.origin().x()
            && position.y() >= from.origin().y()
            && position.z() >= ORIGIN.z()
            && position.z() <= ORIGIN.z() + Obstacle.WIDTH;
    }
}
