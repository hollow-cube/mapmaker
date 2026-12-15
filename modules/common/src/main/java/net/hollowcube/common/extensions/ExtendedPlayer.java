package net.hollowcube.common.extensions;

import net.hollowcube.common.util.BlockUtil;
import net.hollowcube.common.util.FluidUtil;
import net.minestom.server.collision.BoundingBox;
import net.minestom.server.entity.EntityPose;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.attribute.Attribute;
import net.minestom.server.instance.block.Block;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.network.player.PlayerConnection;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

// Extension of Player that handles certain things minestom doesnt.
public class ExtendedPlayer extends Player {
    private static final BoundingBox EYE_BOX = new BoundingBox(0.01, 0.01, 0.01);

    private boolean isInWater = false;
    private boolean isInLava = false;

    public ExtendedPlayer(@NotNull PlayerConnection connection, @NotNull GameProfile profile) {
        super(connection, profile);
    }

    @Override
    public void update(long time) {
        super.update(time);

        updateBlockTouchState();
    }

    //region EXT: Touching Blocks

    public boolean isInWater() {
        return isInWater;
    }

    public boolean isInLava() {
        return isInLava;
    }

    protected void updateBlockTouchState() {
        var instance = getInstance();
        if (instance == null) return;

        var result = FluidUtil.scan(instance, getBoundingBox(), getPosition());
        isInWater = result.inWater();
        isInLava = result.inLava();
        updateSwimming(instance);

        var meta = this.getPlayerMeta();
        var ticks = meta.getTickFrozen();
        if (result.inPowderSnow()) {
            if (ticks < 140) {
                meta.setTickFrozen(Math.min(ticks + 1, 140));
            }
        } else if (ticks > 0) {
            meta.setTickFrozen(Math.max(ticks - 2, 0));
        }
    }

    /// `Player#updateSwimming`. The client decides this for itself, but the server's pose (and so what viewers see)
    /// follows the flag.
    private void updateSwimming(@NotNull Block.Getter instance) {
        var meta = getEntityMeta();
        boolean swimming;
        if (isFlying() || getVehicle() != null || !isSprinting()) {
            swimming = false;
        } else if (meta.isSwimming()) {
            swimming = isInWater;
        } else {
            var feet = instance.getBlock(getPosition(), Block.Getter.Condition.TYPE);
            swimming = (feet.id() == Block.WATER.id() || BlockUtil.isWaterlogged(feet))
                && FluidUtil.scan(instance, EYE_BOX, getPosition().add(0, getEyeHeight(), 0)).inWater();
        }
        if (swimming != meta.isSwimming()) meta.setSwimming(swimming);
    }

    //endregion

    // region Bounding Box Scaling
    // Notes: This does not handle all bounding boxes due to some of them just not handling poses anyway.

    @Override
    public @NotNull BoundingBox getBoundingBox() {
        return this.getBoundingBox(this.getPose());
    }

    public BoundingBox getBoundingBox(@NotNull EntityPose pose) {
        if (pose == EntityPose.SLEEPING) return BoundingBox.fromPose(pose); // Vanilla doesnt scale sleeping box
        var box = Objects.requireNonNullElse(BoundingBox.fromPose(pose), this.boundingBox);
        var scale = this.getAttributeValue(Attribute.SCALE);
        return scale == 1.0 ? box : new BoundingBox(box.width() * scale, box.height() * scale, box.depth() * scale);
    }
    // endregion
}
