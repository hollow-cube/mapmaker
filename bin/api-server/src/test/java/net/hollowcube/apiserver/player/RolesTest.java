package net.hollowcube.apiserver.player;

import net.hollowcube.apiserver.db.RoleType;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Go's `pkg/player/permissions.go` table, pinned.
class RolesTest {

    @Test
    void effective_hypercubePromotesDefaultOnly() {
        var later = Instant.now().plus(Duration.ofDays(1));
        var earlier = Instant.now().minus(Duration.ofDays(1));
        assertEquals(RoleType.HYPERCUBE, Roles.effective(RoleType.DEFAULT, later));
        assertEquals(RoleType.DEFAULT, Roles.effective(RoleType.DEFAULT, earlier));
        assertEquals(RoleType.MOD_1, Roles.effective(RoleType.MOD_1, later));
        assertEquals(Roles.EXTENDED_LIMITS, Roles.flags(RoleType.DEFAULT, later));
    }

    @Test
    void slots_extendedLimitsAddToBought() {
        assertEquals(2, Roles.mapSlots(0, 0));
        assertEquals(4, Roles.mapSlots(2, 0));
        assertEquals(7, Roles.mapSlots(2, Roles.EXTENDED_LIMITS));
        assertEquals(1, Roles.builderSlots(0, 0));
        assertEquals(3, Roles.builderSlots(2, 0));
        assertEquals(4, Roles.builderSlots(9, 0));
        assertEquals(4, Roles.builderSlots(0, Roles.EXTENDED_LIMITS));
    }
}
