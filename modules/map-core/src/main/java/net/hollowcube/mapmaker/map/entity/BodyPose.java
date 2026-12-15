package net.hollowcube.mapmaker.map.entity;

import net.hollowcube.common.math.MathUtil;
import net.hollowcube.common.math.Similarity;
import net.minestom.server.entity.EntityPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Everything a client uses to place a player's body, quantized enough that idle players compare equal.
@NotNullByDefault
public record BodyPose(EntityPose pose, float bodyYaw, float pitch, double scale, double passengerHeight,
                       double eyeHeight, boolean inWater, float swimAmount, boolean hidden) {

    public BodyPose {
        bodyYaw = Math.round(bodyYaw * 100f) / 100f;
        pitch = Math.round(pitch * 100f) / 100f;
        swimAmount = Math.round(swimAmount * 100f) / 100f;
    }

    public BodyPose withBodyYaw(float bodyYaw) {
        return new BodyPose(pose, bodyYaw, pitch, scale, passengerHeight, eyeHeight, inWater, swimAmount, hidden);
    }

    /// Whether the player model jumps rather than moves between the two.
    public boolean snapsFrom(BodyPose previous) {
        return pose != previous.pose || scale != previous.scale || hidden != previous.hidden
            || Math.abs(MathUtil.wrapDegrees(bodyYaw - previous.bodyYaw)) > 90f;
    }

    /// From the player's feet to their body bone, or null where the body isn't drawn or the pose isn't modelled.
    ///
    /// Mirrors `LivingEntityRenderer#submit`, `AvatarRenderer#setupRotations/getRenderOffset` and the `HumanoidModel`
    /// body pose.
    public @Nullable Similarity bodyBone() {
        if (hidden) return null;
        double renderOffsetY = 0, bodyY = 0, bodyXRot = 0;
        switch (pose) {
            case STANDING, SWIMMING -> {
            }
            case SNEAKING -> {
                renderOffsetY = -2.0 / 16.0 * scale;
                bodyY = 3.2 / 16.0;
                bodyXRot = 0.5;
            }
            default -> {
                return null;
            }
        }

        var result = Similarity.translation(0, renderOffsetY, 0)
            .then(Similarity.scale(scale))
            .then(Similarity.rotationY(Math.toRadians(180 - bodyYaw)));
        if (swimAmount > 0) {
            double target = inWater ? -90 - pitch : -90;
            result = result.then(Similarity.rotationX(Math.toRadians(swimAmount * target)));
            if (pose == EntityPose.SWIMMING)
                result = result.then(Similarity.translation(0, -1, 0.3));
        }
        return result
            .then(Similarity.rotationZ(Math.PI))
            .then(Similarity.scale(0.9375))
            .then(Similarity.translation(0, -1.501 + bodyY, 0))
            .then(Similarity.rotationX(bodyXRot));
    }
}
