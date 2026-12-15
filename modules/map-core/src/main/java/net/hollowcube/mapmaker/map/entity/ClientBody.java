package net.hollowcube.mapmaker.map.entity;

import it.unimi.dsi.fastutil.objects.Object2FloatOpenHashMap;
import net.hollowcube.common.math.MathUtil;
import net.hollowcube.common.util.FluidUtil;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityPose;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.attribute.Attribute;
import net.minestom.server.potion.PotionEffect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/// A version of the interpolated body positioning the client does (but per viewer and on the server).
@NotNullByDefault
public final class ClientBody {
    private static final int SWING_TICKS = 6;

    private final Player player;

    private float selfYaw;
    private final Object2FloatOpenHashMap<Player> viewerYaws = new Object2FloatOpenHashMap<>();
    private @Nullable Pos lastPosition;
    private int swingTicks;
    private float swimAmount;

    public ClientBody(Player player) {
        this.player = player;
    }

    public float selfYaw() {
        return selfYaw;
    }

    public float yaw(Player viewer) {
        return viewerYaws.computeIfAbsent(viewer, _ -> player.getPosition().yaw());
    }

    public Set<Player> viewers() {
        return viewerYaws.keySet();
    }

    /// The pose everyone agrees on, with a body yaw of 0.
    public BodyPose pose() {
        var position = player.getPosition();
        boolean inWater = swimAmount > 0 && player.getInstance() != null
            && FluidUtil.scan(player.getInstance(), player.getBoundingBox(), position).inWater();
        // Pitch only moves the body while swimming; zeroed elsewhere so looking around changes nothing.
        float pitch = inWater ? position.pitch() : 0;
        boolean hidden = player.isInvisible() || player.hasEffect(PotionEffect.INVISIBILITY)
            || player.getGameMode() == GameMode.SPECTATOR;
        double scale = player.getAttributeValue(Attribute.SCALE);
        return new BodyPose(player.getPose(), 0, pitch, scale, player.getBoundingBox().height(),
            player.getEyeHeight() * scale, inWater, swimAmount, hidden);
    }

    public void addViewer(Player viewer) {
        viewerYaws.put(viewer, player.getPosition().yaw());
    }

    public void removeViewer(Player viewer) {
        viewerYaws.removeFloat(viewer);
    }

    /// The wearer's client starts a new body on respawn or a dimension change.
    public void resetSelf() {
        selfYaw = player.getPosition().yaw();
        lastPosition = null;
    }

    public void onSwing() {
        swingTicks = SWING_TICKS;
    }

    /// A teleport isn't a walk step, but the head clamp to the new yaw still applies. It is idempotent, so the regular
    /// tick after this changes nothing.
    public void onTeleport() {
        var position = player.getPosition();
        lastPosition = position;
        selfYaw = turn(selfYaw, null, position.yaw());
        for (var entry : viewerYaws.object2FloatEntrySet())
            entry.setValue(turn(entry.getFloatValue(), null, position.yaw()));
    }

    public void tick() {
        var position = player.getPosition();
        var movement = lastPosition == null ? Vec.ZERO : position.sub(lastPosition).asVec();
        float yaw = position.yaw();
        Float target = null; // null keeps each body where it is

        if (movement.x() * movement.x() + movement.z() * movement.z() > 0.0025000002f) {
            float walkDirection = (float) Math.toDegrees(Math.atan2(movement.z(), movement.x())) - 90f;
            float diff = Math.abs(MathUtil.wrapDegrees(yaw) - walkDirection);
            target = 95f < diff && diff < 265f ? walkDirection - 180f : walkDirection;
        }
        lastPosition = position;

        if (swingTicks > 0) {
            swingTicks--;
            target = yaw;
        }

        selfYaw = turn(selfYaw, target, yaw);
        viewerYaws.keySet().removeIf(viewer -> !viewer.isOnline());
        for (var entry : viewerYaws.object2FloatEntrySet())
            entry.setValue(turn(entry.getFloatValue(), target, yaw));

        // LivingEntity#updateSwimAmount
        swimAmount = player.getPose() == EntityPose.SWIMMING
            ? Math.min(1f, swimAmount + 0.09f) : Math.max(0f, swimAmount - 0.09f);
    }

    // LivingEntity#tickHeadTurn
    private static float turn(float bodyYaw, @Nullable Float target, float yaw) {
        if (target != null) bodyYaw += MathUtil.wrapDegrees(target - bodyYaw) * 0.3f;
        float headDiff = MathUtil.wrapDegrees(yaw - bodyYaw);
        if (Math.abs(headDiff) > 50f) {
            bodyYaw += headDiff - Math.signum(headDiff) * 50f;
        }
        return MathUtil.wrapDegrees(bodyYaw);
    }
}
