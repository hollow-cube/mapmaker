package net.hollowcube.anticheat.protocol;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/// 778 is 777 plus `add_entity_motion` at the front of play, a reworked login and `commands` in
/// configuration, so the policy [Protocol776Test] and [Protocol777Test] pin down carries over by
/// name: what is checked here is the ids 26.4 shifted, the packets it added, and that every shared
/// packet but `explode` is treated exactly as it is in 777.
class Protocol778Test {

    @Test
    void testTableSizesMatchTheRegistrationOrder() {
        assertEquals(69, Protocol778.PACKETS.entries(ProtocolState.PLAY, Direction.C2S).size());
        assertEquals(145, Protocol778.PACKETS.entries(ProtocolState.PLAY, Direction.S2C).size());
        assertEquals(10, Protocol778.PACKETS.entries(ProtocolState.CONFIGURATION, Direction.C2S).size());
        assertEquals(22, Protocol778.PACKETS.entries(ProtocolState.CONFIGURATION, Direction.S2C).size());
        assertEquals(6, Protocol778.PACKETS.entries(ProtocolState.LOGIN, Direction.C2S).size());
        assertEquals(7, Protocol778.PACKETS.entries(ProtocolState.LOGIN, Direction.S2C).size());
    }

    @Test
    void testKnownPacketIds() {
        assertEquals(1, playS2C("add_entity"));
        assertEquals(2, playS2C("add_entity_motion"));
        assertEquals(3, playS2C("animate"));
        assertEquals(36, playS2C("entity_position_sync"));
        assertEquals(47, playS2C("level_chunk_with_light"));
        assertEquals(51, playS2C("login"));
        assertEquals(55, playS2C("move_entity_pos"));
        assertEquals(63, playS2C("ping"));
        assertEquals(74, playS2C("player_position"));
        assertEquals(85, playS2C("respawn"));
        assertEquals(121, playS2C("start_configuration"));
        assertEquals(144, playS2C("show_dialog"));

        assertEquals(Protocol777.PACKETS.packetId(ProtocolState.PLAY, Direction.C2S, "pong"),
            Protocol778.PACKETS.packetId(ProtocolState.PLAY, Direction.C2S, "pong"));
        assertEquals(21, Protocol778.PACKETS.packetId(ProtocolState.CONFIGURATION, Direction.S2C, "commands"));
        assertEquals(2, Protocol778.PACKETS.packetId(ProtocolState.LOGIN, Direction.S2C, "login_finished"));
        assertEquals(6, Protocol778.PACKETS.packetId(ProtocolState.LOGIN, Direction.S2C, "apply_options"));
        assertEquals(3, Protocol778.PACKETS.packetId(ProtocolState.LOGIN, Direction.C2S, "login_acknowledged"));
        assertEquals(5, Protocol778.PACKETS.packetId(ProtocolState.LOGIN, Direction.C2S, "options_applied"));
    }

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
    }

    /// The impulse only ever goes to the player controlling the pushed entity, so every one is
    /// knockback on the player or their vehicle and is fenced like `explode` was.
    @Test
    void testAddEntityMotionIsTheKnockbackFence() {
        assertTrue(Protocol777.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, "explode").pingSet());
        assertFalse(Protocol778.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, "explode").kept());

        var motion = Protocol778.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, "add_entity_motion");
        assertTrue(motion.pingSet());
        var packet = assertInstanceOf(S2CAddEntityMotion.V778.class,
            decode("add_entity_motion", new ByteWriter().varInt(7).u8(0)));
        assertEquals(7, packet.entityId());
        assertEquals(LpVec3.ZERO, packet.impulse());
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

    private static int playS2C(String name) {
        return Protocol778.PACKETS.packetId(ProtocolState.PLAY, Direction.S2C, name);
    }
}
