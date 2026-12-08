package net.hollowcube.datafix.itemStack;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class V5125_01_DefaultComponentSounds extends AbstractItemStackUpgradeTest {

    @Test
    void testDefaultSoundsFilledWhenAbsent() {
        var components = upgradeC(5023, 5125).getCompound("components");

        var equippable = components.getCompound("minecraft:equippable");
        assertEquals("minecraft:item.armor.equip_generic", equippable.getString("equip_sound"));
        assertEquals("minecraft:block.wool.break", equippable.getString("shearing_sound"));
        assertEquals("minecraft:entity.generic.eat", components.getCompound("minecraft:consumable").getString("sound"));
    }
}
