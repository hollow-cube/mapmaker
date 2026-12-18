package net.hollowcube.anticheat.protocol;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

class Protocol776Test {

    /// Every S2C row `anticheat-packet-audit.md` marks YES, in play-phase id order, including the
    /// common packets that are registered into the play protocol.
    private static final List<String> AUDIT_YES = List.of(
        "add_entity", "animate", "block_changed_ack", "block_event", "block_update", "clear_dialog",
        "container_close", "container_set_content", "container_set_slot", "cooldown", "damage_event",
        "entity_event", "entity_position_sync", "explode", "forget_level_chunk", "game_event",
        "initialize_border", "level_chunk_with_light", "login", "mount_screen_open", "move_entity_pos",
        "move_entity_pos_rot", "move_entity_rot", "move_minecart_along_track", "move_vehicle", "open_book",
        "open_screen", "open_sign_editor", "player_abilities", "player_combat_kill", "player_info_update",
        "player_look_at", "player_position", "player_rotation", "remove_entities", "remove_mob_effect",
        "resource_pack_push", "respawn", "section_blocks_update", "set_border_center", "set_border_lerp_size",
        "set_border_size", "set_camera", "set_chunk_cache_center", "set_chunk_cache_radius", "set_entity_data",
        "set_entity_motion", "set_equipment", "set_health", "set_held_slot", "set_passengers",
        "set_player_inventory", "set_player_team", "set_time", "show_dialog", "teleport_entity",
        "ticking_state", "ticking_step", "update_attributes", "update_mob_effect", "update_tags");

    /// Packets whose effect lands on one tracked entity. Pinging after each of these would ping
    /// after nearly every frame, and the reader can bracket them with the surrounding pings.
    private static final Set<String> ENTITY_GROUP = Set.of(
        "add_entity", "animate", "damage_event", "entity_event", "entity_position_sync", "move_entity_pos",
        "move_entity_pos_rot", "move_entity_rot", "move_minecart_along_track", "move_vehicle", "remove_entities",
        "remove_mob_effect", "set_entity_data", "set_entity_motion", "set_equipment", "set_passengers",
        "teleport_entity", "update_attributes", "update_mob_effect");

    /// Packets that open (or close) a screen. Their effect on movement is "input goes to zero",
    /// which the reader sees from the input stream itself.
    private static final Set<String> SCREEN_GROUP = Set.of(
        "clear_dialog", "container_close", "mount_screen_open", "open_book", "open_screen", "open_sign_editor",
        "player_combat_kill", "resource_pack_push", "show_dialog");

    @Test
    void testPingSetIsTheAuditYesRowsMinusEntityAndScreenGroups() {
        var expected = new LinkedHashSet<String>(AUDIT_YES);
        expected.removeAll(ENTITY_GROUP);
        expected.removeAll(SCREEN_GROUP);
        // The one addition on top of the derivation rule: a piston moving-block entity is a live
        // collision shape, and block_event — the same piston subsystem — is fenced.
        expected.add("block_entity_data");

        var actual = new LinkedHashSet<String>();
        for (PacketTable.Entry entry : Protocol776.PACKETS.entries(ProtocolState.PLAY, Direction.S2C))
            if (entry.pingSet()) actual.add(entry.name());

        assertEquals(new TreeSet<>(expected), new TreeSet<>(actual));
        assertEquals(34, actual.size());
    }

    /// The per-entity exclusion leaks for the local player, so the own-player-relevant members of
    /// the entity group are fenced conditionally: the table cannot decide on the id alone, the
    /// engine asks the decoded packet.
    @Test
    void testConditionalFencesCoverTheOwnPlayerLeaksOfTheEntityGroup() {
        var expected = Set.of("animate", "entity_event", "remove_mob_effect", "set_entity_data",
            "set_entity_motion", "update_attributes", "update_mob_effect");

        var actual = new LinkedHashSet<String>();
        for (PacketTable.Entry entry : Protocol776.PACKETS.entries(ProtocolState.PLAY, Direction.S2C))
            if (entry.pingWhen() != null) actual.add(entry.name());

        assertEquals(new TreeSet<>(expected), new TreeSet<>(actual));
        for (String name : expected) {
            var entry = Protocol776.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, name);
            assertEquals(PacketTable.KeepKind.KEEP_DECODE, entry.kind(), name);
            assertFalse(entry.pingSet(), name + " cannot be both unconditional and conditional");
        }

        int local = 7;
        assertFence(true, "set_entity_motion", new S2CSetEntityMotion.V776(local, LpVec3.ZERO), local);
        assertFence(false, "set_entity_motion", new S2CSetEntityMotion.V776(9, LpVec3.ZERO), local);
        assertFence(true, "animate", new S2CAnimate.V776(9, S2CAnimate.V776.WAKE_UP), local);
        assertFence(false, "animate", new S2CAnimate.V776(local, 0), local);
        assertFence(true, "entity_event", new S2CEntityEvent.V776(local, S2CEntityEvent.USE_ITEM_COMPLETE), local);
        assertFence(true, "entity_event", new S2CEntityEvent.V776(local, S2CEntityEvent.SWAP_HANDS), local);
        assertFence(false, "entity_event", new S2CEntityEvent.V776(local, (byte) 3), local);
        assertFence(false, "entity_event", new S2CEntityEvent.V776(9, S2CEntityEvent.SWAP_HANDS), local);
        assertFence(true, "set_entity_data", new S2CSetEntityData.V776(local, new byte[0]), local);
        assertFence(false, "update_attributes", new S2CUpdateAttributes.V776(9, List.of()), local);
    }

    @Test
    void testPingSetMembersAreAlwaysKept() {
        for (ProtocolState state : ProtocolState.values())
            for (Direction direction : Direction.values())
                for (PacketTable.Entry entry : Protocol776.PACKETS.entries(state, direction))
                    if (entry.pingSet()) assertTrue(entry.kept(), entry.name());
    }

    @Test
    void testConfigurationPhaseHasNoPings() {
        for (PacketTable.Entry entry : Protocol776.PACKETS.entries(ProtocolState.CONFIGURATION, Direction.S2C))
            assertFalse(entry.pingSet(), entry.name());
    }

    private static void assertFence(boolean expected, String name, Packet packet, int localPlayerId) {
        var when = Protocol776.PACKETS.lookup(ProtocolState.PLAY, Direction.S2C, name).pingWhen();
        assertNotNull(when, name);
        assertEquals(expected, when.fence(packet, localPlayerId), name);
    }
}
