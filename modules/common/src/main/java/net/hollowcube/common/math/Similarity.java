package net.hollowcube.common.math;

import net.minestom.server.coordinate.Vec;

/// A rotation, uniform scale and translation, applied in that order. Composes like a pose stack: each [#then] is the
/// next `translate`/`scale`/`rotate` call, and the result maps straight onto a display entity's transformation.
public record Similarity(Quaternion rotation, double scale, Vec translation) {
    private static final Vec X = new Vec(1, 0, 0), Y = new Vec(0, 1, 0), Z = new Vec(0, 0, 1);

    public static Similarity translation(double x, double y, double z) {
        return new Similarity(new Quaternion(), 1, new Vec(x, y, z));
    }

    public static Similarity scale(double scale) {
        return new Similarity(new Quaternion(), scale, Vec.ZERO);
    }

    public static Similarity rotationX(double radians) {
        return new Similarity(new Quaternion(X, radians), 1, Vec.ZERO);
    }

    public static Similarity rotationY(double radians) {
        return new Similarity(new Quaternion(Y, radians), 1, Vec.ZERO);
    }

    public static Similarity rotationZ(double radians) {
        return new Similarity(new Quaternion(Z, radians), 1, Vec.ZERO);
    }

    /// @return this applied after `inner`
    public Similarity then(Similarity inner) {
        return new Similarity(new Quaternion(rotation).mulThis(inner.rotation), scale * inner.scale,
                translation.add(rotation.rotate(inner.translation).mul(scale)));
    }
}
