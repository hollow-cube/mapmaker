package net.hollowcube.anticheat.protocol;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/// 778 is 777 plus `add_entity_motion` at the front of play, a reworked login and `commands` in
/// configuration, so the policy [Protocol776Test] and [Protocol777Test] pin down carries over by
/// name: what is checked here is that every shared packet but `explode` is treated exactly as it is
/// in 777, and the layouts 26.4 changed.
class Protocol778Test {

    /// Every packet both versions have is kept, decoded and fenced the same way, except `explode`:
    /// its knockback moved to `add_entity_motion`, so what is left of it is cosmetic.
    @Test
    void testSharedPacketsKeepTheir777Treatment() {
        var added = Set.of("add_entity_motion", "key", "setup_compression", "apply_options", "options_applied",
            "commands");
        var removed = Set.of("hello", "login_compression");
        for (var state : ProtocolState.values()) {
            for (var direction : Direction.values()) {
                var seen = new HashSet<String>();
                for (var entry : Protocol778.PACKETS.entries(state, direction)) {
                    seen.add(entry.name());
                    var old = Protocol777.PACKETS.lookup(state, direction, entry.name());
                    if (old == PacketTable.UNKNOWN) {
                        assertTrue(added.contains(entry.name()), entry.name() + " is new in 778");
                        if (!entry.name().equals("add_entity_motion")) assertFalse(entry.kept(), entry.name());
                        continue;
                    }
                    if (entry.name().equals("explode")) continue;
                    var where = state + " " + direction + " " + entry.name();
                    assertEquals(old.kind(), entry.kind(), where);
                    assertEquals(old.pingSet(), entry.pingSet(), where);
                    assertEquals(old.pingWhen(), entry.pingWhen(), where);
                    assertEquals(old.decoder() == null, entry.decoder() == null, where);
                }
                for (var entry : Protocol777.PACKETS.entries(state, direction))
                    if (!seen.contains(entry.name())) assertTrue(removed.contains(entry.name()), entry.name());
            }
        }

        // The impulse only ever goes to the player controlling the pushed entity, so every one is
        // knockback on the player or their vehicle and is fenced like 777's explode was.
        assertTrue(Protocol777.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, "explode").pingSet());
        assertFalse(Protocol778.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, "explode").kept());
        assertTrue(Protocol778.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, "add_entity_motion").pingSet());
    }

    /// The records whose layout 26.4 changed decode to their 778 shape.
    @Test
    void testChangedLayoutsDecodeTo778Records() {
        assertInstanceOf(S2CEntityPositionSync.V778.class, decode("entity_position_sync",
            new ByteWriter().varInt(1).varInt(0).f64(0).f64(0).f64(0).f32(0).f32(0).f32(0).bool(false)));
        assertInstanceOf(S2CMoveEntityPos.V778.class,
            decode("move_entity_pos", new ByteWriter().varInt(1).varInt(1).i16(0).i16(0).i16(0)));
        assertInstanceOf(S2CMoveEntityPosRot.V778.class,
            decode("move_entity_pos_rot", new ByteWriter().varInt(1).varInt(1).i16(0).i16(0).i16(0).u8(0).u8(0)));
        assertInstanceOf(S2CLevelChunkWithLight.V778.class, decode("level_chunk_with_light",
            new ByteWriter().i32(0).i32(0).varInt(0).varInt(0)));
    }

    private static Packet decode(String name, ByteWriter body) {
        var decoder = Protocol778.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, name).decoder();
        assertNotNull(decoder, name);
        return decoder.decode(new ByteReader(body.toByteArray()));
    }
}
