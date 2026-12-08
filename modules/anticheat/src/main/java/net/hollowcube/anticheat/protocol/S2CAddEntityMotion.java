package net.hollowcube.anticheat.protocol;

/// `play add_entity_motion` (26.4): an impulse the client adds to the entity's velocity. It replaced
/// `explode`'s player knockback and is sent only to the player controlling the pushed entity, so it
/// always lands on the player or the vehicle they are driving.
public sealed interface S2CAddEntityMotion extends EntityKeyed permits S2CAddEntityMotion.V778 {

    LpVec3 impulse();

    record V778(int entityId, LpVec3 impulse) implements S2CAddEntityMotion {

        public static V778 decode(ByteReader reader) {
            return new V778(reader.varInt(), LpVec3.decode(reader));
        }

        @Override
        public void encode(ByteWriter writer) {
            writer.varInt(entityId);
            impulse.encode(writer);
        }
    }
}
