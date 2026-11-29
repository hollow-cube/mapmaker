package net.hollowcube.mapmaker.map.entity.impl.projectile;

import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.block.CollidableBlock;
import net.hollowcube.mapmaker.map.block.vanilla.DripleafBlock;
import net.hollowcube.mapmaker.map.entity.OwnedEntity;
import net.hollowcube.mapmaker.map.util.NbtUtil;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.BinaryTagTypes;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.minestom.server.MinecraftServer;
import net.minestom.server.collision.*;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.entity.EntityTickEvent;
import net.minestom.server.event.entity.projectile.ProjectileCollideWithBlockEvent;
import net.minestom.server.event.entity.projectile.ProjectileCollideWithEntityEvent;
import net.minestom.server.instance.Chunk;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockHandler;
import net.minestom.server.property.ServerProperties;
import net.minestom.server.utils.chunk.ChunkCache;
import net.minestom.server.utils.chunk.ChunkUtils;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;

/// Credit to [AtlasProjectiles](https://github.com/AtlasEngineCa/AtlasProjectiles/tree/main).
public abstract class AbstractProjectileEntity extends Entity implements OwnedEntity {
    public static final int MAX_LIFETIME = 20 * 60; // 1 minute

    protected final Player shooter;
    protected boolean inBlock = false;

    protected PhysicsResult previousPhysicsResult;
    protected Pos previousPosition;

    protected AbstractProjectileEntity(@NotNull EntityType type, @NotNull Player shooter) {
        super(type);
        this.shooter = shooter;
    }

    public void shoot(@NotNull Point from, double power, double spread) {
        var to = from.add(shooter.getPosition().direction());
        shoot(from, to, power, spread);
    }

    public abstract void shoot(@NotNull Point from, @NotNull Point to, double power, double spread);

    // TODO: projectiles are not MapEntity (so no read/writeData), so we just duplicate a small section of that api
    //  in future we need to allow this to reusemapentity without triggering a global save. We should maybe support
    //  any MapEntity as an ownedEntity but its a bit of a mess right now.

    @Override
    public @NonNull Key ownedEntityType() {
        return getEntityType().key();
    }

    @Override
    public @NotNull CompoundBinaryTag saveOwnedEntityData() {
        var tag = CompoundBinaryTag.builder();
        var position = getPosition();
        tag.put("Pos", NbtUtil.into(position));
        tag.put("Rotation", NbtUtil.writeRotation(position));
        var motion = getVelocity().div(ServerProperties.SERVER_TICKS_PER_SECOND.get());
        if (!motion.isZero()) tag.put("Motion", NbtUtil.into(motion));
        return tag.build();
    }

    protected void loadOwnedEntityData(@NotNull CompoundBinaryTag tag) {
        var instance = shooter.getInstance();
        if (instance == null) return; // Sanity, restore only happens with the shooter in a world

        var position = NbtUtil.readRotation(
                NbtUtil.from(tag.getList("Pos", BinaryTagTypes.DOUBLE)),
                tag.getList("Rotation", BinaryTagTypes.FLOAT));
        var motion = NbtUtil.from(tag.get("Motion"));

        setAutoViewable(false);
        setInstance(instance, position).whenComplete((result, throwable) -> {
            if (throwable != null) return;
            synchronizePosition(); // initial synchronization, same as shoot
            if (motion != null) setVelocity(motion.mul(ServerProperties.SERVER_TICKS_PER_SECOND.get()));
        });
        addViewer(shooter);
    }

    @Override
    public void tick(long time) {
        if (removed || inBlock) return;
        updatePosition(time);

        if (!callEntityCollision()) {
            callBlockCollision();
        }

        if (isActive() && getAliveTicks() > MAX_LIFETIME)
            remove();
    }

    protected PhysicsResult computePhysics(@NotNull Pos entityPosition, @NotNull Vec currentVelocity, @NotNull Block.Getter blockGetter, @NotNull Aerodynamics aerodynamics) {
        var newVelocity = updateVelocity(entityPosition, currentVelocity, blockGetter, aerodynamics, true, false, onGround, false);

        var newPhysicsResult = CollisionUtils.handlePhysics(
                blockGetter,
                this.boundingBox,
                entityPosition, newVelocity,
                previousPhysicsResult, true
        );

        previousPhysicsResult = newPhysicsResult;
        return newPhysicsResult;
    }

    @Override
    protected void movementTick() {
        this.gravityTickCount = onGround ? 0 : gravityTickCount + 1;
        if (vehicle != null) return;

        this.previousPosition = position;
        final Block.Getter chunkCache = new ChunkCache(instance, currentChunk, Block.STONE);
        PhysicsResult result = computePhysics(
                position, velocity.div(ServerProperties.SERVER_TICKS_PER_SECOND.get()),
                chunkCache, getAerodynamics());

        Chunk finalChunk = ChunkUtils.retrieve(instance, currentChunk, result.newPosition());
        if (!ChunkUtils.isLoaded(finalChunk)) return;

        onGround = result.isOnGround();

        if (!result.hasCollision()) {
            velocity = previousPhysicsResult.newVelocity().mul(ServerProperties.SERVER_TICKS_PER_SECOND.get()).mul(0.99);
        }

        refreshPosition(result.newPosition(), true, false);
        if (hasVelocity()) sendPacketToViewers(getVelocityPacket());
    }

    protected void callBlockCollision() {
        if (previousPhysicsResult.hasCollision()) {
            Block hitBlock = null;
            Point hitPoint = null;
            if (previousPhysicsResult.collisionShapes()[0] instanceof ShapeImpl) {
                hitBlock = instance.getBlock(previousPhysicsResult.collisionPoints()[0].sub(0, Vec.EPSILON, 0));
                hitPoint = previousPhysicsResult.collisionPoints()[0];
            }
            if (previousPhysicsResult.collisionShapes()[1] instanceof ShapeImpl) {
                hitBlock = instance.getBlock(previousPhysicsResult.collisionPoints()[1].sub(0, Vec.EPSILON, 0));
                hitPoint = previousPhysicsResult.collisionPoints()[1];
            }
            if (previousPhysicsResult.collisionShapes()[2] instanceof ShapeImpl) {
                hitBlock = instance.getBlock(previousPhysicsResult.collisionPoints()[2].sub(0, Vec.EPSILON, 0));
                hitPoint = previousPhysicsResult.collisionPoints()[2];
            }

            if (hitBlock == null) return;
            handleBlockCollision(hitBlock, hitPoint, previousPosition);
        }
    }

    protected void callBlockCollisionEvent(@NotNull Pos pos, Block hitBlock) {
        var e = new ProjectileCollideWithBlockEvent(this, pos, hitBlock);
        EventDispatcher.call(e);
    }

    protected boolean callEntityCollisionEvent(@NotNull Pos pos, @NotNull Entity entity) {
        ProjectileCollideWithEntityEvent e = new ProjectileCollideWithEntityEvent(this, pos, entity);
        EventDispatcher.call(e);
        if (!e.isCancelled()) {
            remove();
            return true;
        }

        return false;
    }

    protected boolean callEntityCollision() {
        return callEntityCollision(boundingBox);
    }

    protected boolean callEntityCollision(BoundingBox boundingBox) {
        if (previousPhysicsResult == null) return false;
        var diff = previousPhysicsResult.newPosition().sub(previousPosition).asVec();

        if (instance == null)
            return false;
        var collidedEntities = CollisionUtils.checkEntityCollisions(instance, boundingBox, previousPosition, diff, diff.length(),
                entity -> entity != shooter && entity != this, previousPhysicsResult);

        var arr = collidedEntities.stream().sorted().toList();
        if (!arr.isEmpty()) {
            for (var collision : arr) {
                if (handleEntityCollision(collision, previousPhysicsResult.newPosition(), previousPosition)) {
                    return true;
                }
            }
        }

        return false;
    }

    protected void updatePosition(long time) {
        if (instance == null || isRemoved() || !ChunkUtils.isLoaded(currentChunk)) return;

        movementTick();
        super.update(time);
        EventDispatcher.call(new EntityTickEvent(this));
    }

    // This should probably be part of handleBlockCollision but we dont always call it and i dont want
    // to mess with that method and this class is kinda cooked already so kinda dnc.
    protected void handlePossibleDripleafCollision(Player shooter, Block hitBlock, Point hitPos) {
        if (!(hitBlock.handler() instanceof DripleafBlock dripleaf))
            return;

        var world = MapWorld.forPlayer(shooter);
        if (world == null) return;

        dripleaf.handleProjectileCollision(new CollidableBlock.Collision(world, shooter, hitPos.asBlockVec(), hitBlock));
    }

    protected void handleBlockCollision(Block hitBlock, Point hitPos, Pos posBefore) {
        velocity = Vec.ZERO;
        setNoGravity(true);
        inBlock = true;

        // if the value is zero, it will be unlit. If the value is more than 0.01, there will be noticeable pitch change visually
        position = new Pos(hitPos.x(), hitPos.y(), hitPos.z(), posBefore.yaw(), posBefore.pitch());
        MinecraftServer.getSchedulerManager().scheduleNextTick(this::synchronizePosition); // required as in rare situations there will be a slight disagreement with the client and server on if it hit or not | also scheduling next tick so it doesn't jump to the hit position until it has actually hit

        callBlockCollisionEvent(hitPos.asPos(), hitBlock);

        BlockHandler blockHandler = hitBlock.handler();
        if (blockHandler == null) return;
        blockHandler.onTouch(new BlockHandler.Touch(hitBlock, instance, hitPos, this));
    }

    /**
     * Handle entity collision
     *
     * @param result    the entity that was hit
     * @param hitPos    the position where the entity was hit
     * @param posBefore the position before the collision
     * @return true if block collisions should be ignored (i.e. the entity was removed while handling entity collision during the same tick)
     */
    protected boolean handleEntityCollision(EntityCollisionResult result, Point hitPos, Pos posBefore) {
        return callEntityCollisionEvent(hitPos.asPos(), result.entity());
    }

    protected abstract @NotNull Vec updateVelocity(@NotNull Pos entityPosition, @NotNull Vec currentVelocity, @NotNull Block.@NotNull Getter blockGetter, @NotNull Aerodynamics aerodynamics, boolean positionChanged, boolean entityFlying, boolean entityOnGround, boolean entityNoGravity);

}
