package net.hollowcube.compat.axiom;

import net.hollowcube.compat.axiom.packets.serverbound.AxiomServerboundEntityRequestPacket;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static net.hollowcube.compat.axiom.Bytes.*;
import static org.junit.jupiter.api.Assertions.*;

class AxiomPacketsTest {

    private static final UUID ID = new UUID(0x1122334455667788L, 0x99AABBCCDDEEFF00L);
    private static final byte[] ENTITY_REQUEST = concat(int64(77), varInt(1), int64(ID.getMostSignificantBits()), int64(ID.getLeastSignificantBits()));
    private static final AxiomServerboundEntityRequestPacket EXPECTED = new AxiomServerboundEntityRequestPacket(77, Set.of(ID));

    @Test
    void onlyTunneledPacketsResolveByTunnelChannel() {
        assertNull(AxiomPackets.byTunnelChannel("axiom:tunnel"));
        assertNull(AxiomPackets.byTunnelChannel("axiom:request_chunk_data"));
        assertNull(AxiomPackets.byTunnelChannel("axiom:teleport"));
    }

    @Test
    void tunneledPayloadsMustBeFullyConsumed() throws Exception {
        var definition = AxiomPackets.byTunnelChannel("axiom:request_entity_data");
        assertNotNull(definition);
        assertEquals(EXPECTED, definition.decodeTunneled(ENTITY_REQUEST));
        assertThrows(AxiomTunnel.MalformedException.class, () -> definition.decodeTunneled(concat(ENTITY_REQUEST, of(0))));
        assertThrows(AxiomTunnel.MalformedException.class, () -> definition.decodeTunneled(int64(77)));
    }
}
