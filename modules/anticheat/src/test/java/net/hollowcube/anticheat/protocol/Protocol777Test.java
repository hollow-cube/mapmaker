package net.hollowcube.anticheat.protocol;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/// 777 is 776 plus four packets and minus one, so the policy [Protocol776Test] pins down carries
/// over by name: what is checked here is that every shared packet is treated exactly as it is in
/// 776, and the layouts and fences 26.3 changed.
class Protocol777Test {

    /// Every packet both versions have is kept, decoded and fenced the same way, which is what
    /// lets the 776 policy tests stand for 777 too.
    @Test
    void testSharedPacketsKeepTheir776Treatment() {
        var added = Set.of("punch", "add_transient_block", "post_effects", "swing_animation");
        for (var state : ProtocolState.values()) {
            for (var direction : Direction.values()) {
                var seen = new HashSet<String>();
                for (var entry : Protocol777.PACKETS.entries(state, direction)) {
                    seen.add(entry.name());
                    var old = Protocol776.PACKETS.lookup(state, direction, entry.name());
                    if (old == PacketTable.UNKNOWN) {
                        assertTrue(added.contains(entry.name()), entry.name() + " is new in 777");
                        continue;
                    }
                    var where = state + " " + direction + " " + entry.name();
                    assertEquals(old.kind(), entry.kind(), where);
                    assertEquals(old.pingSet(), entry.pingSet(), where);
                    assertEquals(old.pingWhen(), entry.pingWhen(), where);
                    assertEquals(old.decoder() == null, entry.decoder() == null, where);
                }
                for (var entry : Protocol776.PACKETS.entries(state, direction))
                    if (!seen.contains(entry.name())) assertEquals("swing", entry.name());
            }
        }
    }

    /// The records whose layout 26.3 changed decode to their 777 shape.
    @Test
    void testChangedLayoutsDecodeTo777Records() {
        assertInstanceOf(S2CAnimate.V777.class, decode("animate", new ByteWriter().varInt(1).u8(0)));
        assertInstanceOf(S2CMoveEntityRot.V777.class,
            decode("move_entity_rot", new ByteWriter().varInt(1).bool(true).u8(0).u8(0)));
        assertInstanceOf(S2CEntityPositionSync.V777.class, decode("entity_position_sync",
            new ByteWriter().varInt(1).varInt(0).f64(0).f64(0).f64(0).f32(0).f32(0).bool(false)));
    }

    @Test
    void testWakeUpIsActionZero() {
        var when = Protocol777.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, "animate").pingWhen();
        assertNotNull(when);
        assertTrue(when.fence(new S2CAnimate.V777(9, S2CAnimate.V777.WAKE_UP), 7));
        // 2 was the wake-up in 776 and is the magic critical hit particle in 777.
        assertFalse(when.fence(new S2CAnimate.V777(9, 2), 7));
    }

    private static Packet decode(String name, ByteWriter body) {
        var decoder = Protocol777.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, name).decoder();
        assertNotNull(decoder, name);
        return decoder.decode(new ByteReader(body.toByteArray()));
    }
}
