package net.hollowcube.datafix.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class V99_02_Guardian extends AbstractEntityUpgradeTest {
    private static final int CURRENT = 4314;

    @Test
    void upgrade() {
        var result = upgradeC(0, CURRENT);
        assertEquals("minecraft:elder_guardian", result.getString("id"));

        assertEquals("DA PIG", result.getCompound("CustomName").getString("text"));

        result = upgradeC(0, 3000);
        assertEquals("{\"text\":\"DA PIG\"}", result.getString("CustomName"));
    }
}
