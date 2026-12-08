package net.hollowcube.anticheat.protocol;

import org.junit.jupiter.api.Test;

import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/// Golden bytes for the records 778 (26.4) introduced, laid out by hand from the 26.4
/// `STREAM_CODEC`s the same way [PacketRoundTrip777Test] does for 777. Real-client 778 fixtures do
/// not exist yet, so these are the only check the layouts get.
class PacketRoundTrip778Test {

    /// `startImmediately` sits between the properties varint and the steps, and the client's
    /// `remaining / 7` bound is taken after it.
    @Test
    void testMoveEntityPosSteppedLeadsWithStartImmediately() {
        byte[] bytes = new ByteWriter().varInt(5).varInt(2 << 1 | 1).bool(true)
            .varInt(1).i16(30000).i16(0).i16(-1)
            .varInt(2).i16(30000).i16(4096).i16(-1)
            .toByteArray();
        var packet = roundTrip(bytes, S2CMoveEntityPos.V778::decode);
        assertTrue(packet.onGround());
        var stepped = assertInstanceOf(VecDelta.Stepped.class, packet.delta());
        assertTrue(stepped.startImmediately());
        assertEquals(new VecDelta.Step(2, (short) 30000, (short) 4096, (short) -1), stepped.steps().get(1));
        assertEquals(60000, packet.deltaX());

        byte[] linear = new ByteWriter().varInt(5).varInt(0).i16(1).i16(2).i16(3).toByteArray();
        assertInstanceOf(VecDelta.Linear.class, roundTrip(linear, S2CMoveEntityPos.V778::decode).delta());

        byte[] tooShort = new ByteWriter().varInt(5).varInt(1 << 1).bool(false).i16(0).i16(0).i16(0).toByteArray();
        assertThrows(ProtocolException.class, () -> S2CMoveEntityPos.V778.decode(new ByteReader(tooShort)));

        byte[] withRot = new ByteWriter().varInt(5).varInt(1 << 1).bool(false)
            .varInt(4).i16(10).i16(20).i16(30)
            .u8(1).u8(2)
            .toByteArray();
        var rot = roundTrip(withRot, S2CMoveEntityPosRot.V778::decode);
        assertFalse(((VecDelta.Stepped) rot.delta()).startImmediately());
        assertEquals(20, rot.deltaY());
        assertEquals((byte) 2, rot.xRot());
    }

    @Test
    void testEntityPositionSyncCarriesHeadYawAndStartImmediately() {
        byte[] linear = new ByteWriter().varInt(9)
            .varInt(0).f64(1.5).f64(64).f64(-2.5)
            .f32(90).f32(-10).f32(45).bool(true)
            .toByteArray();
        var packet = roundTrip(linear, S2CEntityPositionSync.V778::decode);
        assertEquals(90F, packet.yRot());
        assertEquals(45F, packet.yHeadRot());
        assertTrue(packet.onGround());

        byte[] stepped = new ByteWriter().varInt(9)
            .varInt(1).varInt(2)
            .f64(1).f64(2).f64(3).varInt(1)
            .f64(4).f64(5).f64(6).varInt(3)
            .bool(true)
            .f32(0).f32(0).f32(0).bool(false)
            .toByteArray();
        var steppedPacket = roundTrip(stepped, S2CEntityPositionSync.V778::decode);
        var path = assertInstanceOf(PositionPath.Stepped.class, steppedPacket.path());
        assertTrue(path.startImmediately());
        assertEquals(6, steppedPacket.z());

        var atRest = S2CEntityPositionSync.V778.atRest(9, 1, 2, 3, 30, 0, true);
        assertEquals(30F, atRest.yHeadRot());
        roundTrip(atRest.toByteArray(), S2CEntityPositionSync.V778::decode);
    }

    @Test
    void testLoginAndRespawnHaveNoSeedOrDebugFlag() {
        ByteWriter writer = new ByteWriter()
            .i32(77).bool(false)
            .varInt(1).utf("minecraft:overworld")
            .varInt(20).varInt(10).varInt(8)
            .bool(false).bool(true).bool(false);
        writeSpawnInfo(writer, 3, 0);
        byte[] bytes = writer.bool(true).bool(false).toByteArray();

        var login = roundTrip(bytes, S2CLogin.V778::decode);
        assertEquals(77, login.playerId());
        assertEquals(4, login.spawnInfo().dimensionTypeId());
        assertEquals(3, login.spawnInfo().gameType());
        assertEquals(-1, login.spawnInfo().previousGameType());
        assertTrue(login.spawnInfo().isFlat());
        assertEquals(63, login.spawnInfo().seaLevel());

        var respawnWriter = new ByteWriter();
        writeSpawnInfo(respawnWriter, 1, 2);
        var respawn = roundTrip(respawnWriter.u8(3).toByteArray(), S2CRespawn.V778::decode);
        assertEquals(1, respawn.spawnInfo().previousGameType());
        assertEquals((byte) 3, respawn.dataToKeep());
    }

    /// Two sections back to back, so a biome container skipped at 26.3's 64 entries would misplace
    /// the second one.
    @Test
    void testLevelChunkWithLightReadsPerBlockBiomes() {
        var direct = new long[Section.longCount(16, Section.BLOCK_ENTRY_COUNT)];
        direct[0] = 37_000L;
        var sections = new ByteWriter()
            .i16(4096).i16(0).u8(16).fixedLongArray(direct)
            .u8(6).varIntArray(new int[]{1, 2, 3}).fixedLongArray(new long[Section.longCount(6, 4096)])
            .i16(0).i16(0).u8(0).varInt(0)
            .u8(0).varInt(5);

        byte[] bytes = new ByteWriter()
            .i32(1).i32(2)
            .varInt(0)
            .byteArray(sections.toByteArray())
            .varInt(0)
            .toByteArray();

        var packet = roundTrip(bytes, S2CLevelChunkWithLight.V778::decode);
        assertEquals(2, packet.sections().size());
        assertEquals(37_000, packet.sections().getFirst().get(0, 0, 0));
        assertEquals(S2CLevelChunkWithLight.V778.DIRECT_BLOCK_BITS, packet.sections().getFirst().directBits());
        assertEquals(0, packet.sections().getLast().get(0, 0, 0));
    }

    @Test
    void testAddEntityMotion() {
        // Scale 3 with the continuation flag, so the high scale varint follows the six bytes.
        long packed = 0x0123_4567_8000L | 4 | 3;
        var writer = new ByteWriter().varInt(9);
        new LpVec3(packed, 2).encode(writer);
        var packet = roundTrip(writer.toByteArray(), S2CAddEntityMotion.V778::decode);
        assertEquals(9, packet.entityId());
        assertEquals(new LpVec3(packed, 2), packet.impulse());
    }

    private static void writeSpawnInfo(ByteWriter writer, int gameType, int previousGameTypePlusOne) {
        writer.varInt(4).utf("minecraft:overworld")
            .varInt(gameType).varInt(previousGameTypePlusOne).bool(true)
            .bool(false)
            .varInt(0).varInt(63);
    }

    private static <T extends Packet> T roundTrip(byte[] bytes, Function<ByteReader, T> decoder) {
        var reader = new ByteReader(bytes);
        var packet = decoder.apply(reader);
        assertEquals(0, reader.remaining(), "decoder left bytes unread");
        assertArrayEquals(bytes, packet.toByteArray());
        return packet;
    }
}
